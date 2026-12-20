package com.nuvio.app.features.livetv.sync

import kotlinx.serialization.json.*

/** Account sync only. The ordinary file/Drive exporters must never read iOS Keychain profiles. */
internal object WireGuardAccountSync {
    const val KEY = "vpn_profiles_v1"
    private val store = LiveTvDriveHttp
    private val idPattern = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    var read: (() -> String?)? = null
    var applyProfiles: ((String, String) -> Boolean)? = null

    fun allowed(): Boolean {
        val probe = buildJsonObject { put(KEY, buildJsonObject { put("t", "str"); put("v", "{}") }) }
        return SyncParts.isOn(SyncPart.VPN) && KEY in SyncParts.strip(probe)
    }

    private fun JsonObject.string(key: String) = getValue(key).jsonPrimitive.also { require(it.isString) }.content

    private fun rows(payload: JsonObject): Map<String, JsonObject> {
        require(payload.getValue("version").jsonPrimitive.int == 1)
        val rows = payload.getValue("profiles").jsonArray
        require(rows.size <= 32)
        return rows.associate { entry ->
            val row = entry.jsonObject
            val id = row.string("id")
            require(idPattern.matches(id) && row.string("protocol") in setOf("WIREGUARD", "OPENVPN"))
            require(row.string("name").isNotBlank() && row.string("name").encodeToByteArray().size <= 256)
            require(row.string("configuration").encodeToByteArray().size in 1..1_048_576)
            id to row
        }.also { require(it.size == rows.size) }
    }

    private fun fingerprint(row: JsonObject) = store.sha256(
        JsonArray(listOf("name", "configuration", "protocol").map { row.getValue(it) }).toString()
    )

    // Only hashes and public profile IDs are persisted in the reconciliation base.
    class Plan(val expected: String, val native: String, val entry: JsonObject?, val base: String)

    // A missing local key alone is never permission to delete the account copy.
    fun removed(uid: String, id: String) {
        val base = store.getString("wg_base_$uid") ?: return
        val old = Json.parseToJsonElement(base).jsonObject[id]?.jsonPrimitive?.content ?: return
        store.putString("wg_removed_${uid}_$id", old)
    }

    fun saved(uid: String, base: String) {
        val previous = store.getString("wg_base_$uid")
        store.putString("wg_base_$uid", base)
        previous?.let { Json.parseToJsonElement(it).jsonObject.keys }?.forEach { id ->
            if (idPattern.matches(id)) store.putString("wg_removed_${uid}_$id", null)
        }
    }

    fun plan(uid: String, remote: JsonElement?): Plan {
        val expected = checkNotNull(read?.invoke())
        val local = Json.parseToJsonElement(expected).jsonObject
        val cloud = remote?.let {
            require(it.jsonObject.string("t") == "str")
            val raw = it.jsonObject.string("v")
            require(raw.encodeToByteArray().size <= 8 * 1024 * 1024)
            Json.parseToJsonElement(raw).jsonObject
        }
        val base = store.getString("wg_base_$uid")?.let { Json.parseToJsonElement(it).jsonObject }
        val left = rows(local)
        val right = cloud?.let(::rows).orEmpty()
        val merged = linkedMapOf<String, JsonObject>()
        for (id in (left.keys + right.keys).sorted()) {
            val here = left[id]
            val there = right[id]
            val old = base?.get(id)?.jsonPrimitive?.content
            require(here == null || there == null || here.string("protocol") == there.string("protocol"))
            val row = when {
                here == null -> if (old != null && there != null && fingerprint(there) == old && store.getString("wg_removed_${uid}_$id") == old) null else there
                there == null -> if (cloud != null && old != null && fingerprint(here) == old) null else here
                old != null && fingerprint(there) == old && fingerprint(here) != old -> here
                else -> there
            }
            if (row != null) merged[id] = row
        }
        require(merged.size <= 32)
        // Compare each Nuvio user's selection independently. The baseline holds no credentials.
        fun policies(source: JsonObject): JsonObject = buildJsonObject {
            fun policy(row: JsonObject): JsonObject {
                val id = row["selected"]?.jsonPrimitive?.contentOrNull
                require(id == null || idPattern.matches(id))
                val mode = row.string("scope")
                require(mode in setOf("OFF", "HTTP_ONLY", "HTTP_HTTPS", "APP_WIDE"))
                return buildJsonObject {
                    put("selected", id?.let { JsonPrimitive(it) } ?: JsonNull)
                    put("scope", if (id == null) "OFF" else mode)
                }
            }
            put("shared", policy(source))
            source["profileOverrides"]?.jsonObject?.forEach { (key, value) ->
                val number = key.toIntOrNull()
                require(number != null && number > 0 && number.toString() == key)
                put(key, policy(value.jsonObject))
            }
        }
        fun mobile(value: JsonElement?): JsonElement? =
            if (value?.jsonObject?.get("scope")?.jsonPrimitive?.content == "APP_WIDE")
                JsonObject(value.jsonObject + ("scope" to JsonPrimitive("HTTP_HTTPS"))) else value
        val here = policies(local)
        val there = cloud?.let(::policies)
        val old = base?.get("policies")?.jsonObject
        val choices = buildJsonObject {
            for (key in here.keys + there?.keys.orEmpty()) {
                val a = here[key]
                val b = there?.get(key)
                val prior = old?.get(key)
                val winner = when {
                    there == null -> a
                    old == null -> if (b == null || (key == "shared" && b.jsonObject["selected"] == JsonNull)) a else b
                    b == prior && a != mobile(prior) -> a
                    else -> b
                }?.jsonObject ?: continue
                val id = winner["selected"]?.jsonPrimitive?.contentOrNull
                put(key, if (id != null && id !in merged) buildJsonObject {
                    put("selected", JsonNull)
                    put("scope", "OFF")
                } else winner)
            }
        }
        require(choices.size <= 33)
        fun compose(device: Boolean) = buildJsonObject {
            fun project(item: JsonElement) = if (device) checkNotNull(mobile(item)) else item
            if (!device) cloud?.forEach { (key, value) -> put(key, value) }
            put("version", 1)
            put("profiles", JsonArray(merged.values.toList()))
            project(choices.getValue("shared")).jsonObject.forEach { (key, value) -> put(key, value) }
            put("profileOverrides", JsonObject((choices - "shared").mapValues { project(it.value) }))
        }
        val native = compose(true)
        val payload = compose(false)
        val entry = when {
            cloud == null && merged.isEmpty() -> null
            cloud != null && merged == right && choices == there -> remote.jsonObject
            else -> buildJsonObject {
                val encoded = payload.toString()
                require(encoded.encodeToByteArray().size <= 8 * 1024 * 1024)
                put("t", "str")
                put("v", encoded)
            }
        }
        val next = buildJsonObject {
            merged.forEach { (id, row) -> put(id, fingerprint(row)) }
            put("policies", choices)
        }
        return Plan(expected, native.toString(), entry, next.toString())
    }
}
