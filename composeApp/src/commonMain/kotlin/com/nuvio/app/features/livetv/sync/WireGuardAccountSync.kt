package com.nuvio.app.features.livetv.sync

import kotlinx.serialization.json.*

/** Account sync only. The ordinary file/Drive exporters must never read iOS Keychain profiles. */
internal object WireGuardAccountSync {
    const val KEY = "vpn_profiles_v1"
    private val store = LiveTvDriveHttp
    private val idPattern = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    var read: ((Boolean, Boolean) -> String?)? = null
    var applyProfiles: ((String, String, Boolean, Boolean) -> Boolean)? = null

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

    fun plan(uid: String, remote: JsonElement?, wireGuard: Boolean, openVpn: Boolean): Plan {
        val expected = checkNotNull(read?.invoke(wireGuard, openVpn))
        val local = Json.parseToJsonElement(expected).jsonObject
        val cloud = remote?.let {
            require(it.jsonObject.string("t") == "str")
            val raw = it.jsonObject.string("v")
            require(raw.encodeToByteArray().size <= 8 * 1024 * 1024)
            Json.parseToJsonElement(raw).jsonObject
        }
        val base = store.getString("wg_base_$uid")?.let { Json.parseToJsonElement(it).jsonObject }
        fun included(row: JsonObject) = if (row.string("protocol") == "OPENVPN") openVpn else wireGuard
        val left = rows(local)
        require(left.values.all(::included))
        val right = cloud?.let(::rows).orEmpty()
        val merged = linkedMapOf<String, JsonObject>()
        for (id in (left.keys + right.keys).sorted()) {
            val here = left[id]
            val there = right[id]
            val old = base?.get(id)?.jsonPrimitive?.content
            require(here == null || there == null || here.string("protocol") == there.string("protocol"))
            val row = when {
                there != null && !included(there) -> {
                    require(here == null)
                    there
                }
                here == null -> if (old != null && there != null && fingerprint(there) == old && store.getString("wg_removed_${uid}_$id") == old) null else there
                there == null -> if (cloud != null && old != null && fingerprint(here) == old) null else here
                old != null && fingerprint(there) == old && fingerprint(here) != old -> here
                else -> there
            }
            if (row != null) merged[id] = row
        }
        require(merged.size <= 32)
        val synced = merged.filterValues(::included)
        val localId = local["selected"]?.jsonPrimitive?.contentOrNull
        val remoteId = cloud?.get("selected")?.jsonPrimitive?.contentOrNull
        val oldId = base?.get("selected")?.jsonPrimitive?.contentOrNull
        val selected = when {
            base != null && localId != oldId && localId in synced -> localId
            remoteId in synced -> remoteId
            localId in synced -> localId
            else -> synced.keys.firstOrNull()
        }
        val native = buildJsonObject {
            put("profiles", JsonArray(synced.values.toList()))
            put("selected", selected?.let { JsonPrimitive(it) } ?: JsonNull)
        }
        fun selection(source: JsonObject, id: String?): JsonObject = buildJsonObject {
            source.forEach { (key, value) -> put(key, value) }
            put("selected", id?.let { JsonPrimitive(it) } ?: JsonNull)
            if (id == null) put("scope", "OFF")
        }
        // Preserve the selection for excluded protocols.
        val shared = if (remoteId != null && remoteId in merged && remoteId !in synced) remoteId
            else if (cloud != null && remoteId == null && localId == oldId) null else selected
        val payload = buildJsonObject {
            selection(cloud ?: local, shared).forEach { (key, value) -> put(key, value) }
            put("profiles", JsonArray(merged.values.toList()))
            cloud?.get("profileOverrides")?.jsonObject?.let { overrides ->
                put("profileOverrides", JsonObject(overrides.mapValues { (_, item) ->
                    val id = item.jsonObject["selected"]?.jsonPrimitive?.contentOrNull
                    selection(item.jsonObject, id?.takeIf { it in merged })
                }))
            }
        }
        val entry = when {
            cloud == null && merged.isEmpty() -> null
            cloud != null && merged == right && shared == remoteId -> remote.jsonObject
            else -> buildJsonObject {
                val encoded = payload.toString()
                require(encoded.encodeToByteArray().size <= 8 * 1024 * 1024)
                put("t", "str")
                put("v", encoded)
            }
        }
        val next = buildJsonObject {
            synced.forEach { (id, row) -> put(id, fingerprint(row)) }
            put("selected", selected?.let { JsonPrimitive(it) } ?: JsonNull)
        }
        return Plan(expected, native.toString(), entry, next.toString())
    }
}
