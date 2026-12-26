package com.nuvio.app.features.livetv.record

import com.nuvio.app.features.livetv.data.LiveTvDirs
import com.nuvio.app.features.livetv.data.LiveTvFiles
import com.nuvio.app.features.livetv.data.optString
import com.nuvio.app.features.livetv.data.parseObject
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A recording that was still running when the app last closed. */
internal data class InterruptedRecording(
    val recording: LiveTvRecording,
    val channel: ChannelSnapshot,
    /** The schedule a catch-up save came from, to set it again. */
    val schedule: RecordingSchedule? = null,
)

/**
 * What is needed to carry on each running recording after the app or the phone restarts (the TV
 * app's resume notes). A note is written when a recording starts and removed when it ends, so one
 * found later was cut off. Kept in the app's own storage, never beside the recording: a channel
 * link can hold a login.
 */
internal object RecordingResumeNotes {
    private const val FILE = "recording_resume.json"
    private val lock = kotlinx.atomicfu.locks.SynchronizedObject()
    /** Recordings this run of the app started: they're running, not cut off. */
    private val startedHere = HashSet<String>()

    private fun read(): Map<String, JsonObject> {
        val text = LiveTvFiles.readSmallAtomic(LiveTvDirs.STATE, FILE) ?: return emptyMap()
        val o = runCatching { parseObject(text) }.getOrNull() ?: return emptyMap()
        return o.entries.mapNotNull { (id, note) -> (note as? JsonObject)?.let { id to it } }.toMap()
    }

    private fun write(notes: Map<String, JsonObject>) {
        LiveTvFiles.writeSmallAtomic(LiveTvDirs.STATE, FILE, JsonObject(notes).toString())
    }

    fun started(recording: LiveTvRecording, channel: ChannelSnapshot): Unit = kotlinx.atomicfu.locks.synchronized(lock) {
        startedHere += recording.id
        runCatching {
            write(read() + (recording.id to buildJsonObject { put("recording", recording.toJson()); put("channel", channel.toJson()) }))
        }
    }

    /** A running recording's details changed (its stop time): carry on with the new ones. */
    fun changed(recording: LiveTvRecording): Unit = kotlinx.atomicfu.locks.synchronized(lock) {
        runCatching {
            val notes = read()
            notes[recording.id]?.let { write(notes + (recording.id to JsonObject(it + ("recording" to recording.toJson())))) }
        }
    }

    /** Keeps the schedule a running catch-up save came from. */
    fun noteSchedule(id: String, schedule: RecordingSchedule): Unit = kotlinx.atomicfu.locks.synchronized(lock) {
        runCatching {
            val notes = read()
            notes[id]?.let { write(notes + (id to JsonObject(it + ("schedule" to schedule.toJson())))) }
        }
    }

    fun ended(id: String): Unit = kotlinx.atomicfu.locks.synchronized(lock) {
        runCatching {
            val notes = read()
            if (id in notes) write(notes - id)
        }
    }

    /** The recordings cut off when the app last closed. Each one is handed out once. */
    fun takeInterrupted(): List<InterruptedRecording> = kotlinx.atomicfu.locks.synchronized(lock) {
        val notes = read()
        val cut = notes.filterKeys { it !in startedHere }
        if (cut.isNotEmpty()) write(notes - cut.keys)
        cut.values.mapNotNull { note ->
            runCatching {
                InterruptedRecording(
                    LiveTvRecording.fromJson(note["recording"] as JsonObject, "")!!,
                    ChannelSnapshot.fromJson(note["channel"] as JsonObject),
                    (note["schedule"] as? JsonObject)?.let { RecordingSchedule.fromJson(it) },
                )
            }.getOrNull()
        }
    }
}
