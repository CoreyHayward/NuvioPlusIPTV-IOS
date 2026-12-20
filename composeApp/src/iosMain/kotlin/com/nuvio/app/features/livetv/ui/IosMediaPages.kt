package com.nuvio.app.features.livetv.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.features.downloads.DownloadEnqueueResult
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.trailer.TrailerPlaybackResolver
import com.nuvio.app.features.trailer.TrailerPlaybackSource
import com.nuvio.app.features.trailer.TrailerPlaybackState
import com.nuvio.app.features.trailer.TrailerPlayer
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
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import platform.Foundation.NSFileManager
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSURL
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerMode
import platform.UIKit.UIDocumentPickerViewController
import platform.darwin.NSObject
import kotlin.random.Random

private data class IosVideoClip(
    val id: String,
    val title: String,
    val channel: String = "",
    val duration: String = "",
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
)

private object IosMediaStorage {
    private val defaults get() = NSUserDefaults.standardUserDefaults

    fun readVideos(profile: Int, key: String): List<IosVideoClip> = decodeVideos(defaults.stringForKey(videoKey(profile, key)))

    fun writeVideos(profile: Int, key: String, clips: List<IosVideoClip>) {
        defaults.setObject(encodeVideos(clips), forKey = videoKey(profile, key))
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
        val encoded = buildJsonArray {
            tracks.distinctBy { it.id }.forEach { track ->
                add(JsonArray(listOf(
                    JsonPrimitive(track.id), JsonPrimitive(track.title), JsonPrimitive(track.uri),
                    JsonPrimitive(track.artist), JsonPrimitive(track.albumName.orEmpty()), JsonPrimitive(track.duration),
                )))
            }
        }
        defaults.setObject(encoded.toString(), forKey = musicKey(profile))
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
        listOf("saved", "later", "history").forEach { defaults.removeObjectForKey(videoKey(profile, it)) }
        val importedFolder = "${NSHomeDirectory()}/Documents/NuvioMusic/"
        readMusic(profile).filter { it.uri.startsWith("file:") }.forEach { track ->
            val path = NSURL(string = track.uri)?.path
            if (path?.startsWith(importedFolder) == true) NSFileManager.defaultManager.removeItemAtPath(path, null)
        }
        defaults.removeObjectForKey(musicKey(profile))
        defaults.removeObjectForKey(collectionsKey(profile))
        IosMusicSources(profile).clear()
    }

    private fun encodeVideos(clips: List<IosVideoClip>): String = buildJsonArray {
        clips.distinctBy { it.id }.forEach { clip ->
            add(JsonArray(listOf(JsonPrimitive(clip.id), JsonPrimitive(clip.title), JsonPrimitive(clip.channel), JsonPrimitive(clip.duration))))
        }
    }.toString()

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
            )
        }.distinctBy { it.id }
    }

    private fun JsonElement?.stringOrNull(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun videoKey(profile: Int, key: String) = "ios_media_nutube_p${profile}_$key"
    private fun musicKey(profile: Int) = "ios_media_music_p$profile"
    private fun collectionsKey(profile: Int) = "ios_media_music_collections_p$profile"
}

private object IosVideoLibrary {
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
    MediaPages.forget = { profile -> IosMediaStorage.forgetProfile(profile) }
    MediaPages.backgroundContent = { IosMusicPlaybackHost() }
    MediaPages.onClose = {
        if (!LiveTvPreferences.currentSettings().musicWhileBrowsing) {
            IosMusicPlayback.pause()
        }
    }
    MediaPages.content = { videos, profile, close, inline ->
        if (inline != null) {
            IosMediaPage(videos, profile, close, inline)
        } else {
            Dialog(onDismissRequest = close) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    IosMediaPage(videos, profile, close, Modifier.fillMaxSize())
                }
            }
        }
    }
}

@Composable
private fun IosMediaPage(videos: Boolean, profile: Int, onClose: () -> Unit, modifier: Modifier) {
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
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = "Close") }
        }
        Spacer(Modifier.height(10.dp))
        if (videos) IosNuTubePage(profile) else IosMusicPage(profile)
    }
}

