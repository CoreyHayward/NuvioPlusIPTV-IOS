package com.nuvio.app.features.livetv.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Compression depends on this device's encoder. Only an explicit backup may carry it. */
internal object RecordingOptimizationBackup {
    private fun valid(entry: Any?): Boolean {
        val value = entry as? JsonObject ?: return false
        val raw = value["v"] as? JsonPrimitive ?: return false
        return value["t"] == JsonPrimitive("str") && raw.isString && raw.content in setOf("OFF", "HEVC")
    }

    private fun rawKey(key: String) = key.replace(LiveTvKeys.PROFILE_SUFFIX, "") == LiveTvKeys.recordingOptimization

    private fun container(data: JsonObject): JsonObject? = runCatching {
        if (!DeviceSettingsBackupCompatibility.containsValidSettings(data)) return null
        parseObject(data.optJSONObject(DeviceSettingsBackupCompatibility.KEY)!!.optString("v"))
    }.getOrNull()

    private fun readableContainer(data: JsonObject): JsonObject? = runCatching {
        val stored = data.optJSONObject(DeviceSettingsBackupCompatibility.KEY) ?: return null
        val raw = stored["v"] as? JsonPrimitive ?: return null
        if (stored["t"] != JsonPrimitive("str") || !raw.isString) return null
        parseObject(raw.content)
    }.getOrNull()

    private fun entry(payload: JsonObject) = buildJsonObject { put("t", "str"); put("v", payload.toString()) }

    /** Also removes a TV backup's opaque copy before the mobile adapters can carry it. */
    fun forSync(data: JsonObject): JsonObject {
        val out = data.filterKeys { !LiveTvKeys.isRecordingOptimizationKey(it) }.toMutableMap()
        val payload = readableContainer(data)
        val live = payload?.optJSONObject("liveTv")
        if (live != null && live.keys.any(LiveTvKeys::isRecordingOptimizationKey)) {
            out[DeviceSettingsBackupCompatibility.KEY] = entry(JsonObject(payload!! +
                ("liveTv" to JsonObject(live.filterKeys { !LiveTvKeys.isRecordingOptimizationKey(it) }))))
        }
        return JsonObject(out)
    }

    fun entries(data: JsonObject): JsonObject {
        val legacy = data.filter { (key, value) -> rawKey(key) && valid(value) }
        val current = container(data)?.optJSONObject("liveTv").orEmpty()
            .filter { (key, value) -> rawKey(key) && valid(value) }
        return JsonObject(legacy + current)
    }

    /** Automatic Drive saves retain the last deliberate snapshot, never the current local mode. */
    fun keepSaved(data: JsonObject, saved: JsonObject?): JsonObject {
        val prior = saved?.let(::container)?.optJSONObject("liveTv").orEmpty()
            .filter { (key, value) -> rawKey(key) && valid(value) }
        if (prior.isEmpty()) return data
        val payload = container(data) ?: buildJsonObject {
            put("version", 1); put("liveTv", JsonObject(emptyMap())); put("playback", JsonObject(emptyMap()))
        }
        return JsonObject(data + (DeviceSettingsBackupCompatibility.KEY to entry(JsonObject(payload +
            ("liveTv" to JsonObject(payload.optJSONObject("liveTv")!! + prior))))))
    }

    fun export(data: JsonObject, local: Map<String, PrefValue>, mode: String): JsonObject {
        val payload = container(data) ?: buildJsonObject {
            put("version", 1); put("liveTv", JsonObject(emptyMap())); put("playback", JsonObject(emptyMap()))
        }
        val live = payload.optJSONObject("liveTv")!!.toMutableMap()
        local.forEach { (key, value) ->
            if (rawKey(key) && value is PrefValue.Str && value.value in setOf("OFF", "HEVC")) {
                live[key] = buildJsonObject { put("t", "str"); put("v", value.value) }
            }
        }
        // Untouched OFF must be explicit so a restore can turn off a previously enabled device.
        live[LiveTvKeys.recordingOptimization] = buildJsonObject { put("t", "str"); put("v", mode) }
        return JsonObject(data + (DeviceSettingsBackupCompatibility.KEY to entry(JsonObject(payload +
            ("liveTv" to JsonObject(live))))))
    }
}

internal fun LiveTvPreferencesStore.exportForBackup(): JsonObject =
    RecordingOptimizationBackup.export(exportForSync(), rawData.value, currentSettings().recordingOptimization)

internal fun LiveTvPreferencesStore.importFromBackup(data: JsonObject, applyVpnBackup: Boolean = true): Set<String> =
    importFromSync(data, applyVpnBackup, restoreRecordingOptimization = true)
