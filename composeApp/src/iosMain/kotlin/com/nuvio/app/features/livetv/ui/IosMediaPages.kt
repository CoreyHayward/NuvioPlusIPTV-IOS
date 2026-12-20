package com.nuvio.app.features.livetv.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.features.downloads.DownloadEnqueueResult
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.core.ui.LocalVerticalBarPadding
import com.nuvio.app.core.ui.LocalVerticalBarWidth
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.trailer.TrailerPlaybackResolver
import com.nuvio.app.features.trailer.TrailerPlaybackSource
import com.nuvio.app.features.trailer.TrailerPlaybackState
import com.nuvio.app.features.trailer.TrailerProgressiveDownloadOption
import com.nuvio.app.features.trailer.TrailerPlayer
import com.nuvio.app.features.player.FullscreenPlayerDialog
import com.nuvio.app.features.player.LockPlayerToLandscape
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.URLBuilder
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import platform.AVFoundation.AVMetadataFormatID3Metadata
import platform.AVFoundation.AVMetadataFormatiTunesMetadata
import platform.AVFoundation.AVURLAsset
import platform.Foundation.NSFileManager
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSURL
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerMode
import platform.UIKit.UIDocumentPickerViewController
import platform.darwin.NSObject
import kotlin.random.Random
import kotlin.coroutines.resume

internal data class IosVideoClip(
    val id: String,
    val title: String,
    val channel: String = "",
    val duration: String = "",
    val channelId: String = "",
) {
    val watchUrl: String get() = "https://www.youtube.com/watch?v=$id"
}

internal data class IosMusicTrack(
    val id: String,
    val title: String,
    val uri: String,
    val artist: String = "Unknown Artist",
    val albumName: String? = null,
    val duration: String = "",
    val starred: Boolean? = null,
    val playlistEntryId: String? = null,
)

internal object IosMediaStorage {
    private val defaults get() = NSUserDefaults.standardUserDefaults

    fun readVideos(profile: Int, key: String): List<IosVideoClip> = decodeVideos(defaults.stringForKey(videoKey(profile, key)))

    fun writeVideos(profile: Int, key: String, clips: List<IosVideoClip>) {
        defaults.setObject(encodeVideos(clips), forKey = videoKey(profile, key))
    }

    fun readBoolPreference(profile: Int, feature: String, name: String, default: Boolean): Boolean =
        defaults.stringForKey(preferenceKey(profile, feature, name))?.toBooleanStrictOrNull() ?: default

    fun writeBoolPreference(profile: Int, feature: String, name: String, value: Boolean) {
        defaults.setObject(value.toString(), forKey = preferenceKey(profile, feature, name))
    }

    fun readIntPreference(profile: Int, feature: String, name: String, default: Int): Int =
        defaults.stringForKey(preferenceKey(profile, feature, name))?.toIntOrNull() ?: default

    fun writeIntPreference(profile: Int, feature: String, name: String, value: Int) {
        defaults.setObject(value.toString(), forKey = preferenceKey(profile, feature, name))
    }

