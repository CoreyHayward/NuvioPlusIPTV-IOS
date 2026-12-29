package com.nuvio.app.features.livetv.record

import android.app.Application
import com.nuvio.app.features.livetv.data.LiveTvFiles
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.model.*
import io.mockk.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RecordingQueueAndKeepTest {
    private val now = 1_800_000_000_000L
    private val channel = LiveChannel("ch", "source", "Source", "Channel", null, null, null, "group", "Group", 1, "https://example.invalid/live")
    private val snapshot = ChannelSnapshot.of(channel)
    private val saved = mutableMapOf<String, Any?>()

    @Suppress("UNCHECKED_CAST")
    private fun <T> field(name: String): T =
        LiveTvRecordingScheduler::class.java.getDeclaredField(name).apply { isAccessible = true }.get(LiveTvRecordingScheduler) as T

    private fun setField(name: String, value: Any?) =
        LiveTvRecordingScheduler::class.java.getDeclaredField(name).apply { isAccessible = true }.set(LiveTvRecordingScheduler, value)

    private val schedules get() = field<MutableStateFlow<List<RecordingSchedule>>>("_schedules")
    private val series get() = field<MutableStateFlow<List<SeriesRule>>>("_series")

    @Before fun setup() {
        // The scheduler is shared by the whole test run: put it back afterwards.
        saved["loadedOnce"] = field<Boolean>("loadedOnce")
        saved["schedules"] = schedules.value
        saved["series"] = series.value
        setField("loadedOnce", true)
        mockkObject(LiveTvFiles, LiveTvPreferences, RecordingPlatform, LiveTvClock, LiveTvRecorder, RecordingNotices)
        every { LiveTvFiles.writeSmallAtomic(any(), any(), any(), any()) } returns true
        every { LiveTvPreferences.currentSettings() } returns LiveTvSettings()
        every { LiveTvClock.nowMs() } returns now
        every { RecordingPlatform.scheduleAlarm(any(), any()) } just Runs
        every { RecordingNotices.show(any()) } just Runs
        every { LiveTvRecorder.stopServiceIfIdle() } just Runs
        every { LiveTvRecorder.delete(any()) } just Runs
    }

    @After fun cleanup() {
        unmockkObject(LiveTvFiles, LiveTvPreferences, RecordingPlatform, LiveTvClock, LiveTvRecorder, RecordingNotices)
        schedules.value = @Suppress("UNCHECKED_CAST") (saved["schedules"] as List<RecordingSchedule>)
        series.value = @Suppress("UNCHECKED_CAST") (saved["series"] as List<SeriesRule>)
        setField("loadedOnce", saved["loadedOnce"])
    }

    private fun recording(id: String, startMs: Long, status: RecordingStatus = RecordingStatus.DONE, keep: Boolean = false) =
        LiveTvRecording(id = id, channelKey = "ch", channelName = "Channel", channelLogo = null, title = "Show",
            programStartMs = startMs, startedAtMs = startMs, stopAtMs = now + 240_000, status = status,
            dir = id, seriesId = "series", keepForever = keep)

    /** An earlier show recording on the channel, with the usual 5 extra minutes unless [stopAt] says otherwise. */
    private fun startWithEarlierShow(programStop: Long, stopAt: Long = programStop + 300_000) {
        every { LiveTvRecorder.extend(any(), any()) } just Runs
        every { LiveTvRecorder.start(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
            recording("earlier", now - 3_600_000, RecordingStatus.RECORDING).copy(programStopMs = programStop, stopAtMs = stopAt)
    }

    @Test fun anEarlierShowInItsExtraTimeEndsItForTheNextShow() {
        schedules.value = listOf(RecordingSchedule("late", snapshot, "Next", null, null, now - 30_000, now + 3_600_000, false))
        startWithEarlierShow(programStop = now - 30_000)

        LiveTvRecordingScheduler.fire("late")

        verify(timeout = 5_000) { RecordingPlatform.scheduleAlarm("late", now + 5_000) }
        verify(exactly = 1) { LiveTvRecorder.extend("earlier", now) }
    }

    @Test fun anEarlierShowStillOnKeepsAllOfItself() {
        schedules.value = listOf(RecordingSchedule("early", snapshot, "Next", null, null, now + 60_000, now + 3_600_000, false))
        startWithEarlierShow(programStop = now + 60_000)

        LiveTvRecordingScheduler.fire("early")

        verify(timeout = 5_000) { RecordingPlatform.scheduleAlarm("early", now + 65_000) }
        verify(exactly = 1) { LiveTvRecorder.extend("earlier", now + 60_000) }
    }

    @Test fun anEarlierShowKeepsTheExtraTimeTheNextOneDoesNotNeed() {
        schedules.value = listOf(RecordingSchedule("gap", snapshot, "Next", null, null, now + 90_000, now + 3_600_000, false))
        startWithEarlierShow(programStop = now - 100_000)

        LiveTvRecordingScheduler.fire("gap")

        verify(timeout = 5_000) { RecordingPlatform.scheduleAlarm("gap", now + 95_000) }
        verify(exactly = 1) { LiveTvRecorder.extend("earlier", now + 90_000) }
    }

    @Test fun anotherStopTimeThanTheExtraTimeIsLeftAlone() {
        schedules.value = listOf(RecordingSchedule("kept", snapshot, "Next", null, null, now - 30_000, now + 3_600_000, false))
        startWithEarlierShow(programStop = now - 30_000, stopAt = now + 1_800_000)

        LiveTvRecordingScheduler.fire("kept")

        verify(timeout = 5_000) { RecordingPlatform.scheduleAlarm("kept", now + 1_805_000) }
        verify(exactly = 0) { LiveTvRecorder.extend(any(), any()) }
    }

    @Test fun aShowWaitsWhileTheEarlierOneIsStillRecordingItsExtraTime() {
        val next = RecordingSchedule("next", snapshot, "Next", null, null, now + 60_000, now + 3_600_000, false)
        schedules.value = listOf(next)
        every { LiveTvRecorder.start(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
            recording("earlier", now - 3_600_000, RecordingStatus.RECORDING)

        LiveTvRecordingScheduler.fire("next")

        verify(timeout = 5_000) { RecordingPlatform.scheduleAlarm("next", now + 245_000) }
        assertEquals(listOf(now + 245_000), schedules.value.map { it.nextTryMs })
        verify(exactly = 0) { RecordingNotices.show(any()) }
    }

    @Test fun aShowTriesAgainInSecondsWhileTheEarlierOneIsClosing() {
        val next = RecordingSchedule("closing", snapshot, "Next", null, null, now, now + 3_600_000, false)
        schedules.value = listOf(next)
        every { LiveTvRecorder.start(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
            recording("earlier", now - 3_600_000, RecordingStatus.RECORDING).copy(stopAtMs = now)

        LiveTvRecordingScheduler.fire("closing")

        verify(timeout = 5_000) { RecordingPlatform.scheduleAlarm("closing", now + 5_000) }
    }

    @Test fun theNextShowStartsAsTheEarlierOneEndsNotAtTheRetry() {
        val next = RecordingSchedule("handover", snapshot, "Next", null, null, now, now + 3_600_000, false)
        schedules.value = listOf(next)
        val earlier = recording("earlier", now - 3_600_000, RecordingStatus.RECORDING).copy(stopAtMs = now)
        val list = MutableStateFlow(listOf(earlier))
        every { LiveTvRecorder.recordings } returns list
        every { LiveTvRecorder.start(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns earlier

        LiveTvRecordingScheduler.fire("handover")
        verify(timeout = 5_000) { RecordingPlatform.scheduleAlarm("handover", now + 5_000) }

        // The earlier one has closed: the channel is free.
        every { LiveTvRecorder.start(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
            recording("second", now, RecordingStatus.RECORDING)
        list.value = emptyList()

        verify(timeout = 4_000) { RecordingNotices.show(any()) }
        assertTrue(schedules.value.isEmpty())
    }

    @Test fun aStartThatFailsIsNotAnnouncedAsRecording() {
        val next = RecordingSchedule("broken", snapshot, "Next", null, null, now, now + 3_600_000, false)
        schedules.value = listOf(next)
        every { LiveTvRecorder.start(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
            recording("broken", now, RecordingStatus.FAILED)

        LiveTvRecordingScheduler.fire("broken")

        // The service the alarm started doesn't stay up with nothing to record.
        verify(timeout = 5_000) { LiveTvRecorder.stopServiceIfIdle() }
        verify(timeout = 5_000) { LiveTvFiles.writeSmallAtomic(any(), any(), any(), any()) }
        Thread.sleep(500)
        assertEquals(emptyList(), schedules.value)
        verify(exactly = 0) { RecordingNotices.show(any()) }
    }

    @Test fun keepTheLastSparesKeptRecordingsAndIgnoresFailedOnes() {
        series.value = listOf(SeriesRule("series", snapshot, "Show"))
        every { LiveTvRecorder.recordings } returns MutableStateFlow(listOf(
            recording("failed", now - 1_000, RecordingStatus.FAILED),
            recording("newest", now - 2_000),
            recording("kept", now - 3_000, keep = true),
            recording("old", now - 4_000),
        ))

        LiveTvRecordingScheduler.setKeep("series", 1)

        verify(timeout = 5_000) { LiveTvRecorder.delete("old") }
        verify(exactly = 1) { LiveTvRecorder.delete(any()) }
    }
}
