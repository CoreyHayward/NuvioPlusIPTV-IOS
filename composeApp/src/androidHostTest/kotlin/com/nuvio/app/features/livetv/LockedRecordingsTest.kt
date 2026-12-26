package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.model.*
import com.nuvio.app.features.livetv.record.*
import org.junit.Test
import kotlin.test.*

class LockedRecordingsTest {
    private val channel = LiveChannel("ch", "source", "Source", "Channel", null, null, null, "g", "Films", 1, "https://example.invalid/live")
    private val settings = LiveTvSettings(parentalPin = "1234")
    private val user = LiveUserState(lockedGroups = setOf("g"))

    private fun recording(id: String, channelKey: String, groupId: String? = null, group: String? = null) =
        LiveTvRecording(id = id, channelKey = channelKey, channelName = "Channel", channelLogo = null, title = "Show",
            startedAtMs = 1, stopAtMs = 2, status = RecordingStatus.DONE, dir = id, groupId = groupId, group = group)

    private val list = listOf(
        recording("locked", "ch"),
        recording("goneButSavedOpen", "gone", "news", "News"),
        recording("goneAndLocked", "gone2", "g", "Films"),
        recording("unknown", "gone3"),
    )

    private fun ids(unlocked: Set<String> = emptySet(), s: LiveTvSettings = settings) =
        openRecordings(list, listOf(channel), s, user, unlocked).map { it.id }

    @Test fun lockedAndUnknownRecordingsWaitForThePin() {
        assertEquals(listOf("goneButSavedOpen"), ids())
        assertEquals(list.map { it.id }, ids(unlocked = setOf(RECORDINGS_UNLOCK_ID)))
        assertEquals(list.map { it.id }, ids(s = LiveTvSettings()))
    }

    @Test fun theGroupIsSavedWithTheRecording() {
        val saved = recording("r", "ch", "g", "Films")
        assertEquals(saved, LiveTvRecording.fromJson(saved.toJson(), "r"))
    }
}
