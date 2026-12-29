package com.nuvio.app.features.livetv.ui

import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.LiveTvRepository
import com.nuvio.app.features.livetv.data.PrefValue
import com.nuvio.app.features.livetv.model.LiveChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** "Start in Full Screen": the first time Live TV opens after the app starts, your last channel plays. */
internal object LiveTvAutoPlay {
    private const val STARTING = "auto_play_starting"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var done = false

    /** The app was opened again (not just turned or brought back). */
    fun appOpened() { done = false }

    /** The channel to play now, with the show on it, or null when there's nothing to start. */
    suspend fun channel(): Pair<LiveChannel, String?>? {
        if (done) return null
        done = true
        if (!LiveTvPreferences.currentSettings().autoPlayLastChannel) return null
        val profile = LiveTvPreferences.activeProfile.value
        val key = LiveTvPreferences.currentUserState().lastChannelKey ?: return null
        // The app closed while starting this channel last time: not again on its own, or Live TV could never open.
        val stuck = (LiveTvPreferences.rawDevice.value[STARTING] as? PrefValue.Str)?.value == key
        if (stuck) {
            LiveTvPreferences.editDevice { it.remove(STARTING) }
            return null
        }
        // Hidden channels, locked groups and adult channels under the parental lock aren't in this list.
        val channel = withTimeoutOrNull(15_000) {
            LiveTvViewState.list.first { state -> state.visible.any { it.key == key } }.visible.first { it.key == key }
        } ?: return null
        if (LiveTvPreferences.currentPlaylists().none { it.id == channel.sourceId && it.liveEnabled && !it.sportsOnly }) return null
        if (LiveTvPreferences.activeProfile.value != profile) return null
        LiveTvPreferences.editDevice { it[STARTING] = PrefValue.Str(key) }
        scope.launch {
            delay(12_000)
            LiveTvPreferences.editDevice { it.remove(STARTING) }
        }
        return channel to withContext(Dispatchers.Default) { LiveTvRepository.nowNext(listOf(key))[key]?.now?.title }
    }
}