    fun readMusic(profile: Int): List<IosMusicTrack> {
        val raw = defaults.stringForKey(musicKey(profile)) ?: return emptyList()
        val rows = runCatching { Json.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return emptyList()
        return rows.mapNotNull { element ->
            val row = element as? JsonArray ?: return@mapNotNull null
            val id = row.getOrNull(0).stringOrNull() ?: return@mapNotNull null
            val title = row.getOrNull(1).stringOrNull() ?: return@mapNotNull null
            val uri = row.getOrNull(2).stringOrNull() ?: return@mapNotNull null
            IosMusicTrack(
                id, title, uri,
                artist = row.getOrNull(3).stringOrNull().orEmpty().ifBlank { "Unknown Artist" },
                albumName = row.getOrNull(4).stringOrNull(),
                duration = row.getOrNull(5).stringOrNull().orEmpty(),
            )
        }.distinctBy { it.id }
    }

    fun writeMusic(profile: Int, tracks: List<IosMusicTrack>) {
        writeMusicRows(musicKey(profile), tracks)
    }

    fun readMusicShelf(profile: Int, shelf: String): List<IosMusicTrack> =
        decodeMusicRows(defaults.stringForKey("ios_media_music_p" + profile + "_" + shelf), preserveDuplicates = shelf == "queue")

    fun writeMusicShelf(profile: Int, shelf: String, tracks: List<IosMusicTrack>) {
        writeMusicRows("ios_media_music_p" + profile + "_" + shelf, tracks, preserveDuplicates = shelf == "queue")
    }

    fun addMusicHistory(profile: Int, track: IosMusicTrack) {
        writeMusicShelf(profile, "history", (listOf(track) + readMusicShelf(profile, "history").filterNot { it.id == track.id }).take(200))
    }

    fun toggleMusicFavorite(profile: Int, track: IosMusicTrack): Boolean {
        val current = readMusicShelf(profile, "favorites")
        val exists = current.any { it.id == track.id }
        val next = if (exists) current.filterNot { it.id == track.id } else listOf(track) + current
        writeMusicShelf(profile, "favorites", next.take(500))
        return !exists
    }

    fun readCollections(profile: Int): Map<String, List<IosMusicTrack>> {
        val raw = defaults.stringForKey(collectionsKey(profile)) ?: return emptyMap()
        val root = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyMap()
        return root.mapNotNull { (name, element) ->
            val rows = element as? JsonArray ?: return@mapNotNull null
            val tracks = rows.mapNotNull { rowElement ->
                val row = rowElement as? JsonArray ?: return@mapNotNull null
                val id = row.getOrNull(0).stringOrNull() ?: return@mapNotNull null
                val title = row.getOrNull(1).stringOrNull() ?: return@mapNotNull null
                val uri = row.getOrNull(2).stringOrNull() ?: return@mapNotNull null
                IosMusicTrack(
                    id, title, uri,
                    row.getOrNull(3).stringOrNull().orEmpty().ifBlank { "Unknown Artist" },
                    row.getOrNull(4).stringOrNull(), row.getOrNull(5).stringOrNull().orEmpty(),
                )
            }
            name to tracks
        }.toMap()
    }

    fun writeCollections(profile: Int, collections: Map<String, List<IosMusicTrack>>) {
        val root = buildJsonObject {
            collections.entries.sortedBy { it.key }.forEach { (name, tracks) ->
                put(name, JsonArray(tracks.distinctBy { it.id }.map { track ->
                    JsonArray(listOf(
                        JsonPrimitive(track.id), JsonPrimitive(track.title), JsonPrimitive(track.uri),
                        JsonPrimitive(track.artist), JsonPrimitive(track.albumName.orEmpty()), JsonPrimitive(track.duration),
                    ))
                }))
            }
        }
        defaults.setObject(root.toString(), forKey = collectionsKey(profile))
    }

    @OptIn(ExperimentalForeignApi::class)
    fun forgetProfile(profile: Int) {
        if (IosMusicPlayback.profile == profile) IosMusicPlayback.stop(preserveSavedQueue = false)
        listOf("saved", "later", "history").forEach { defaults.removeObjectForKey(videoKey(profile, it)) }
        val importedFolder = "${NSHomeDirectory()}/Documents/NuvioMusic/"
        readMusic(profile).filter { it.uri.startsWith("file:") }.forEach { track ->
            val path = NSURL(string = track.uri)?.path
            if (path?.startsWith(importedFolder) == true) NSFileManager.defaultManager.removeItemAtPath(path, null)
        }
        defaults.removeObjectForKey(musicKey(profile))
        defaults.removeObjectForKey("ios_media_music_p" + profile + "_favorites")
        defaults.removeObjectForKey("ios_media_music_p" + profile + "_history")
        defaults.removeObjectForKey("ios_media_music_p" + profile + "_queue")
        defaults.removeObjectForKey(collectionsKey(profile))
        listOf("autoplay_next", "fullscreen", "skip_seconds").forEach {
            defaults.removeObjectForKey(preferenceKey(profile, "nutube", it))
        }
        IosMusicSources(profile).clear()
    }

    private fun encodeVideos(clips: List<IosVideoClip>): String = buildJsonArray {
        clips.distinctBy { it.id }.forEach { clip ->
            add(JsonArray(listOf(JsonPrimitive(clip.id), JsonPrimitive(clip.title), JsonPrimitive(clip.channel), JsonPrimitive(clip.duration), JsonPrimitive(clip.channelId))))
        }
    }.toString()

    private fun writeMusicRows(key: String, tracks: List<IosMusicTrack>, preserveDuplicates: Boolean = false) {
        val encoded = buildJsonArray {
            (if (preserveDuplicates) tracks else tracks.distinctBy { it.id }).forEach { track ->
                add(JsonArray(listOf(
                    JsonPrimitive(track.id), JsonPrimitive(track.title), JsonPrimitive(track.uri),
                    JsonPrimitive(track.artist), JsonPrimitive(track.albumName.orEmpty()), JsonPrimitive(track.duration),
                )))
            }
        }
        defaults.setObject(encoded.toString(), forKey = key)
    }

    private fun decodeMusicRows(raw: String?, preserveDuplicates: Boolean = false): List<IosMusicTrack> {
        val rows = runCatching { Json.parseToJsonElement(raw ?: "[]") as? JsonArray }.getOrNull() ?: return emptyList()
        return rows.mapNotNull { element ->
            val row = element as? JsonArray ?: return@mapNotNull null
            val id = row.getOrNull(0).stringOrNull() ?: return@mapNotNull null
            val title = row.getOrNull(1).stringOrNull() ?: return@mapNotNull null
            val uri = row.getOrNull(2).stringOrNull() ?: return@mapNotNull null
            IosMusicTrack(
                id, title, uri,
                artist = row.getOrNull(3).stringOrNull().orEmpty().ifBlank { "Unknown Artist" },
                albumName = row.getOrNull(4).stringOrNull(),
                duration = row.getOrNull(5).stringOrNull().orEmpty(),
            )
        }.let { if (preserveDuplicates) it else it.distinctBy { track -> track.id } }
    }

    private fun decodeVideos(raw: String?): List<IosVideoClip> {
        val rows = runCatching { Json.parseToJsonElement(raw ?: "[]") as? JsonArray }.getOrNull() ?: return emptyList()
        return rows.mapNotNull { element ->
            val row = element as? JsonArray ?: return@mapNotNull null
            val id = row.getOrNull(0).stringOrNull()?.takeIf { IosVideoLibrary.isVideoId(it) } ?: return@mapNotNull null
            IosVideoClip(
                id = id,
                title = row.getOrNull(1).stringOrNull().orEmpty().ifBlank { id },
                channel = row.getOrNull(2).stringOrNull().orEmpty(),
                duration = row.getOrNull(3).stringOrNull().orEmpty(),
                channelId = row.getOrNull(4).stringOrNull().orEmpty(),
            )
        }.distinctBy { it.id }
    }

    private fun JsonElement?.stringOrNull(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun videoKey(profile: Int, key: String) = "ios_media_nutube_p${profile}_$key"
    private fun musicKey(profile: Int) = "ios_media_music_p$profile"
    private fun collectionsKey(profile: Int) = "ios_media_music_collections_p$profile"
    private fun preferenceKey(profile: Int, feature: String, name: String) = "ios_media_${feature}_p${profile}_setting_$name"
}

internal object IosVideoLibrary {
    private val idPattern = Regex("[A-Za-z0-9_-]{11}")
    private val client by lazy {
        HttpClient(Darwin) {
            expectSuccess = false
            install(HttpTimeout) {
                requestTimeoutMillis = 20_000
                connectTimeoutMillis = 20_000
                socketTimeoutMillis = 20_000
            }
        }
    }

    fun isVideoId(value: String): Boolean = idPattern.matches(value)

    suspend fun search(rawQuery: String): List<IosVideoClip> = withContext(Dispatchers.Default) {
        val query = rawQuery.trim().take(250)
        require(query.isNotBlank())
        idFromInput(query)?.let { return@withContext listOf(IosVideoClip(it, it)) }
        val url = URLBuilder("https://www.youtube.com/results").apply {
            parameters.append("search_query", query)
        }.buildString()
        val response = client.get(url) {
            header("User-Agent", "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1")
            header("Accept-Language", "en-US,en;q=0.9")
        }
        check(response.status.value in 200..299) { "YouTube search returned HTTP ${response.status.value}." }
        val page = response.bodyAsText()
        require(page.length <= 8 * 1024 * 1024) { "YouTube search response is too large." }
        parseResults(parseInitialData(page))
    }

    private fun idFromInput(value: String): String? {
        if (isVideoId(value)) return value
        val url = runCatching { NSURL(string = if ("://" in value) value else "https://$value") }.getOrNull() ?: return null
        if (url.scheme !in setOf("http", "https") || url.user != null || url.password != null) return null
        val path = url.path.orEmpty().trim('/').split('/')
        val candidate = when (url.host?.lowercase()) {
            "youtu.be" -> path.firstOrNull()
            "youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com" -> when (path.firstOrNull()) {
                "watch" -> url.query?.split('&')?.firstOrNull { it.startsWith("v=") }?.removePrefix("v=")
                "live", "embed", "shorts" -> path.getOrNull(1)
                else -> null
            }
            else -> null
        }
        return candidate?.takeIf { isVideoId(it) }
    }

    private fun parseInitialData(page: String): JsonElement {
        val marker = Regex("""(?:var ytInitialData|window\["ytInitialData"\])\s*=\s*""").find(page)
            ?: error("YouTube did not return search results.")
        val start = page.indexOf('{', marker.range.last + 1)
        require(start >= 0) { "YouTube search data is missing." }
        var depth = 0
        var quoted = false
        var escaped = false
        for (index in start until page.length) {
            val char = page[index]
            if (quoted) {
                if (escaped) escaped = false
                else if (char == '\\') escaped = true
                else if (char == '"') quoted = false
            } else when (char) {
                '"' -> quoted = true
                '{' -> depth++
                '}' -> if (--depth == 0) return Json.parseToJsonElement(page.substring(start, index + 1))
            }
        }
        error("YouTube search data was incomplete.")
    }

    private fun parseResults(root: JsonElement): List<IosVideoClip> {
        val clips = linkedMapOf<String, IosVideoClip>()
        fun label(row: JsonObject, key: String): String {
            val value = row[key] as? JsonObject ?: return ""
            (value["simpleText"] as? JsonPrimitive)?.content?.let { return it }
            val runs = value["runs"] as? JsonArray ?: return ""
            return runs.firstOrNull()?.let { (it as? JsonObject)?.get("text") as? JsonPrimitive }
                ?.content.orEmpty()
        }
        fun visit(element: JsonElement, depth: Int) {
            if (depth > 24 || clips.size >= 50) return
            when (element) {
                is JsonArray -> element.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val video = element["videoRenderer"] as? JsonObject
                    if (video != null) {
                        val id = (video["videoId"] as? JsonPrimitive)?.content?.takeIf(::isVideoId) ?: return
                        clips[id] = IosVideoClip(
                            id,
                            label(video, "title").ifBlank { id },
                            label(video, "ownerText").ifBlank { label(video, "longBylineText") },
                            label(video, "lengthText"),
                        )
                    } else element.values.forEach { visit(it, depth + 1) }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return clips.values.toList()
    }
}

internal fun installIosMediaPages() {
    MediaPages.videosAvailable = AppFeaturePolicy.youTubeTrailerPlaybackEnabled
    MediaPages.continueVideos = { IosMediaQuickAccess() }
    MediaPages.forget = { profile ->
        IosMediaStorage.forgetProfile(profile)
        IosYouTubeAccounts.clearProfile(profile)
    }
    MediaPages.backgroundContent = { IosMusicPlaybackHost() }
    MediaPages.onClose = {
        if (!LiveTvPreferences.currentSettings().musicWhileBrowsing) {
            IosMusicPlayback.pause()
        }
    }
    MediaPages.content = { videos, profile, close, inline, nativeTabDestination ->
        val hasVerticalRail = LocalVerticalBarWidth.current > 0.dp
        val externalInsets = if (inline == null) {
            Modifier.padding(LocalVerticalBarPadding.current).padding(WindowInsets.safeDrawing.asPaddingValues())
        } else Modifier
        val nativeProfileControlSpace = if (inline == null && !hasVerticalRail) Modifier.padding(top = 48.dp, end = 52.dp) else Modifier
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val contentModifier = inline ?: Modifier.fillMaxSize().then(externalInsets).then(nativeProfileControlSpace)
            IosMediaPage(videos, profile, close, contentModifier, showClose = !nativeTabDestination)
        }
    }
}

@Composable
private fun IosMediaQuickAccess() {
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (MediaPages.videosAvailable && settings.videosEnabled) {
            Surface(
                modifier = Modifier.weight(1f).clickable { MediaPages.openFromHome(MediaPages.VIDEOS) },
                shape = RoundedCornerShape(14.dp),
                tonalElevation = 2.dp,
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.OndemandVideo, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("NuTube", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleSmall)
                }
            }
        }
        if (MediaPages.available && settings.musicEnabled) {
            Surface(
                modifier = Modifier.weight(1f).clickable { MediaPages.openFromHome(MediaPages.MUSIC) },
                shape = RoundedCornerShape(14.dp),
                tonalElevation = 2.dp,
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Music", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
}

@Composable
private fun IosMediaPage(videos: Boolean, profile: Int, onClose: () -> Unit, modifier: Modifier, showClose: Boolean) {
    Column(modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (videos) Icons.Filled.OndemandVideo else Icons.Filled.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                if (videos) "NuTube" else "Music",
                modifier = Modifier.weight(1f).padding(start = 10.dp),
                style = MaterialTheme.typography.titleLarge,
            )
            if (showClose) IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = "Close") }
        }
        Spacer(Modifier.height(10.dp))
        if (videos) IosNuTubePage(profile) else IosMusicPage(profile)
    }
}

