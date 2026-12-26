package com.nuvio.app.features.livetv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.nuvio.app.features.livetv.model.LiveChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * [LiveTvViewState.search] once typing pauses, off the main thread: on a big playlist one search
 * takes long enough to hold the keyboard up. Null until there's a first answer; after that the last
 * answer stays while the next is worked out.
 */
@Composable
internal fun rememberChannelSearch(channels: List<LiveChannel>, query: String): List<LiveChannel>? {
    val found by produceState<List<LiveChannel>?>(null, channels, query) {
        if (query.isBlank()) {
            value = null
            return@produceState
        }
        delay(TYPING_PAUSE_MS)
        value = withContext(Dispatchers.Default) { LiveTvViewState.search(channels, query) }
    }
    return found
}

private const val TYPING_PAUSE_MS = 150L
