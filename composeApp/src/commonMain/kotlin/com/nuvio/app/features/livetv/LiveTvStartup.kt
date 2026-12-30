package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.LiveTvRepository
import com.nuvio.app.features.livetv.ondemand.OnDemandRepository
import com.nuvio.app.features.livetv.record.LiveTvRecordingScheduler
import com.nuvio.app.features.livetv.reminders.LiveTvReminders
import com.nuvio.app.features.livetv.sports.SportsReminders
import com.nuvio.app.features.livetv.sports.SportsRepository
import com.nuvio.app.features.livetv.sync.LiveTvCloudSync
import com.nuvio.app.features.livetv.sync.LiveTvDriveSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Starts Live TV's background work once the preferences are installed: updates and Drive sync. */
internal object LiveTvStartup {
    private var started = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun start() {
        if (started) return
        started = true
        val playlists = LiveTvPreferences.currentPlaylists()
        com.nuvio.app.features.livetv.model.LiveTvLoadReport.add(
            "Live TV started: ${playlists.count { it.liveEnabled }} of ${playlists.size} playlists on, ${LiveTvPreferences.currentEpgSources().size} guides"
        )
        AppSettled.noteStarted()
        // Nothing to do until a playlist exists; the first one added starts the repository.
        // The first screen is drawn first; the saved channel list and guide load a little after
        // it, not during its loading (that read took the processor and memory the first screen
        // needed). Opening Live TV, Sports, Multiview or a Home Live TV row loads them straight
        // away (those ask for them themselves), so nothing waits on this.
        if (LiveTvPreferences.currentPlaylists().isNotEmpty() || LiveTvPreferences.currentEpgSources().isNotEmpty()) {
            scope.launch {
                AppSettled.awaitDrawn(maxWaitMs = 30_000L)
                delay(10_000L)
                LiveTvRepository.ensureLoaded(updateCheckDelayMs = 8_000L)
            }
        }
        // Unlocked groups lock again once the app has been left for a while.
        scope.launch(Dispatchers.Main) {
            com.nuvio.app.core.sync.AppForegroundMonitor.events().collect {
                com.nuvio.app.features.livetv.parental.ParentalControls.appVisible(
                    it == com.nuvio.app.core.sync.AppVisibility.Foreground, com.nuvio.app.features.livetv.model.LiveTvClock.nowMs())
            }
        }
        LiveTvDriveSync.start()
        LiveTvCloudSync.start()
        OnDemandRepository.start()
        // Home rows (Live TV, Sports, On Demand) in Home's row list and Settings › Homescreen.
        com.nuvio.app.features.livetv.home.HomeLiveRows.start()
        LiveTvRecordingScheduler.start()
        LiveTvReminders.start()
        // Sports: scores for followed teams, game reminders and alerts (its own loop stops when Sports is off).
        SportsRepository.start()
        SportsReminders.start()
        // Recordings keep which game they are while it is still known, for their card later on.
        scope.launch {
            while (true) {
                kotlinx.coroutines.delay(90_000)
                com.nuvio.app.features.livetv.record.RecordingGames.keepLatest()
            }
        }
    }
}