@Composable
private fun IosNuTubePage(profile: Int) {
    val scope = rememberCoroutineScope()
    val accountStore = remember(profile) { IosYouTubeAccounts(profile, "nutube") }
    val youtube = remember(profile) { IosYouTubeApi(accountStore) }
    var query by remember(profile) { mutableStateOf("") }
    var searchResults by remember(profile) { mutableStateOf(emptyList<IosVideoClip>()) }
    var remoteRows by remember(profile) { mutableStateOf(emptyList<IosVideoClip>()) }
    var playlists by remember(profile) { mutableStateOf(emptyList<IosYouTubePlaylist>()) }
    var selectedPlaylist by remember(profile) { mutableStateOf<IosYouTubePlaylist?>(null) }
    var selectedChannel by remember(profile) { mutableStateOf<Pair<String, String>?>(null) }
    var remoteContinuation by remember(profile) { mutableStateOf<String?>(null) }
    var saved by remember(profile) { mutableStateOf(IosMediaStorage.readVideos(profile, "saved")) }
    var later by remember(profile) { mutableStateOf(IosMediaStorage.readVideos(profile, "later")) }
    var history by remember(profile) { mutableStateOf(IosMediaStorage.readVideos(profile, "history")) }
    var tab by remember(profile) { mutableIntStateOf(0) }
    var accountRevision by remember(profile) { mutableIntStateOf(0) }
    var showAccounts by remember(profile) { mutableStateOf(false) }
    var showSettings by remember(profile) { mutableStateOf(false) }
    var autoPlayNext by remember(profile) { mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "autoplay_next", false)) }
    var defaultFullscreen by remember(profile) { mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "fullscreen", false)) }
    var skipSeconds by remember(profile) { mutableIntStateOf(IosMediaStorage.readIntPreference(profile, "nutube", "skip_seconds", 10).coerceIn(5, 30)) }
    var fullScreen by remember(profile) { mutableStateOf(false) }
    var active by remember(profile) { mutableStateOf<IosVideoClip?>(null) }
    var source by remember(profile) { mutableStateOf<TrailerPlaybackSource?>(null) }
    var resolving by remember(profile) { mutableStateOf(false) }
    var playbackGeneration by remember(profile) { mutableIntStateOf(0) }
    var pendingDownload by remember(profile) { mutableStateOf<IosVideoClip?>(null) }
    var downloadOptions by remember(profile) { mutableStateOf(emptyList<TrailerProgressiveDownloadOption>()) }
    var selectedDownloadOption by remember(profile) { mutableStateOf<TrailerProgressiveDownloadOption?>(null) }
    var error by remember(profile) { mutableStateOf<String?>(null) }
    var status by remember(profile) { mutableStateOf<String?>(null) }
    var searchGeneration by remember(profile) { mutableIntStateOf(0) }
    var remoteRequestGeneration by remember(profile) { mutableIntStateOf(0) }
    val tabs = listOf("Search", "Home", "Trending", "Music", "Gaming", "Sports", "Subscriptions", "Library", "YouTube later", "History", "Saved", "Local later", "Downloads")
    val downloadState by DownloadsRepository.uiState.collectAsStateWithLifecycle()
    val downloaded = downloadState.items.filter { it.parentMetaId.startsWith("youtube:") }.map { item ->
        IosVideoClip(item.videoId.ifBlank { item.parentMetaId.removePrefix("youtube:") }, item.title)
    }.filter { IosVideoLibrary.isVideoId(it.id) }.distinctBy { it.id }
    val rows = when {
        selectedChannel != null -> remoteRows
        tab in 1..8 -> remoteRows
        tab == 9 -> if (accountStore.selected() != null && remoteRows.isNotEmpty()) remoteRows else history
        tab == 10 -> saved
        tab == 11 -> later
        tab == 12 -> downloaded
        else -> searchResults
    }

    fun changeList(key: String, old: List<IosVideoClip>, clip: IosVideoClip): List<IosVideoClip> {
        val next = if (old.any { it.id == clip.id }) old.filterNot { it.id == clip.id } else listOf(clip) + old
        IosMediaStorage.writeVideos(profile, key, next)
        return next
    }

    fun play(clip: IosVideoClip) {
        val generation = ++playbackGeneration
        IosMusicPlayback.pause()
        active = clip
        fullScreen = defaultFullscreen
        source = null
        error = null
        history = (listOf(clip) + history.filterNot { it.id == clip.id }).take(100)
        IosMediaStorage.writeVideos(profile, "history", history)
        DownloadsRepository.ensureLoaded()
        val localFileUri = DownloadsRepository.findPlayableDownloadByVideoId(clip.id)
            ?.let { DownloadsRepository.playableLocalFileUri(it) }
        if (localFileUri != null) {
            source = TrailerPlaybackSource(videoUrl = localFileUri)
            resolving = false
            return
        }
        resolving = true
        scope.launch {
            try {
                val resolved = TrailerPlaybackResolver.resolveFromYouTubeUrl(clip.watchUrl)
                if (generation == playbackGeneration) {
                    source = resolved
                    if (resolved == null) error = "This video could not be played on this build."
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (generation == playbackGeneration) error = failure.message ?: "This video could not be played."
            } finally {
                if (generation == playbackGeneration) resolving = false
            }
        }
    }

    fun download(clip: IosVideoClip) {
        if (resolving) return
        resolving = true
        status = null
        error = null
        scope.launch {
            try {
                val choices = TrailerPlaybackResolver.resolveProgressiveMp4OptionsFromYouTubeUrl(clip.watchUrl)
                if (choices.isEmpty()) {
                    error = "No direct MP4 format is available. iOS can download progressive MP4 streams; HLS conversion is not supported."
                    return@launch
                }
                downloadOptions = choices
                selectedDownloadOption = choices.first()
                pendingDownload = clip
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "Could not load download qualities."
            } finally {
                resolving = false
            }
        }
    }

    fun beginDownload() {
        val clip = pendingDownload ?: return
        val option = selectedDownloadOption ?: return
        pendingDownload = null
        resolving = true
        status = null
        error = null
        scope.launch {
            try {
                val result = DownloadsRepository.enqueueFromStream(
                    contentType = "movie", videoId = clip.id, parentMetaId = "youtube:${clip.id}",
                    parentMetaType = "movie", title = clip.title, logo = null, poster = null, background = null,
                    seasonNumber = null, episodeNumber = null, episodeTitle = null, episodeThumbnail = null,
                    stream = StreamItem(name = clip.title, title = clip.title, url = option.url, addonName = "NuTube", addonId = "nuvio.nutube"),
                )
                status = if (result == DownloadEnqueueResult.Started || result == DownloadEnqueueResult.Replaced) {
                    "${option.label} download started. Follow its progress in Downloads."
                } else "The download could not be started (${result.name})."
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "Download failed."
            } finally {
                resolving = false
            }
        }
    }

    LaunchedEffect(profile, tab, accountRevision, selectedPlaylist, selectedChannel) {
        val requestGeneration = ++remoteRequestGeneration
        if ((tab !in 1..9 && selectedChannel == null) || (tab == 7 && selectedPlaylist != null)) return@LaunchedEffect
        val signedIn = accountStore.selected() != null
        val requiresAccount = selectedChannel == null && tab in 6..9
        remoteRows = emptyList()
        playlists = emptyList()
        remoteContinuation = null
        if (requiresAccount && !signedIn) {
            remoteRows = if (tab == 9) history else emptyList()
            if (tab != 9) error = "Sign in to YouTube to browse subscriptions, playlists, watch later and account history."
            return@LaunchedEffect
        }
        resolving = true
        error = null
        try {
            when {
                selectedChannel != null -> {
                    val page = youtube.channelPage(selectedChannel!!.first)
                    if (requestGeneration == remoteRequestGeneration) {
                        remoteRows = page.videos
                        remoteContinuation = page.continuation
                    }
                }
                tab == 1 -> {
                    val page = youtube.homePage()
                    if (requestGeneration == remoteRequestGeneration) {
                        remoteRows = page.videos
                        remoteContinuation = page.continuation
                    }
                }
                tab == 2 -> {
                    val page = youtube.trendingPage()
                    if (requestGeneration == remoteRequestGeneration) {
                        remoteRows = page.videos
                        remoteContinuation = page.continuation
                    }
                }
                tab == 3 -> {
                    val page = youtube.categoryPage("FEmusic")
                    if (requestGeneration == remoteRequestGeneration) {
                        remoteRows = page.videos
                        remoteContinuation = page.continuation
                    }
                }
                tab == 4 -> {
                    val page = youtube.categoryPage("FEgaming")
                    if (requestGeneration == remoteRequestGeneration) {
                        remoteRows = page.videos
                        remoteContinuation = page.continuation
                    }
                }
                tab == 5 -> {
                    val page = youtube.categoryPage("FEsports")
                    if (requestGeneration == remoteRequestGeneration) {
                        remoteRows = page.videos
                        remoteContinuation = page.continuation
                    }
                }
                tab == 6 -> {
                    val page = youtube.subscriptionsPage()
                    if (requestGeneration == remoteRequestGeneration) {
                        remoteRows = page.videos
                        remoteContinuation = page.continuation
                    }
                }
                tab == 7 -> {
                    val library = youtube.library()
                    if (requestGeneration == remoteRequestGeneration) {
                        remoteRows = library.videos
                        playlists = library.playlists
                        remoteContinuation = library.continuation
                    }
                }
                tab == 8 -> {
                    val page = youtube.watchLaterPage()
                    if (requestGeneration == remoteRequestGeneration) {
                        remoteRows = page.videos
                        remoteContinuation = page.continuation
                    }
                }
                tab == 9 -> {
                    val page = youtube.historyPage()
                    if (requestGeneration == remoteRequestGeneration) {
                        remoteRows = page.videos
                        remoteContinuation = page.continuation
                    }
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (requestGeneration == remoteRequestGeneration) {
                error = failure.message ?: "Could not load this YouTube page."
                if (tab == 9) remoteRows = history
            }
        } finally {
            if (requestGeneration == remoteRequestGeneration) resolving = false
        }
    }

    LaunchedEffect(profile) { DownloadsRepository.ensureLoaded() }
    Column(Modifier.fillMaxSize()) {
      val current = active
      if (current != null) {
        val playerState = remember(current.id) { TrailerPlaybackState() }
        val skip: (Boolean) -> Unit = { forward ->
            val delta = if (forward) skipSeconds * 1_000L else -skipSeconds * 1_000L
            playerState.seekTo((playerState.snapshot.positionMs + delta).coerceAtLeast(0L))
        }
        LaunchedEffect(playerState.snapshot.isEnded, current.id, autoPlayNext, rows) {
            if (playerState.snapshot.isEnded && autoPlayNext) {
                val currentIndex = rows.indexOfFirst { it.id == current.id }
                rows.getOrNull(currentIndex + 1)?.let(::play)
            }
        }
        if (fullScreen) {
            LockPlayerToLandscape()
            FullscreenPlayerDialog(onDismiss = { fullScreen = false }) {
                TrailerPlayer(
                    source = source,
                    state = playerState,
                    isLoading = resolving,
                    errorMessage = error,
                    onRetry = { play(current) },
                    modifier = Modifier.fillMaxSize(),
                    title = current.title,
                    onExitFullscreen = { fullScreen = false },
                    onDoubleTapSeek = skip,
                    doubleTapSeekSeconds = skipSeconds,
                )
            }
        } else {
            TrailerPlayer(
                source = source,
                state = playerState,
                isLoading = resolving,
                errorMessage = error,
                onRetry = { play(current) },
                modifier = Modifier.fillMaxWidth().weight(0.6f),
                title = current.title,
                onDoubleTapSeek = skip,
                doubleTapSeekSeconds = skipSeconds,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { fullScreen = true }) { Text("Full screen") }
                TextButton(onClick = { saved = changeList("saved", saved, current) }) {
                    Text(if (saved.any { it.id == current.id }) "Remove saved" else "Save")
                }
                TextButton(onClick = { later = changeList("later", later, current) }) {
                    Text(if (later.any { it.id == current.id }) "Remove from later" else "Watch later")
                }
                val playableDownload = downloadState.items.firstOrNull { it.videoId == current.id && it.status == DownloadStatus.Completed }
                if (playableDownload == null) {
                    IconButton(onClick = { download(current) }) { Icon(Icons.Rounded.Download, contentDescription = "Download") }
                }
                TextButton(onClick = { active = null; source = null }) { Text("Back") }
            }
        }
      } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { showAccounts = true }) {
                Text(accountStore.selected()?.name ?: "Sign in to YouTube")
            }
            if (tab in 1..9) TextButton(onClick = { accountRevision++ }) { Text("Refresh") }
            TextButton(onClick = { showSettings = true }) { Text("Settings") }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            tabs.forEachIndexed { index, label ->
                TextButton(onClick = {
                    tab = index
                    selectedChannel = null
                    if (index != 7) selectedPlaylist = null
                    status = null
                }) {
                    Text(label, color = if (tab == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (selectedChannel != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { selectedChannel = null }) { Text("‹ Back") }
                Text(selectedChannel?.second.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (tab == 7 && selectedPlaylist != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { selectedPlaylist = null }) { Text("‹ Playlists") }
                Text(selectedPlaylist?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (tab == 0) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("Search YouTube or paste a link") },
                )
                Button(enabled = query.isNotBlank() && !resolving, onClick = {
                    val generation = ++searchGeneration
                    resolving = true
                    error = null
                    status = null
                    remoteContinuation = null
                    scope.launch {
                        try {
                            val result = if (accountStore.selected() != null) {
                                val page = youtube.searchPage(query)
                                if (generation == searchGeneration) remoteContinuation = page.continuation
                                page.videos
                            } else IosVideoLibrary.search(query)
                            if (generation == searchGeneration) searchResults = result
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            if (generation == searchGeneration) error = failure.message ?: "Search failed."
                        } finally {
                            if (generation == searchGeneration) resolving = false
                        }
                    }
                }) { Text("Search") }
            }
        }
        if (resolving) CircularProgressIndicator(Modifier.padding(10.dp))
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 6.dp)) }
        status?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp)) }
        if (rows.isEmpty() && !resolving && error == null) {
            Text(if (tab == 0) "Search for a video to get started." else "Nothing here yet.", modifier = Modifier.padding(16.dp))
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (tab == 7 && selectedPlaylist == null && playlists.isNotEmpty()) {
                item(key = "youtube_library_playlists_heading") {
                    Text("Playlists", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
                }
                items(playlists, key = { "playlist:" + it.id }) { playlist ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth().clickable {
                            val requestRevision = accountRevision
                            val requestGeneration = ++remoteRequestGeneration
                            resolving = true
                            error = null
                            scope.launch {
                                try {
                                    val page = youtube.playlistPage(playlist.id)
                                    if (requestGeneration == remoteRequestGeneration && requestRevision == accountRevision && tab == 7 && accountStore.selected() != null) {
                                        remoteRows = page.videos
                                        remoteContinuation = page.continuation
                                        selectedPlaylist = playlist
                                    }
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    if (requestGeneration == remoteRequestGeneration && requestRevision == accountRevision) {
                                        error = failure.message ?: "Could not open this playlist."
                                    }
                                } finally {
                                    if (requestGeneration == remoteRequestGeneration) resolving = false
                                }
                            }
                        },
                    ) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                            Text(playlist.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (playlist.videoCount.isNotBlank()) {
                                Text(playlist.videoCount, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            items(rows, key = { it.id }) { clip ->
                Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp) {
                    Row(
                        Modifier.fillMaxWidth().clickable { play(clip) }.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(clip.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val subtitle = listOf(clip.channel, clip.duration).filter { it.isNotBlank() }.joinToString(" · ")
                            if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { play(clip) }) { Text("Play") }
                        if (clip.channelId.isNotBlank()) TextButton(onClick = {
                            selectedChannel = clip.channelId to clip.channel.ifBlank { "Channel" }
                            selectedPlaylist = null
                        }) { Text("Channel") }
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { saved = changeList("saved", saved, clip) }) { Text(if (saved.any { it.id == clip.id }) "Saved" else "Save") }
                        TextButton(onClick = { later = changeList("later", later, clip) }) { Text(if (later.any { it.id == clip.id }) "Later" else "Watch later") }
                        val item = downloadState.items.firstOrNull { it.videoId == clip.id && it.parentMetaId == "youtube:${clip.id}" }
                        if (item == null) TextButton(enabled = !resolving, onClick = { download(clip) }) { Text("Download") }
                        else {
                            Text(item.status.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = { DownloadsRepository.cancelDownload(item.id) }) { Text("Remove") }
                        }
                    }
                }
            }
            if (remoteContinuation != null && (tab == 0 || selectedChannel != null || tab in 1..9)) {
                item(key = "youtube_continuation") {
                    TextButton(enabled = !resolving, onClick = {
                        val token = remoteContinuation ?: return@TextButton
                        val requestRevision = accountRevision
                        val requestTab = tab
                        val requestChannel = selectedChannel?.first
                        val requestGeneration = ++remoteRequestGeneration
                        resolving = true
                        scope.launch {
                            try {
                                val nextPage = youtube.continuationPage(token)
                                if (requestGeneration == remoteRequestGeneration && requestRevision == accountRevision && requestTab == tab && requestChannel == selectedChannel?.first) {
                                    if (tab == 0 && selectedChannel == null) {
                                        searchResults = (searchResults + nextPage.videos).distinctBy { it.id }
                                    } else {
                                        remoteRows = (remoteRows + nextPage.videos).distinctBy { it.id }
                                    }
                                    remoteContinuation = nextPage.continuation
                                }
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                if (requestGeneration == remoteRequestGeneration && requestRevision == accountRevision) {
                                    error = failure.message ?: "Could not load more YouTube videos."
                                }
                            } finally {
                                if (requestGeneration == remoteRequestGeneration) resolving = false
                            }
                        }
                    }) { Text("Load more") }
                }
            }
        }
      }
    }
    if (showAccounts) IosYouTubeAccountsDialog(
        profile = profile,
        feature = "nutube",
        onDismiss = { showAccounts = false },
        onAccountChanged = {
            accountRevision++
            searchGeneration++
            remoteRequestGeneration++
            searchResults = emptyList()
            remoteRows = emptyList()
            playlists = emptyList()
            selectedPlaylist = null
            selectedChannel = null
            remoteContinuation = null
            resolving = false
            error = null
        },
    )
    pendingDownload?.let { clip ->
        AlertDialog(
            onDismissRequest = { pendingDownload = null },
            title = { Text("Download ${clip.title}", maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Choose video quality")
                    downloadOptions.forEach { option ->
                        TextButton(
                            onClick = { selectedDownloadOption = option },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                (if (selectedDownloadOption == option) "✓ " else "") + option.label,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    Text(
                        "iOS downloads available progressive MP4 formats. HLS-only videos cannot be converted for offline download.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = selectedDownloadOption != null, onClick = ::beginDownload) { Text("Download") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDownload = null }) { Text("Cancel") }
            },
        )
    }
    if (showSettings) AlertDialog(
        onDismissRequest = { showSettings = false },
        title = { Text("NuTube playback settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = {
                    autoPlayNext = !autoPlayNext
                    IosMediaStorage.writeBoolPreference(profile, "nutube", "autoplay_next", autoPlayNext)
                }) { Text("Play next result automatically: " + if (autoPlayNext) "On" else "Off") }
                TextButton(onClick = {
                    defaultFullscreen = !defaultFullscreen
                    IosMediaStorage.writeBoolPreference(profile, "nutube", "fullscreen", defaultFullscreen)
                }) { Text("Open video full screen: " + if (defaultFullscreen) "On" else "Off") }
                TextButton(onClick = {
                    skipSeconds = if (skipSeconds >= 30) 5 else skipSeconds + 5
                    IosMediaStorage.writeIntPreference(profile, "nutube", "skip_seconds", skipSeconds)
                }) { Text("Double-tap seek: $skipSeconds seconds") }
                Text("Stream quality follows the iOS player and available YouTube stream formats.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { showSettings = false }) { Text("Done") } },
    )
}

@OptIn(ExperimentalForeignApi::class)
@Composable
private fun IosMusicPage(profile: Int) {
    val scope = rememberCoroutineScope()
    val sources = remember(profile) { IosMusicSources(profile) }
    val accountStore = remember(profile) { IosYouTubeAccounts(profile, "music") }
    val youtubeMusic = remember(profile) { IosYouTubeMusicApi(accountStore) }
    var tracks by remember(profile) { mutableStateOf(IosMediaStorage.readMusic(profile)) }
    var collections by remember(profile) { mutableStateOf(IosMediaStorage.readCollections(profile)) }
    var favorites by remember(profile) { mutableStateOf(IosMediaStorage.readMusicShelf(profile, "favorites")) }
    var recent by remember(profile) { mutableStateOf(IosMediaStorage.readMusicShelf(profile, "history")) }
    var youtubeResults by remember(profile) { mutableStateOf(emptyList<IosMusicTrack>()) }
    var youtubeQuery by remember(profile) { mutableStateOf("") }
    var route by remember(profile) { mutableStateOf(emptyList<IosMusicFolder>()) }
    var listing by remember(profile) { mutableStateOf(IosMusicListing()) }
    var query by remember(profile) { mutableStateOf("") }
    var busy by remember(profile) { mutableStateOf(false) }
    var revision by remember(profile) { mutableIntStateOf(0) }
    var saving by remember(profile) { mutableStateOf(false) }
    var saveName by remember(profile) { mutableStateOf("") }
    var playlistTrack by remember(profile) { mutableStateOf<IosMusicTrack?>(null) }
    var playlistName by remember(profile) { mutableStateOf("") }
    var navidromePlaylists by remember(profile) { mutableStateOf(emptyList<IosMusicPlaylist>()) }
    var youtubePlaylists by remember(profile) { mutableStateOf(emptyList<IosYouTubeMusicPlaylist>()) }
    var serverDialog by remember(profile) { mutableStateOf<String?>(null) }
    var serverUrl by remember(profile) { mutableStateOf("") }
    var serverUser by remember(profile) { mutableStateOf("") }
    var serverPassword by remember(profile) { mutableStateOf("") }
    var url by remember(profile) { mutableStateOf("") }
    var title by remember(profile) { mutableStateOf("") }
    var error by remember(profile) { mutableStateOf<String?>(null) }
    var scrub by remember(profile) { mutableStateOf<Float?>(null) }
    var showAccounts by remember(profile) { mutableStateOf(false) }
    var showMusicSettings by remember(profile) { mutableStateOf(false) }
    var accountRevision by remember(profile) { mutableIntStateOf(0) }
    var musicLoadGeneration by remember(profile) { mutableIntStateOf(0) }
    var remoteLikedIds by remember(profile) { mutableStateOf(emptySet<String>()) }
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val page = route.lastOrNull()
    val selectedYoutubeAccount = accountStore.selected()

    fun open(next: IosMusicFolder) {
        route = route + next
        query = ""
        error = null
    }

    fun openServer(type: String) {
        serverDialog = type
        serverUrl = if (type == "Navidrome") sources.navidromeAddress else sources.webDavAddress
        serverUser = if (type == "Navidrome") sources.navidromeUsername else sources.webDavUsername
        serverPassword = ""
        error = null
    }

    suspend fun optionalTracks(load: suspend () -> List<IosMusicTrack>): List<IosMusicTrack> = try {
        load()
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        emptyList()
    }

    LaunchedEffect(profile) {
        IosMusicPlayback.restoreQueue(profile, IosMediaStorage.readMusicShelf(profile, "queue"))
    }

    LaunchedEffect(profile, accountRevision) {
        val requestRevision = accountRevision
        if (accountStore.selected() == null) {
            remoteLikedIds = emptySet()
        } else {
            try {
                val liked = youtubeMusic.likedTracks().mapTo(linkedSetOf()) { it.id }
                if (requestRevision == accountRevision) remoteLikedIds = liked
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (requestRevision == accountRevision) remoteLikedIds = emptySet()
            }
        }
    }

    LaunchedEffect(profile, page, revision, collections, accountRevision, youtubeResults, IosMusicPlayback.queue, IosMusicPlayback.index) {
        val requestGeneration = ++musicLoadGeneration
        busy = true
        error = null
        try {
            val nextListing = when (page?.kind) {
                null -> IosMusicListing(folders = buildList {
                    add(IosMusicFolder("On this device", "device"))
                    add(IosMusicFolder("Favorites", "favorites"))
                    add(IosMusicFolder("Recently played", "history"))
                    if (accountStore.selected() != null) {
                        add(IosMusicFolder("YouTube Music home", "youtube-home"))
                        add(IosMusicFolder("YouTube Music liked music", "youtube-liked"))
                        add(IosMusicFolder("YouTube Music library songs", "youtube-library-songs"))
                        add(IosMusicFolder("YouTube Music playlists", "youtube-playlists"))
                        add(IosMusicFolder("YouTube Music history", "youtube-history"))
                    }
                    collections.keys.sorted().forEach { add(IosMusicFolder(it, "collection", it)) }
                    if (IosMusicPlayback.queue.isNotEmpty()) add(IosMusicFolder("Queue · ${IosMusicPlayback.queue.size}", "queue"))
                    if (sources.hasNavidrome) add(IosMusicFolder("Navidrome", "server", "0"))
                    if (sources.hasWebDav) add(IosMusicFolder("WebDAV", "dav"))
                })
                "device" -> IosMusicListing(tracks = tracks)
                "favorites" -> {
                    val serverRows = if (sources.hasNavidrome) optionalTracks { sources.starredTracks() } else emptyList()
                    val accountRows = if (selectedYoutubeAccount != null) optionalTracks { youtubeMusic.likedTracks() } else emptyList()
                    IosMusicListing(tracks = (favorites + serverRows + accountRows).distinctBy { it.id })
                }
                "history" -> IosMusicListing(tracks = recent)
                "youtube-search" -> IosMusicListing(tracks = youtubeResults)
                "youtube-home" -> IosMusicListing(tracks = youtubeMusic.home())
                "youtube-liked" -> IosMusicListing(tracks = youtubeMusic.likedTracks())
                "youtube-library-songs" -> IosMusicListing(tracks = youtubeMusic.librarySongs())
                "youtube-playlists" -> IosMusicListing(folders = youtubeMusic.playlists().map { IosMusicFolder(it.title, "youtube-playlist", it.id) })
                "youtube-history" -> IosMusicListing(tracks = youtubeMusic.history())
                "youtube-playlist" -> IosMusicListing(tracks = youtubeMusic.playlistTracks(page.id))
                "collection" -> IosMusicListing(tracks = collections[page.id].orEmpty())
                "queue" -> IosMusicListing(tracks = IosMusicPlayback.queue)
                "server" -> {
                    val offset = page.id.toIntOrNull() ?: 0
                    val albums = sources.albums(offset)
                    IosMusicListing(folders = buildList {
                        if (offset == 0) add(IosMusicFolder("Server playlists", "playlists"))
                        albums.forEach { add(IosMusicFolder("${it.title} · ${it.artist}", "album", it.id)) }
                        if (albums.size == 60) add(IosMusicFolder("More albums", "server", (offset + 60).toString()))
                    })
                }
                "playlists" -> IosMusicListing(folders = sources.playlists().map { IosMusicFolder(it.title, "playlist", it.id) })
                "album" -> IosMusicListing(tracks = sources.albumTracks(page.id))
                "playlist" -> IosMusicListing(tracks = sources.playlistTracks(page.id))
                "dav" -> sources.browseWebDav(page.id)
                else -> IosMusicListing()
            }
            if (requestGeneration == musicLoadGeneration) listing = nextListing
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (requestGeneration == musicLoadGeneration) {
                error = failure.message ?: "Could not load this music source."
                listing = IosMusicListing()
            }
        } finally {
            if (requestGeneration == musicLoadGeneration) busy = false
        }
    }

    val importAudio = rememberIosMusicImporter { result ->
        result.fold(
            onSuccess = { track ->
                tracks = (listOf(track) + tracks.filterNot { it.id == track.id }).take(500)
                IosMediaStorage.writeMusic(profile, tracks)
                error = null
                revision++
            },
            onFailure = { error = it.message ?: "Could not import the audio file." },
        )
    }

    val current = IosMusicPlayback.current
    val playback = IosMusicPlayback.state
    fun runPlaybackAction(action: suspend () -> Unit) {
        scope.launch {
            try {
                action()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                playback.error = failure.message ?: "Music playback could not be updated."
            }
        }
    }
    fun playTrack(rows: List<IosMusicTrack>, index: Int) {
        if (index !in rows.indices) return
        scope.launch {
            try {
                IosMusicPlayback.play(profile, rows, index, sources)
                recent = IosMediaStorage.readMusicShelf(profile, "history")
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "Could not play this track."
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (page != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { route = route.dropLast(1); query = ""; error = null }) { Text("‹ Back") }
                Text(page.title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (page.kind == "queue" && IosMusicPlayback.queue.isNotEmpty()) {
                    TextButton(onClick = { saving = true; saveName = "" }) { Text("Save queue") }
                }
                if (page.kind == "collection") {
                    TextButton(onClick = {
                        collections = collections - page.id
                        IosMediaStorage.writeCollections(profile, collections)
                        route = route.dropLast(1)
                        revision++
                    }) { Text("Delete") }
                }
                if (page.kind == "playlist") {
                    TextButton(onClick = {
                        scope.launch {
                            try {
                                sources.deletePlaylist(page.id)
                                route = route.dropLast(1)
                                revision++
                            } catch (failure: Exception) {
                                error = failure.message ?: "Could not delete this playlist."
                            }
                        }
                    }) { Text("Delete") }
                }
                if (page.kind == "youtube-playlist") {
                    TextButton(onClick = {
                        val requestRevision = accountRevision
                        val playlistId = page.id
                        scope.launch {
                            try {
                                youtubeMusic.deletePlaylist(playlistId)
                                if (requestRevision != accountRevision) return@launch
                                route = route.dropLast(1)
                                revision++
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                if (requestRevision == accountRevision) {
                                    error = failure.message ?: "Could not delete this YouTube Music playlist."
                                }
                            }
                        }
                    }) { Text("Delete") }
                }
            }
        } else {
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = importAudio) { Text("Add from Files") }
                TextButton(onClick = { showAccounts = true }) {
                    Text(accountStore.selected()?.name ?: "YouTube Music account")
                }
                TextButton(onClick = { openServer("Navidrome") }) { Text("Navidrome") }
                TextButton(onClick = { openServer("WebDAV") }) { Text("WebDAV") }
                TextButton(onClick = { showMusicSettings = true }) { Text("Settings") }
                TextButton(onClick = { revision++ }) { Text("Refresh") }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    youtubeQuery,
                    { youtubeQuery = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("Search YouTube Music") },
                )
                Button(enabled = youtubeQuery.isNotBlank() && !busy, onClick = {
                    val requestRevision = accountRevision
                    val searchText = youtubeQuery.trim()
                    error = null
                    busy = true
                    scope.launch {
                        try {
                            val matches = mutableListOf<IosMusicTrack>()
                            val sourceErrors = mutableListOf<String>()
                            matches += tracks.filter {
                                it.title.contains(searchText, true) || it.artist.contains(searchText, true) ||
                                    it.albumName.orEmpty().contains(searchText, true)
                            }
                            if (sources.hasNavidrome) {
                                try {
                                    matches += sources.search(searchText)
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    sourceErrors += failure.message ?: "Navidrome search failed."
                                }
                            }
                            if (accountStore.selected() != null) {
                                try {
                                    matches += youtubeMusic.search(searchText)
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    sourceErrors += failure.message ?: "YouTube Music search failed."
                                }
                            }
                            check(matches.isNotEmpty()) {
                                sourceErrors.joinToString(" ").ifBlank { "Connect a music source or sign in to search its catalogue." }
                            }
                            if (requestRevision == accountRevision) {
                                youtubeResults = matches.distinctBy { it.id }
                                route = route + IosMusicFolder("Music results", "youtube-search")
                                query = ""
                                if (sourceErrors.isNotEmpty()) error = sourceErrors.joinToString(" ")
                            }
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            if (requestRevision == accountRevision) error = failure.message ?: "Music search failed."
                        } finally {
                            if (requestRevision == accountRevision) busy = false
                        }
                    }
                }) { Text("Search") }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(url, { url = it }, modifier = Modifier.weight(1f), singleLine = true, label = { Text("HTTPS audio URL") })
                OutlinedTextField(title, { title = it }, modifier = Modifier.weight(1f), singleLine = true, label = { Text("Title") })
                Button(enabled = url.startsWith("https://", true) && title.isNotBlank(), onClick = {
                    val track = IosMusicTrack("url:${Random.nextLong()}", title.trim(), url.trim())
                    tracks = listOf(track) + tracks
                    IosMediaStorage.writeMusic(profile, tracks)
                    url = ""
                    title = ""
                    revision++
                }) { Text("Add") }
            }
        }
        if (current != null) {
            Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text("${current.title} · ${current.artist}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                    if (playback.snapshot.durationMs > 0L) {
                        val duration = playback.snapshot.durationMs
                        Slider(
                            value = scrub ?: (playback.snapshot.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f),
                            onValueChange = { scrub = it },
                            onValueChangeFinished = {
                                scrub?.let { playback.seekTo((duration * it).toLong()) }
                                scrub = null
                            },
                        )
                        Text("${musicClock(scrub?.let { (duration * it).toLong() } ?: playback.snapshot.positionMs)} / ${musicClock(duration)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { runPlaybackAction { IosMusicPlayback.previous(sources) } }) { Text("Previous") }
                        TextButton(onClick = { IosMusicPlayback.toggle() }) { Text(if (playback.snapshot.isPlaying) "Pause" else "Play") }
                        TextButton(onClick = { runPlaybackAction { IosMusicPlayback.next(sources) } }) { Text("Next") }
                        TextButton(onClick = { IosMusicPlayback.shuffle = !IosMusicPlayback.shuffle }) { Text(if (IosMusicPlayback.shuffle) "Shuffle on" else "Shuffle") }
                        TextButton(onClick = { IosMusicPlayback.repeatMode = (IosMusicPlayback.repeatMode + 1) % 3 }) {
                            Text(listOf("Repeat off", "Repeat all", "Repeat one")[IosMusicPlayback.repeatMode])
                        }
                        TextButton(onClick = {
                            IosMusicPlayback.stop(preserveSavedQueue = true)
                            IosMusicPlayback.restoreQueue(profile, IosMediaStorage.readMusicShelf(profile, "queue"))
                        }) { Text("Stop") }
                    }
                    playback.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 6.dp)) }
        if (page != null && listing.tracks.isNotEmpty()) {
            OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Filter tracks") })
        }
        if (busy) CircularProgressIndicator(Modifier.padding(10.dp))
        if (!busy && listing.folders.isEmpty() && listing.tracks.isEmpty() && error == null) {
            Text(if (page == null) "Add music from Files or connect a music server." else "This list is empty.", modifier = Modifier.padding(16.dp))
        }
        val visibleFolders = listing.folders.filter { it.title.contains(query, true) }
        val visibleTracks = listing.tracks.mapIndexed { sourceIndex, track -> sourceIndex to track }.filter { (_, track) ->
            query.isBlank() || track.title.contains(query, true) || track.artist.contains(query, true) || track.albumName.orEmpty().contains(query, true)
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(visibleFolders, key = { "folder:${it.kind}:${it.id}:${it.title}" }) { folder ->
                Row(Modifier.fillMaxWidth().clickable { open(folder) }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(folder.title, modifier = Modifier.weight(1f))
                    Text("›")
                }
            }
            itemsIndexed(visibleTracks, key = { _, entry -> "${entry.second.id}:${entry.first}" }) { rowIndex, entry ->
                val queueIndex = entry.first
                val track = entry.second
                val playRows = visibleTracks.map { it.second }
                val isYouTubeTrack = track.uri.startsWith("youtube:")
                val isFavorite = favorites.any { it.id == track.id } || track.starred == true ||
                    (isYouTubeTrack && selectedYoutubeAccount != null && track.id in remoteLikedIds)
                Surface(shape = RoundedCornerShape(10.dp), tonalElevation = 1.dp) {
                    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable { playTrack(playRows, rowIndex) }.padding(vertical = 10.dp)) {
                            Text(track.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(listOf(track.artist, track.albumName).filterNotNull().filter(String::isNotBlank).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        TextButton(onClick = { playTrack(playRows, rowIndex) }) { Text("Play") }
                        TextButton(onClick = { runPlaybackAction { IosMusicPlayback.enqueue(profile, track, sources) } }) { Text("Queue") }
                        TextButton(onClick = {
                            val requestRevision = accountRevision
                            scope.launch {
                                try {
                                    if (isYouTubeTrack && selectedYoutubeAccount != null) {
                                        if (requestRevision != accountRevision) return@launch
                                        val wasRemoteLiked = track.starred == true || track.id in remoteLikedIds
                                        val wasLocalFavorite = favorites.any { it.id == track.id }
                                        if (wasRemoteLiked) youtubeMusic.setLiked(track.uri, false)
                                        else if (!wasLocalFavorite) youtubeMusic.setLiked(track.uri, true)
                                        if (requestRevision != accountRevision) return@launch
                                        if (wasLocalFavorite) {
                                            IosMediaStorage.toggleMusicFavorite(profile, track)
                                            favorites = IosMediaStorage.readMusicShelf(profile, "favorites")
                                        }
                                        val remoteLikedNow = !wasRemoteLiked && !wasLocalFavorite
                                        remoteLikedIds = if (remoteLikedNow) remoteLikedIds + track.id else remoteLikedIds - track.id
                                        listing = listing.copy(tracks = listing.tracks.map {
                                            if (it.id == track.id) it.copy(starred = remoteLikedNow) else it
                                        })
                                        revision++
                                    } else if (track.uri.startsWith("navidrome:")) {
                                        sources.setStarred(track, track.starred != true)
                                        listing = listing.copy(tracks = listing.tracks.map {
                                            if (it.id == track.id) it.copy(starred = track.starred != true) else it
                                        })
                                    } else {
                                        IosMediaStorage.toggleMusicFavorite(profile, track)
                                        favorites = IosMediaStorage.readMusicShelf(profile, "favorites")
                                    }
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    if (!isYouTubeTrack || requestRevision == accountRevision) {
                                        error = failure.message ?: "Could not update this favorite."
                                    }
                                }
                            }
                        }) { Text(if (isFavorite) "★" else "☆") }
                        TextButton(onClick = {
                            playlistTrack = track
                            playlistName = ""
                            youtubePlaylists = emptyList()
                            if (track.uri.startsWith("navidrome:") && sources.hasNavidrome) {
                                scope.launch { navidromePlaylists = runCatching { sources.playlists() }.getOrDefault(emptyList()) }
                            } else {
                                navidromePlaylists = emptyList()
                                if (track.uri.startsWith("youtube:") && accountStore.selected() != null) {
                                    val requestRevision = accountRevision
                                    scope.launch {
                                        try {
                                            val result = youtubeMusic.playlists()
                                            if (requestRevision == accountRevision) youtubePlaylists = result
                                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                            throw cancelled
                                        } catch (failure: Exception) {
                                            if (requestRevision == accountRevision) {
                                                error = failure.message ?: "Could not load YouTube Music playlists."
                                            }
                                        }
                                    }
                                }
                            }
                        }) { Text("Playlist") }
                        if (page?.kind == "queue" && queueIndex > IosMusicPlayback.index) {
                            TextButton(onClick = { IosMusicPlayback.removeQueued(queueIndex); revision++ }) { Text("Remove") }
                            if (queueIndex > IosMusicPlayback.index + 1) {
                                TextButton(onClick = { IosMusicPlayback.moveQueued(queueIndex, queueIndex - 1); revision++ }) { Text("↑") }
                            }
                            if (queueIndex < listing.tracks.lastIndex) {
                                TextButton(onClick = { IosMusicPlayback.moveQueued(queueIndex, queueIndex + 1); revision++ }) { Text("↓") }
                            }
                        }
                        if (page?.kind == "collection") TextButton(onClick = {
                            val updated = collections[page.id].orEmpty().filterNot { it.id == track.id }
                            collections = if (updated.isEmpty()) collections - page.id else collections + (page.id to updated)
                            IosMediaStorage.writeCollections(profile, collections)
                            revision++
                        }) { Text("Remove") }
                        if (page?.kind == "device" && track.uri.startsWith("file:")) TextButton(onClick = {
                            tracks = tracks.filterNot { it.id == track.id }
                            IosMediaStorage.writeMusic(profile, tracks)
                            val filePath = NSURL(string = track.uri)?.path
                            if (filePath != null) NSFileManager.defaultManager.removeItemAtPath(filePath, null)
                            revision++
                        }) { Text("Remove") }
                        if (page?.kind == "playlist" && track.uri.startsWith("navidrome:")) TextButton(onClick = {
                            scope.launch {
                                try {
                                    sources.removeFromPlaylist(page.id, queueIndex)
                                    listing = listing.copy(tracks = sources.playlistTracks(page.id))
                                } catch (failure: Exception) {
                                    error = failure.message ?: "Could not remove this track from the playlist."
                                }
                            }
                        }) { Text("Remove") }
                        if (page?.kind == "youtube-playlist" && track.uri.startsWith("youtube:") && track.playlistEntryId != null) TextButton(onClick = {
                            val entryId = track.playlistEntryId ?: return@TextButton
                            val requestRevision = accountRevision
                            scope.launch {
                                try {
                                    youtubeMusic.removeFromPlaylist(page.id, entryId, track.uri)
                                    if (requestRevision != accountRevision) return@launch
                                    listing = listing.copy(tracks = listing.tracks.filterNot { it.playlistEntryId == entryId })
                                    revision++
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    if (requestRevision == accountRevision) {
                                        error = failure.message ?: "Could not remove this track from the YouTube Music playlist."
                                    }
                                }
                            }
                        }) { Text("Remove") }
                    }
                }
            }
        }
    }

    if (saving) AlertDialog(
        onDismissRequest = { saving = false },
        title = { Text("Save queue") },
        text = { OutlinedTextField(saveName, { saveName = it }, singleLine = true, label = { Text("Playlist name") }) },
        confirmButton = { Button(enabled = saveName.isNotBlank(), onClick = {
            val name = saveName.trim()
            collections = collections + (name to IosMusicPlayback.queue)
            IosMediaStorage.writeCollections(profile, collections)
            saving = false
            revision++
        }) { Text(if (saveName.trim() in collections) "Replace" else "Save") } },
        dismissButton = { TextButton(onClick = { saving = false }) { Text("Cancel") } },
    )

    playlistTrack?.let { selectedTrack ->
        AlertDialog(
            onDismissRequest = { playlistTrack = null },
            title = { Text("Add to playlist") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    collections.keys.sorted().forEach { name ->
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                val updated = (collections[name].orEmpty() + selectedTrack).distinctBy { it.id }
                                collections = collections + (name to updated)
                                IosMediaStorage.writeCollections(profile, collections)
                                playlistTrack = null
                                revision++
                            },
                        ) { Text(name) }
                    }
                    if (selectedTrack.uri.startsWith("navidrome:") && sources.hasNavidrome) {
                        Text("Navidrome playlists", style = MaterialTheme.typography.titleSmall)
                        navidromePlaylists.forEach { playlist ->
                            TextButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    scope.launch {
                                        try {
                                            sources.addToPlaylist(playlist.id, selectedTrack)
                                            playlistTrack = null
                                            revision++
                                        } catch (failure: Exception) {
                                            error = failure.message ?: "Could not add this track to the playlist."
                                        }
                                    }
                                },
                            ) { Text("Add to ${playlist.title}") }
                        }
                    }
                    if (selectedTrack.uri.startsWith("youtube:") && accountStore.selected() != null) {
                        Text("YouTube Music playlists", style = MaterialTheme.typography.titleSmall)
                        youtubePlaylists.forEach { playlist ->
                            TextButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    val requestRevision = accountRevision
                                    scope.launch {
                                        try {
                                            youtubeMusic.addToPlaylist(playlist.id, selectedTrack.uri)
                                            if (requestRevision != accountRevision) return@launch
                                            playlistTrack = null
                                            revision++
                                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                            throw cancelled
                                        } catch (failure: Exception) {
                                            if (requestRevision == accountRevision) {
                                                error = failure.message ?: "Could not add this track to the YouTube Music playlist."
                                            }
                                        }
                                    }
                                },
                            ) { Text("Add to ${playlist.title}") }
                        }
                    }
                    OutlinedTextField(
                        playlistName,
                        { playlistName = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("New playlist name") },
                    )
                }
            },
            confirmButton = {
                Row {
                    TextButton(enabled = playlistName.isNotBlank(), onClick = {
                        val name = playlistName.trim()
                        val updated = (collections[name].orEmpty() + selectedTrack).distinctBy { it.id }
                        collections = collections + (name to updated)
                        IosMediaStorage.writeCollections(profile, collections)
                        playlistTrack = null
                        revision++
                    }) { Text(if (playlistName.trim() in collections) "Local" else "Create local") }
                    if (selectedTrack.uri.startsWith("navidrome:") && sources.hasNavidrome) {
                        TextButton(enabled = playlistName.isNotBlank(), onClick = {
                            val name = playlistName.trim()
                            scope.launch {
                                try {
                                    val playlist = sources.createPlaylist(name)
                                    sources.addToPlaylist(playlist.id, selectedTrack)
                                    navidromePlaylists = navidromePlaylists + playlist
                                    playlistTrack = null
                                    revision++
                                } catch (failure: Exception) {
                                    error = failure.message ?: "Could not create the Navidrome playlist."
                                }
                            }
                        }) { Text("Create on server") }
                    }
                    if (selectedTrack.uri.startsWith("youtube:") && accountStore.selected() != null) {
                        TextButton(enabled = playlistName.isNotBlank(), onClick = {
                            val requestRevision = accountRevision
                            val name = playlistName.trim()
                            scope.launch {
                                try {
                                    val playlist = youtubeMusic.createPlaylist(name, selectedTrack.uri)
                                    if (requestRevision != accountRevision) return@launch
                                    youtubePlaylists = youtubePlaylists + playlist
                                    playlistTrack = null
                                    revision++
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    if (requestRevision == accountRevision) {
                                        error = failure.message ?: "Could not create the YouTube Music playlist."
                                    }
                                }
                            }
                        }) { Text("Create on YouTube") }
                    }
                }
            },
            dismissButton = { TextButton(onClick = { playlistTrack = null }) { Text("Cancel") } },
        )
    }

    if (showAccounts) IosYouTubeAccountsDialog(
        profile = profile,
        feature = "music",
        onDismiss = { showAccounts = false },
        onAccountChanged = {
            accountRevision++
            musicLoadGeneration++
            busy = false
            listing = IosMusicListing()
            remoteLikedIds = emptySet()
            youtubePlaylists = emptyList()
            youtubeResults = emptyList()
            if (route.lastOrNull()?.kind?.startsWith("youtube-") == true) {
                route = emptyList()
                listing = IosMusicListing()
            }
            error = null
        },
    )

    if (showMusicSettings) AlertDialog(
        onDismissRequest = { showMusicSettings = false },
        title = { Text("Music settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = {
                    LiveTvPreferences.updateSettings { it.copy(musicWhileBrowsing = !settings.musicWhileBrowsing) }
                }) { Text("Keep playing while browsing: " + if (settings.musicWhileBrowsing) "On" else "Off") }
                TextButton(onClick = {
                    LiveTvPreferences.updateSettings { it.copy(musicBackgroundPlay = !settings.musicBackgroundPlay) }
                }) { Text("Play in the background: " + if (settings.musicBackgroundPlay) "On" else "Off") }
                Text(
                    "Music uses the app-hosted player and the app's iOS audio background mode.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { showMusicSettings = false }) { Text("Done") } },
    )

    serverDialog?.let { selected ->
        var connecting by remember(selected) { mutableStateOf(false) }
        var dialogError by remember(selected) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { if (!connecting) serverDialog = null },
            title = { Text("$selected setup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(serverUrl, { serverUrl = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("HTTPS server URL") })
                    OutlinedTextField(serverUser, { serverUser = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Username") })
                    OutlinedTextField(serverPassword, { serverPassword = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation(), label = { Text("Password") })
                    if (selected == "Navidrome") Text("Navidrome uses the Subsonic API. Its derived access token is stored in the iOS Keychain.", style = MaterialTheme.typography.bodySmall)
                    else Text("WebDAV folders are read over HTTPS. The password is stored in the iOS Keychain.", style = MaterialTheme.typography.bodySmall)
                    dialogError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { Button(enabled = !connecting, onClick = {
                connecting = true
                dialogError = null
                scope.launch {
                    try {
                        if (selected == "Navidrome") sources.connectNavidrome(serverUrl, serverUser, serverPassword)
                        else sources.connectWebDav(serverUrl, serverUser, serverPassword)
                        revision++
                        serverDialog = null
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        dialogError = failure.message ?: "Could not connect to $selected."
                    } finally {
                        connecting = false
                    }
                }
            }) { Text(if (connecting) "Connecting…" else "Connect") } },
            dismissButton = { TextButton(enabled = !connecting, onClick = {
                if (selected == "Navidrome") sources.disconnectNavidrome() else sources.disconnectWebDav()
                revision++
                serverDialog = null
            }) { Text("Disconnect") } },
        )
    }
}

private fun musicClock(milliseconds: Long): String {
    val total = milliseconds.coerceAtLeast(0L) / 1_000L
    val hours = total / 3_600L
    val minutes = total / 60L % 60L
    val seconds = total % 60L
    return if (hours > 0L) "$hours:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    else "${total / 60L}:${seconds.toString().padStart(2, '0')}"
}

@Composable
private fun rememberIosMusicImporter(onResult: (Result<IosMusicTrack>) -> Unit): () -> Unit {
    val presenter = LocalUIViewController.current
    val scope = rememberCoroutineScope()
    val latest = androidx.compose.runtime.rememberUpdatedState(onResult)
    val delegate = remember {
        object : NSObject(), UIDocumentPickerDelegateProtocol {
            override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
                val url = didPickDocumentsAtURLs.firstOrNull() as? NSURL ?: return
                scope.launch {
                    val imported = withContext(Dispatchers.Default) { runCatching { copyImportedAudio(url) } }
                    latest.value(imported)
                }
            }
        }
    }
    return {
        val picker = UIDocumentPickerViewController(
            documentTypes = listOf("public.audio", "public.mp3", "public.mpeg-4-audio", "public.aac-audio"),
            inMode = UIDocumentPickerMode.UIDocumentPickerModeImport,
        )
        picker.delegate = delegate
        picker.allowsMultipleSelection = false
        presenter.presentViewController(picker, true, null)
    }
}

@OptIn(ExperimentalForeignApi::class)
private suspend fun copyImportedAudio(url: NSURL): IosMusicTrack {
    val accessed = url.startAccessingSecurityScopedResource()
    try {
        val source = requireNotNull(url.path) { "The selected audio file has no path." }
        val folder = "${NSHomeDirectory()}/Documents/NuvioMusic"
        check(NSFileManager.defaultManager.createDirectoryAtPath(folder, true, null, null)) { "Could not create the music library." }
        val rawName = url.lastPathComponent.orEmpty().ifBlank { "audio-${Random.nextLong()}.m4a" }
        val safeName = rawName.replace('/', '_').replace('\\', '_')
        val destination = "$folder/${Random.nextLong().toULong().toString(16)}-$safeName"
        check(NSFileManager.defaultManager.copyItemAtPath(source, destination, null)) { "Could not copy the audio file." }
        val localUrl = NSURL.fileURLWithPath(destination).absoluteString ?: "file://$destination"
        val metadata = loadImportedAudioMetadata(destination)
        return IosMusicTrack(
            id = destination.substringAfterLast('/'),
            title = metadata.title ?: rawName.substringBeforeLast('.', rawName),
            uri = localUrl,
            artist = metadata.artist ?: "Unknown Artist",
            albumName = metadata.album,
        )
    } finally {
        if (accessed) url.stopAccessingSecurityScopedResource()
    }
}

private data class IosImportedAudioMetadata(
    val title: String?,
    val artist: String?,
    val album: String?,
)

@OptIn(ExperimentalForeignApi::class)
private suspend fun loadImportedAudioMetadata(path: String): IosImportedAudioMetadata =
    suspendCancellableCoroutine { continuation ->
        val asset = AVURLAsset(uRL = NSURL.fileURLWithPath(path), options = null)
        asset.loadMetadataForFormat(AVMetadataFormatID3Metadata) { id3Items, _ ->
            asset.loadMetadataForFormat(AVMetadataFormatiTunesMetadata) { iTunesItems, _ ->
                if (continuation.isActive) {
                    val metadataItems = id3Items.orEmpty() + iTunesItems.orEmpty()
                    fun valueFor(commonKey: String): String? = metadataItems.firstNotNullOfOrNull { item ->
                        item.stringValue?.trim()?.takeIf { item.commonKey == commonKey && it.isNotEmpty() }
                    }
                    continuation.resume(
                        IosImportedAudioMetadata(
                            title = valueFor("title"),
                            artist = valueFor("artist"),
                            album = valueFor("albumName"),
                        ),
                    )
                }
            }
        }
    }
