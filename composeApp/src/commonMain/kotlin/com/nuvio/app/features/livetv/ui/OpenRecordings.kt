package com.nuvio.app.features.livetv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.LiveTvRepository
import com.nuvio.app.features.livetv.parental.ParentalControls
import com.nuvio.app.features.livetv.record.LiveTvRecording
import com.nuvio.app.features.livetv.record.openRecordings

/** [recordings] without the ones the PIN is still needed for. */
@Composable
internal fun rememberOpenRecordings(recordings: List<LiveTvRecording>): List<LiveTvRecording> {
    val channels by LiveTvRepository.channels.collectAsStateWithLifecycle()
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val user by LiveTvPreferences.userState.collectAsStateWithLifecycle()
    val unlocked by ParentalControls.unlocked.collectAsStateWithLifecycle()
    return remember(recordings, channels, settings, user, unlocked) {
        openRecordings(recordings, channels, settings, user, unlocked)
    }
}
