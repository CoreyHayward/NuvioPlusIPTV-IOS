package com.nuvio.app.features.livetv.record

import android.app.Application
import com.nuvio.app.features.livetv.AtomicFileHostShadow
import com.nuvio.app.features.livetv.HostFileIdentityRule
import com.nuvio.app.features.livetv.data.LiveTvAtomicSmallFile
import com.nuvio.app.features.livetv.data.LiveTvFiles
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.model.*
import io.mockk.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import kotlin.test.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, shadows = [AtomicFileHostShadow::class])
class RecordingResumeTest {
    private val now = 1_800_000_000_000L
    private val channel = LiveChannel("ch", "source", "Source", "Channel", null, null, null, "group", "Group", 1, "https://example.invalid/live")
    @get:Rule val fileIdentity = HostFileIdentityRule()
    private lateinit var root: File
    private var wasLoaded = false

    private val loadedOnce = LiveTvRecordingScheduler::class.java.getDeclaredField("loadedOnce").apply { isAccessible = true }

    /** As if the app had been closed and opened again. */
    private fun restart() {
        val field = RecordingResumeNotes::class.java.getDeclaredField("startedHere").apply { isAccessible = true }
        (field.get(RecordingResumeNotes) as HashSet<*>).clear()
    }

    private fun recording(id: String, stopAtMs: Long) = LiveTvRecording(id = id, channelKey = "ch", channelName = "Channel",
        channelLogo = null, title = id, programStartMs = now - 60_000, startedAtMs = now - 60_000, stopAtMs = stopAtMs, dir = id)

    @Before fun setup() {
        wasLoaded = loadedOnce.get(LiveTvRecordingScheduler) as Boolean
        loadedOnce.set(LiveTvRecordingScheduler, true)
        mockkObject(LiveTvFiles, LiveTvPreferences, LiveTvClock, LiveTvRecorder)
        // The real private-file store, which only takes the names it knows.
        root = Files.createTempDirectory("nuvio-resume-").toFile()
        val store = LiveTvAtomicSmallFile(root)
        every { LiveTvFiles.readSmallAtomic(any(), any(), any()) } answers { store.read(firstArg(), secondArg(), thirdArg()) }
        every { LiveTvFiles.writeSmallAtomic(any(), any(), any(), any()) } answers { store.write(firstArg(), secondArg(), thirdArg(), lastArg()) }
        every { LiveTvClock.nowMs() } returns now
        every { LiveTvRecorder.start(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
            recording("again", now + 600_000)
        restart()
    }

    @After fun cleanup() {
        restart()
        unmockkObject(LiveTvFiles, LiveTvPreferences, LiveTvClock, LiveTvRecorder)
        loadedOnce.set(LiveTvRecordingScheduler, wasLoaded)
        root.deleteRecursively()
    }

    @Test fun aStopTimeChangedWhileRecordingIsTheOneCarriedOn() {
        RecordingResumeNotes.started(recording("longer", now + 600_000), ChannelSnapshot.of(channel))
        RecordingResumeNotes.changed(recording("longer", now + 900_000))
        RecordingResumeNotes.changed(recording("never-started", now + 900_000))
        restart()

        assertEquals(listOf(now + 900_000), RecordingResumeNotes.takeInterrupted().map { it.recording.stopAtMs })
    }

    @Test fun aCutOffRecordingWithTimeLeftIsStartedAgainOnce() = runBlocking {
        val snapshot = ChannelSnapshot.of(channel)
        RecordingResumeNotes.started(recording("left", now + 600_000), snapshot)
        RecordingResumeNotes.started(recording("over", now - 1_000), snapshot)
        RecordingResumeNotes.started(recording("stopped", now + 600_000), snapshot)
        RecordingResumeNotes.ended("stopped")
        // Still running in this process: not cut off.
        assertTrue(RecordingResumeNotes.takeInterrupted().isEmpty())

        restart()
        LiveTvRecordingScheduler.resumeInterrupted()
        LiveTvRecordingScheduler.resumeInterrupted()

        verify(exactly = 1) { LiveTvRecorder.start(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) }
        verify { LiveTvRecorder.start(any(), any(), "left", any(), any(), now - 60_000, any(), now + 600_000, any(), any(), any(), any(), any(), any()) }
    }
}
