package com.nuvio.app.features.livetv.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.features.downloads.DownloadEnqueueResult
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.DownloadsRepository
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

private data class IosMusicTrack(
    val id: String,
    val title: String,
    val uri: String,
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
            IosMusicTrack(id, title, uri)
        }.distinctBy { it.id }
    }

    fun writeMusic(profile: Int, tracks: List<IosMusicTrack>) {
        val encoded = buildJsonArray {
            tracks.distinctBy { it.id }.forEach { track ->
                add(JsonArray(listOf(JsonPrimitive(track.id), JsonPrimitive(track.title), JsonPrimitive(track.uri))))
            }
        }
        defaults.setObject(encoded.toString(), forKey = musicKey(profile))
    }

    fun forgetProfile(profile: Int) {
        listOf("saved", "later", "history").forEach { defaults.removeObjectForKey(videoKey(profile, it)) }
        defaults.removeObjectForKey(musicKey(profile))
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
    val tabs = listOf("Search", "Saved", "Watch later", "History")
    val rows = when (tab) { 1 -> saved; 2 -> later; 3 -> history; else -> searchResults }

    fun changeList(key: String, old: List<IosVideoClip>, clip: IosVideoClip): List<IosVideoClip> {
        val next = if (old.any { it.id == clip.id }) old.filterNot { it.id == clip.id } else listOf(clip) + old
        IosMediaStorage.writeVideos(profile, key, next)
        return next
    }

    fun play(clip: IosVideoClip) {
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

    val downloadState by DownloadsRepository.uiState.collectAsStateWithLifecycle()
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
            if (playableDownload == null && source?.videoUrl?.substringBefore('?')?.endsWith(".mp4", ignoreCase = true) == true) {
                IconButton(onClick = {
                    val url = source?.videoUrl ?: return@IconButton
                    val result = DownloadsRepository.enqueueFromStream(
                        contentType = "movie",
                        videoId = current.id,
                        parentMetaId = "youtube:${current.id}",
                        parentMetaType = "movie",
                        title = current.title,
                        logo = null,
                        poster = null,
                        background = null,
                        seasonNumber = null,
                        episodeNumber = null,
                        episodeTitle = null,
                        episodeThumbnail = null,
                        stream = StreamItem(
                            name = current.title,
                            title = current.title,
                            url = url,
                            addonName = "NuTube",
                            addonId = "nuvio.nutube",
                        ),
                    )
                    status = if (result == DownloadEnqueueResult.Started || result == DownloadEnqueueResult.Replaced) {
                        "Download started in Downloads."
                    } else "This video could not be downloaded on iOS."
                }) { Icon(Icons.Rounded.Download, contentDescription = "Download") }
            }
            TextButton(onClick = { active = null; source = null }) { Text("Back") }
        }
      } else {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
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
                }
            }
        }
      }
    }
}

@Composable
private fun IosMusicPage(profile: Int) {
    var tracks by remember(profile) { mutableStateOf(IosMediaStorage.readMusic(profile)) }
    var url by remember(profile) { mutableStateOf("") }
    var title by remember(profile) { mutableStateOf("") }
    var active by remember(profile) { mutableStateOf<IosMusicTrack?>(null) }
    var error by remember(profile) { mutableStateOf<String?>(null) }
    val importAudio = rememberIosMusicImporter { result ->
        result.fold(
            onSuccess = { track ->
                tracks = (listOf(track) + tracks.filterNot { it.id == track.id }).take(500)
                IosMediaStorage.writeMusic(profile, tracks)
                error = null
            },
            onFailure = { error = it.message ?: "Could not import the audio file." },
        )
    }

    Column(Modifier.fillMaxSize()) {
        Text("Choose music from Files or add a direct audio URL. Your library stays on this device.", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = importAudio) { Text("Add audio file") }
            if (active != null) TextButton(onClick = { active = null }) { Text("Stop") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(url, { url = it }, modifier = Modifier.weight(1f), singleLine = true, label = { Text("HTTPS audio URL") })
            OutlinedTextField(title, { title = it }, modifier = Modifier.weight(1f), singleLine = true, label = { Text("Title") })
            Button(enabled = url.startsWith("https://", true) && title.isNotBlank(), onClick = {
                val track = IosMusicTrack("url:${Random.nextLong()}", title.trim(), url.trim())
                tracks = listOf(track) + tracks
                IosMediaStorage.writeMusic(profile, tracks)
                url = ""
                title = ""
            }) { Text("Add") }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 6.dp)) }
        val current = active
        if (current != null) {
            TrailerPlayer(
                source = TrailerPlaybackSource(videoUrl = current.uri),
                state = remember(current.id) { TrailerPlaybackState() },
                isLoading = false,
                errorMessage = null,
                onRetry = null,
                modifier = Modifier.fillMaxWidth().height(180.dp),
                title = current.title,
            )
        }
        if (tracks.isEmpty()) Text("Your music library is empty.", modifier = Modifier.padding(16.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(tracks, key = { it.id }) { track ->
                Surface(shape = RoundedCornerShape(10.dp), tonalElevation = 1.dp) {
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(track.title, modifier = Modifier.weight(1f).clickable { active = track }.padding(vertical = 13.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { active = track }) { Text("Play") }
                        TextButton(onClick = {
                            if (active?.id == track.id) active = null
                            tracks = tracks.filterNot { it.id == track.id }
                            IosMediaStorage.writeMusic(profile, tracks)
                        }) { Text("Remove") }
                    }
                }
            }
        }
    }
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