@Composable
private fun IosNuTubePage(profile: Int) {
    val scope = rememberCoroutineScope()
    var query by remember(profile) { mutableStateOf("") }
    var searchResults by remember(profile) { mutableStateOf(emptyList<IosVideoClip>()) }
    var saved by remember(profile) { mutableStateOf(IosMediaStorage.readVideos(profile, "saved")) }
    var later by remember(profile) { mutableStateOf(IosMediaStorage.readVideos(profile, "later")) }
    var history by remember(profile) { mutableStateOf(IosMediaStorage.readVideos(profile, "history")) }
    var tab by remember(profile) { mutableIntStateOf(0) }
    var active by remember(profile) { mutableStateOf<IosVideoClip?>(null) }
    var source by remember(profile) { mutableStateOf<TrailerPlaybackSource?>(null) }
    var resolving by remember(profile) { mutableStateOf(false) }
    var error by remember(profile) { mutableStateOf<String?>(null) }
    var status by remember(profile) { mutableStateOf<String?>(null) }
    var searchGeneration by remember(profile) { mutableIntStateOf(0) }
    val tabs = listOf("Search", "Saved", "Watch later", "History", "Downloads")
    val downloadState by DownloadsRepository.uiState.collectAsStateWithLifecycle()
    val downloaded = downloadState.items.filter { it.parentMetaId.startsWith("youtube:") }.map { item ->
        IosVideoClip(item.videoId.ifBlank { item.parentMetaId.removePrefix("youtube:") }, item.title)
    }.filter { IosVideoLibrary.isVideoId(it.id) }.distinctBy { it.id }
    val rows = when (tab) { 1 -> saved; 2 -> later; 3 -> history; 4 -> downloaded; else -> searchResults }

    fun changeList(key: String, old: List<IosVideoClip>, clip: IosVideoClip): List<IosVideoClip> {
        val next = if (old.any { it.id == clip.id }) old.filterNot { it.id == clip.id } else listOf(clip) + old
        IosMediaStorage.writeVideos(profile, key, next)
        return next
    }

    fun play(clip: IosVideoClip) {
        IosMusicPlayback.pause()
        active = clip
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
            runCatching { TrailerPlaybackResolver.resolveFromYouTubeUrl(clip.watchUrl) }
                .onSuccess { resolved ->
                    source = resolved
                    if (resolved == null) error = "This video could not be played on this build."
                }
                .onFailure { error = it.message ?: "This video could not be played." }
            resolving = false
        }
    }

    fun download(clip: IosVideoClip) {
        if (resolving) return
        resolving = true
        status = null
        error = null
        scope.launch {
            try {
                val resolvedUrl = requireNotNull(TrailerPlaybackResolver.resolveProgressiveMp4FromYouTubeUrl(clip.watchUrl)) {
                    "No direct MP4 was available for this video. HLS download conversion is not available on iOS yet."
                }
                val result = DownloadsRepository.enqueueFromStream(
                    contentType = "movie", videoId = clip.id, parentMetaId = "youtube:${clip.id}",
                    parentMetaType = "movie", title = clip.title, logo = null, poster = null, background = null,
                    seasonNumber = null, episodeNumber = null, episodeTitle = null, episodeThumbnail = null,
                    stream = StreamItem(name = clip.title, title = clip.title, url = resolvedUrl, addonName = "NuTube", addonId = "nuvio.nutube"),
                )
                status = if (result == DownloadEnqueueResult.Started || result == DownloadEnqueueResult.Replaced) {
                    "Download started. Follow its progress in Downloads."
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

    LaunchedEffect(profile) { DownloadsRepository.ensureLoaded() }
    Column(Modifier.fillMaxSize()) {
      val current = active
      if (current != null) {
        val playerState = remember(current.id) { TrailerPlaybackState() }
        TrailerPlayer(
            source = source,
            state = playerState,
            isLoading = resolving,
            errorMessage = error,
            onRetry = { play(current) },
            modifier = Modifier.fillMaxWidth().weight(0.6f),
            title = current.title,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { saved = changeList("saved", saved, current) }) {
                Text(if (saved.any { it.id == current.id }) "Remove saved" else "Save")
            }
            TextButton(onClick = { later = changeList("later", later, current) }) {
                Text(if (later.any { it.id == current.id }) "Remove from later" else "Watch later")
            }
            val playableDownload = downloadState.items.firstOrNull { it.videoId == current.id && it.status == DownloadStatus.Completed }
            if (playableDownload == null) {
                IconButton(onClick = {
                    download(current)
                }) { Icon(Icons.Rounded.Download, contentDescription = "Download") }
            }
            TextButton(onClick = { active = null; source = null }) { Text("Back") }
        }
      } else {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            tabs.forEachIndexed { index, label ->
                TextButton(onClick = { tab = index; status = null }) {
                    Text(label, color = if (tab == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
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
                    scope.launch {
                        runCatching { IosVideoLibrary.search(query) }
                            .onSuccess { if (generation == searchGeneration) searchResults = it }
                            .onFailure { if (generation == searchGeneration) error = it.message ?: "Search failed." }
                        if (generation == searchGeneration) resolving = false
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
        }
      }
    }
}

@OptIn(ExperimentalForeignApi::class)
@Composable
private fun IosMusicPage(profile: Int) {
    val scope = rememberCoroutineScope()
    val sources = remember(profile) { IosMusicSources(profile) }
    var tracks by remember(profile) { mutableStateOf(IosMediaStorage.readMusic(profile)) }
    var collections by remember(profile) { mutableStateOf(IosMediaStorage.readCollections(profile)) }
    var route by remember(profile) { mutableStateOf(emptyList<IosMusicFolder>()) }
    var listing by remember(profile) { mutableStateOf(IosMusicListing()) }
    var query by remember(profile) { mutableStateOf("") }
    var busy by remember(profile) { mutableStateOf(false) }
    var revision by remember(profile) { mutableIntStateOf(0) }
    var saving by remember(profile) { mutableStateOf(false) }
    var saveName by remember(profile) { mutableStateOf("") }
    var serverDialog by remember(profile) { mutableStateOf<String?>(null) }
    var serverUrl by remember(profile) { mutableStateOf("") }
    var serverUser by remember(profile) { mutableStateOf("") }
    var serverPassword by remember(profile) { mutableStateOf("") }
    var url by remember(profile) { mutableStateOf("") }
    var title by remember(profile) { mutableStateOf("") }
    var error by remember(profile) { mutableStateOf<String?>(null) }
    var scrub by remember(profile) { mutableStateOf<Float?>(null) }
    val page = route.lastOrNull()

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

    LaunchedEffect(profile, page, revision, collections, IosMusicPlayback.queue, IosMusicPlayback.index) {
        busy = true
        error = null
        try {
            listing = when (page?.kind) {
                null -> IosMusicListing(folders = buildList {
                    add(IosMusicFolder("On this device", "device"))
                    collections.keys.sorted().forEach { add(IosMusicFolder(it, "collection", it)) }
                    if (IosMusicPlayback.queue.isNotEmpty()) add(IosMusicFolder("Queue · ${IosMusicPlayback.queue.size}", "queue"))
                    if (sources.hasNavidrome) add(IosMusicFolder("Navidrome", "server", "0"))
                    if (sources.hasWebDav) add(IosMusicFolder("WebDAV", "dav"))
                })
                "device" -> IosMusicListing(tracks = tracks)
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
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: "Could not load this music source."
            listing = IosMusicListing()
        } finally {
            busy = false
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
    fun playTrack(rows: List<IosMusicTrack>, index: Int) {
        runCatching { IosMusicPlayback.play(profile, rows, index, sources) }
            .onFailure { error = it.message ?: "Could not play this track." }
    }

    Column(Modifier.fillMaxSize()) {
        if (page != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { route = route.dropLast(1); query = ""; error = null }) { Text("‹ Back") }
                Text(page.title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (page.kind == "queue" && IosMusicPlayback.queue.isNotEmpty()) {
                    TextButton(onClick = { saving = true; saveName = "" }) { Text("Save queue") }
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = importAudio) { Text("Add from Files") }
                TextButton(onClick = { openServer("Navidrome") }) { Text("Navidrome") }
                TextButton(onClick = { openServer("WebDAV") }) { Text("WebDAV") }
                TextButton(onClick = { revision++ }) { Text("Refresh") }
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
                        TextButton(onClick = { IosMusicPlayback.previous(sources) }) { Text("Previous") }
                        TextButton(onClick = { IosMusicPlayback.toggle() }) { Text(if (playback.snapshot.isPlaying) "Pause" else "Play") }
                        TextButton(onClick = { IosMusicPlayback.next(sources) }) { Text("Next") }
                        TextButton(onClick = { IosMusicPlayback.shuffle = !IosMusicPlayback.shuffle }) { Text(if (IosMusicPlayback.shuffle) "Shuffle on" else "Shuffle") }
                        TextButton(onClick = { IosMusicPlayback.repeatMode = (IosMusicPlayback.repeatMode + 1) % 3 }) {
                            Text(listOf("Repeat off", "Repeat all", "Repeat one")[IosMusicPlayback.repeatMode])
                        }
                        TextButton(onClick = { IosMusicPlayback.stop() }) { Text("Stop") }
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
        val visibleTracks = listing.tracks.filter {
            query.isBlank() || it.title.contains(query, true) || it.artist.contains(query, true) || it.albumName.orEmpty().contains(query, true)
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(visibleFolders, key = { "folder:${it.kind}:${it.id}:${it.title}" }) { folder ->
                Row(Modifier.fillMaxWidth().clickable { open(folder) }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(folder.title, modifier = Modifier.weight(1f))
                    Text("›")
                }
            }
            items(visibleTracks, key = { it.id }) { track ->
                val rowIndex = visibleTracks.indexOf(track)
                Surface(shape = RoundedCornerShape(10.dp), tonalElevation = 1.dp) {
                    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable { playTrack(visibleTracks, rowIndex) }.padding(vertical = 10.dp)) {
                            Text(track.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(listOf(track.artist, track.albumName).filterNotNull().filter(String::isNotBlank).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        TextButton(onClick = { playTrack(visibleTracks, rowIndex) }) { Text("Play") }
                        TextButton(onClick = { IosMusicPlayback.enqueue(profile, track, sources) }) { Text("Queue") }
                        if (track.starred != null) {
                            TextButton(onClick = {
                                scope.launch {
                                    runCatching { sources.setStarred(track, track.starred != true) }
                                        .onSuccess { listing = listing.copy(tracks = listing.tracks.map { if (it.id == track.id) it.copy(starred = track.starred != true) else it }) }
                                        .onFailure { error = it.message ?: "Could not update this track." }
                                }
                            }) { Text(if (track.starred == true) "★" else "☆") }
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
private fun copyImportedAudio(url: NSURL): IosMusicTrack {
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
        return IosMusicTrack(destination.substringAfterLast('/'), rawName, localUrl)
    } finally {
        if (accessed) url.stopAccessingSecurityScopedResource()
    }
}
