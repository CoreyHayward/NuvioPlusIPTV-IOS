package com.nuvio.app.features.livetv.record

import android.app.Application
import com.nuvio.app.features.livetv.data.LiveTvFiles
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.model.*
import io.mockk.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RecordingStartRacesTest {
    private val now = 1_800_000_000_000L
    private val channel = LiveChannel("ch", "source", "Source", "Channel", null, null, null, "group", "Group", 1, "https://example.invalid/live")
    private var wasLoaded = false
    private var wereSchedules: List<RecordingSchedule> = emptyList()

    private fun field(name: String) = LiveTvRecordingScheduler::class.java.getDeclaredField(name).apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    private val schedules get() = field("_schedules").get(LiveTvRecordingScheduler) as MutableStateFlow<List<RecordingSchedule>>

    @Before fun setup() {
        // The scheduler is shared by the whole test run: put it back afterwards.
        wasLoaded = field("loadedOnce").get(LiveTvRecordingScheduler) as Boolean
        wereSchedules = schedules.value
        schedules.value = emptyList()
        field("loadedOnce").set(LiveTvRecordingScheduler, true)
        mockkObject(LiveTvFiles, LiveTvPreferences, RecordingPlatform, LiveTvClock, LiveTvRecorder, RecordingNotices)
        every { LiveTvFiles.writeSmallAtomic(any(), any(), any(), any()) } returns true
        every { LiveTvPreferences.currentSettings() } returns LiveTvSettings()
        every { LiveTvClock.nowMs() } returns now
        every { RecordingPlatform.scheduleAlarm(any(), any()) } just Runs
        every { RecordingNotices.show(any()) } just Runs
        every { LiveTvRecorder.stopServiceIfIdle() } just Runs
    }

    @After fun cleanup() {
        unmockkObject(LiveTvFiles, LiveTvPreferences, RecordingPlatform, LiveTvClock, LiveTvRecorder, RecordingNotices)
        schedules.value = wereSchedules
        field("loadedOnce").set(LiveTvRecordingScheduler, wasLoaded)
    }

    @Test fun recordNowWaitsForTheEarlierShowStillRecording() {
        every { LiveTvRecorder.activeFor(any()) } returns LiveTvRecording(id = "earlier", channelKey = "ch",
            channelName = "Channel", channelLogo = null, title = "Earlier", programStartMs = now - 3_600_000,
            startedAtMs = now - 3_600_000, stopAtMs = now + 240_000, status = RecordingStatus.RECORDING, dir = "earlier")

        LiveTvRecordingScheduler.add(channel, EpgProgram(startMs = now - 60_000, stopMs = now + 3_600_000, title = "Next"))

        verify(timeout = 5_000) { RecordingPlatform.scheduleAlarm(any(), now + 240_000) }
        assertEquals(listOf("Next"), schedules.value.map { it.title })
    }

    @Test fun recordNowTakesOverFromAnEarlierShowsExtraTime() {
        every { LiveTvRecorder.activeFor(any()) } returns LiveTvRecording(id = "earlier", channelKey = "ch",
            channelName = "Channel", channelLogo = null, title = "Earlier", programStartMs = now - 3_600_000,
            programStopMs = now - 60_000, startedAtMs = now - 3_600_000, stopAtMs = now + 240_000,
            status = RecordingStatus.RECORDING, dir = "earlier")
        every { LiveTvRecorder.extend(any(), any()) } just Runs

        LiveTvRecordingScheduler.add(channel, EpgProgram(startMs = now - 60_000, stopMs = now + 3_600_000, title = "Next"))

        verify(timeout = 5_000) { RecordingPlatform.scheduleAlarm(any(), now + 5_000) }
        verify(exactly = 1) { LiveTvRecorder.extend("earlier", now) }
    }

    @Test fun anAlarmWaitsWhileTheSchedulesAreStillBeingRead() {
        field("loadedOnce").set(LiveTvRecordingScheduler, false)
        val reading = CountDownLatch(1)
        val finish = CountDownLatch(1)
        every { LiveTvFiles.readSmallAtomic(any(), any()) } answers {
            reading.countDown()
            finish.await(10, TimeUnit.SECONDS)
            null
        }
        every { LiveTvFiles.readSmall(any(), any()) } returns null
        every { LiveTvFiles.exists(any(), any()) } returns false

        LiveTvRecordingScheduler.fire("first")
        assertTrue(reading.await(5, TimeUnit.SECONDS))
        LiveTvRecordingScheduler.fire("second")
        Thread.sleep(500)
        verify(exactly = 0) { LiveTvRecorder.stopServiceIfIdle() }

        finish.countDown()
        verify(timeout = 5_000, exactly = 2) { LiveTvRecorder.stopServiceIfIdle() }
    }

    @Test fun aStopRightAfterAStartWaitsForTheServiceToShowItsNotification() {
        val app = RuntimeEnvironment.getApplication()
        LiveTvRecordingService.start(app)
        LiveTvRecordingService.start(app)
        LiveTvRecordingService.stop(app)
        assertNull(shadowOf(app).nextStoppedService)

        val controller = Robolectric.buildService(LiveTvRecordingService::class.java).create().startCommand(0, 1)
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
        // Stopped by its start id, so Android keeps it for any start asked for since.
        assertEquals(1, shadowOf(controller.get()).stopSelfId)
        // The second start was asked for before the stop, so it stops too.
        controller.startCommand(0, 2)
        assertEquals(2, shadowOf(controller.get()).stopSelfId)
        controller.destroy()
    }
}
