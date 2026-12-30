package com.nuvio.app.features.livetv.record

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.nuvio.app.features.livetv.data.LiveTvDirs
import com.nuvio.app.features.livetv.data.LiveTvFiles
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.liveTvJson
import com.nuvio.app.features.livetv.model.EpgProgram
import com.nuvio.app.features.livetv.model.LiveTvClock
import com.nuvio.app.features.livetv.sports.GameOfShow
import com.nuvio.app.features.livetv.sports.SportsEvent
import com.nuvio.app.features.livetv.sports.SportsEventCodec
import com.nuvio.app.features.livetv.sports.SportsLive
import com.nuvio.app.features.livetv.sports.SportsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/**
 * Which game a recording is, kept with it: the Sports pages only know games of the last days, a recording can stay for
 * months. Its card shows both teams and never the score.
 */
internal object RecordingGames {
    private const val FILE = "recording_games_v1.json"
    private const val MOST = 500
    private val lock = Mutex()
    private var loaded = false
    /** Recording id -> its game, as [SportsEventCodec] writes it. */
    private val kept = LinkedHashMap<String, String>()

    /** The recording as the guide listed it. */
    private fun listing(r: LiveTvRecording): EpgProgram {
        val start = r.programStartMs.takeIf { it > 0 } ?: r.startedAtMs
        val stop = r.programStopMs.takeIf { it > start } ?: r.stopAtMs
        return EpgProgram(startMs = start, stopMs = stop, title = r.title, description = r.description, episode = r.episode)
    }

    private fun load() {
        if (loaded) return
        loaded = true
        runCatching { LiveTvFiles.readSmall(LiveTvDirs.STATE, FILE)?.let { liveTvJson.decodeFromString<Map<String, String>>(it) } }.getOrNull()?.let(kept::putAll)
    }

    /** The recording's game: the one kept, else found now (and kept). */
    suspend fun gameOf(r: LiveTvRecording): SportsEvent? = withContext(Dispatchers.Default) {
        lock.withLock {
            load()
            kept[r.id]?.let { SportsEventCodec.decode(it)?.firstOrNull() }?.let { return@withLock it }
            val found = find(r.channelKey, listing(r)) ?: return@withLock null
            kept[r.id] = SportsEventCodec.encode(listOf(found))
            while (kept.size > MOST) kept.remove(kept.keys.first())
            runCatching { LiveTvFiles.writeSmall(LiveTvDirs.STATE, FILE, liveTvJson.encodeToString<Map<String, String>>(kept.toMap())) }
            found
        }
    }

    fun find(channelKey: String?, p: EpgProgram): SportsEvent? =
        if (!SportsRepository.settings.value.showInSidebar) null
        else GameOfShow.find(channelKey, p, SportsRepository.known.value, SportsRepository.matches.value, SportsLive.cardByChannel.value, LiveTvClock.nowMs())

    /** Notes the games of the latest recordings while the Sports pages still know them. */
    suspend fun keepLatest() {
        val since = LiveTvClock.nowMs() - 36 * 3_600_000L
        LiveTvRecorder.recordings.value.filter { it.startedAtMs > since }.forEach { r ->
            try { gameOf(r) } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        }
    }
}

/** The game [r] is, or null (also with Show posters off). */
@Composable
internal fun rememberRecordingGame(r: LiveTvRecording?): SportsEvent? {
    if (r == null || !LiveTvPreferences.settings.value.showPosters) return null
    var game by remember(r.id) { mutableStateOf<SportsEvent?>(null) }
    LaunchedEffect(r.id, r.title) {
        // Found at once when it was kept; else once the scores have loaded. Older ones aren't looked for again.
        game = RecordingGames.gameOf(r)
        if (game == null && r.startedAtMs > LiveTvClock.nowMs() - 8L * 24 * 3_600_000L) {
            combine(SportsRepository.known, SportsRepository.matches) { _, _ -> Unit }.conflate().first {
                game = RecordingGames.gameOf(r)
                game != null
            }
        }
    }
    return game
}
