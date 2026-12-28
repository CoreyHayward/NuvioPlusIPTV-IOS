/*
 * Copyright (C) 2026 homelessbrian
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.mobilemedia.music

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.music.bitchord.data.model.Song
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.nuvio.mobilemedia.SharedDownloadRules
import org.json.JSONArray
import org.json.JSONObject

/** The one sound file to save for a song (see [MusicStreamResolverStore.downloadSource]). */
internal data class SongFileSource(
    val url: String, val bytes: Long, val extension: String, val userAgent: String,
    /** The YouTube client the link came from (empty for add-on files). */
    val client: String = "",
)

/** Where downloaded songs are saved ("Save songs to"). */
sealed interface SongFolder {
    /** The phone's Music folder › Nuvio + IPTV, where other music apps see the songs too (the default). */
    data object PhoneMusic : SongFolder
    /** The folder the app's films and shows download to. */
    data object OtherDownloads : SongFolder
    /** A folder picked on this phone or an SD card. */
    data class Picked(val treeUri: String, val label: String) : SongFolder
}

/** One song saved as a file. [uri] is the file (its unfinished part while it downloads). */
internal data class SongFile(
    val song: Song,
    val status: MusicDownloadStatus,
    val bytes: Long = 0L,
    val total: Long = 0L,
    val extension: String = "m4a",
    val uri: String? = null,
    val name: String? = null,
    val error: String? = null,
) {
    val videoId: String get() = song.videoId
}

/**
 * Songs downloaded as real files (Artist - Album - Title), one at a time, in pieces so a stopped
 * download carries on where it was. Files go to the phone's Music folder, the app's download folder
 * or a picked folder; every profile sees the same list of them.
 */
internal class SongFileStore(private val library: MusicRuntime, private val scope: CoroutineScope) {
    private val _files = MutableStateFlow<List<SongFile>>(emptyList())
    val files: StateFlow<List<SongFile>> = _files.asStateFlow()
    private val _collections = MutableStateFlow<List<MusicFolder>>(emptyList())
    val collections = _collections.asStateFlow()
    private val _folder = MutableStateFlow<SongFolder>(SongFolder.PhoneMusic)
    val folder: StateFlow<SongFolder> = _folder.asStateFlow()
    private val _paused = MutableStateFlow(false)
    val paused: StateFlow<Boolean> = _paused.asStateFlow()
    private val _moving = MutableStateFlow(false)
    val moving: StateFlow<Boolean> = _moving.asStateFlow()
    /** "Only on Wi-Fi" is on and the phone is on mobile data: the download waits for Wi-Fi. */
    private val _waitingForWifi = MutableStateFlow(false)
    val waitingForWifi: StateFlow<Boolean> = _waitingForWifi.asStateFlow()
    /** The app is in the background with "Keep going with the app closed" off. */
    @Volatile private var held = false
    val holding: Boolean get() = held

    private var app: Context? = null
    private val lock = Mutex()
    private var worker: Job? = null
    @Volatile private var runningId: String? = null
    private var runningJob: Job? = null
    private val client by lazy {
        okhttp3.OkHttpClient.Builder().dns(com.nuvio.mobilemedia.core.network.IPv4FirstDns())
            .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS).build()
    }

    private fun listFile(context: Context) = songListFile(context.filesDir)
    private fun prefs(context: Context) =
        context.getSharedPreferences(library.name("nuvio_music_settings"), Context.MODE_PRIVATE)

    fun init(context: Context) {
        if (app != null) return
        val c = context.applicationContext
        app = c
        val p = prefs(c)
        _folder.value = when (val kind = p.getString("song_folder", null)) {
            null, "music" -> SongFolder.PhoneMusic
            "downloads" -> SongFolder.OtherDownloads
            else -> SongFolder.Picked(kind, p.getString("song_folder_label", null).orEmpty())
        }
        val loaded = runCatching {
            val text = listFile(c).takeIf { it.isFile }?.readText() ?: return@runCatching emptyList()
            val array = JSONArray(text)
            // Older lists contain only song records. A final non-song record
            // keeps membership and queue changes in the same atomic save.
            _collections.value = decodeFolders(array.optJSONObject(array.length() - 1)?.optString("folders").orEmpty())
            (0 until array.length()).mapNotNull { fromJson(array.getJSONObject(it)) }
        }.getOrDefault(emptyList())
        // A download stopped by the app closing carries on.
        _files.value = loaded.map { if (it.status == MusicDownloadStatus.DOWNLOADING) it.copy(status = MusicDownloadStatus.QUEUED) else it }
        pump()
    }

    fun setFolder(folder: SongFolder) {
        val c = app ?: return
        _folder.value = folder
        prefs(c).edit().apply {
            when (folder) {
                SongFolder.PhoneMusic -> putString("song_folder", "music").remove("song_folder_label")
                SongFolder.OtherDownloads -> putString("song_folder", "downloads").remove("song_folder_label")
                is SongFolder.Picked -> putString("song_folder", folder.treeUri).putString("song_folder_label", folder.label)
            }
        }.apply()
    }

    fun has(videoId: String) = _files.value.any { it.videoId == videoId }

    fun add(song: Song) {
        if (has(song.videoId)) return
        change { it + SongFile(song, MusicDownloadStatus.QUEUED) }
        pump()
    }

    // One queue update and one disk write, even for a long playlist.
    fun addAll(songs: List<Song>, collection: MusicFolder?, ids: List<String>) {
        if (collection != null) _collections.update { it.saveFolder(collection, ids) }
        if (songs.isEmpty()) {
            save()
            return
        }
        change { queuedCollection(it, songs) }
        pump()
    }

    /** Stops one download where it is; [resume] carries on. */
    fun pause(videoId: String) {
        if (runningId == videoId) runningJob?.cancel()
        change { list -> list.map { if (it.videoId == videoId && it.status != MusicDownloadStatus.COMPLETE) it.copy(status = MusicDownloadStatus.PAUSED) else it } }
    }

    fun resume(videoId: String) {
        change { list -> list.map { if (it.videoId == videoId && it.status != MusicDownloadStatus.COMPLETE) it.copy(status = MusicDownloadStatus.QUEUED, error = null) else it } }
        pump()
    }

    fun pauseAll() {
        _paused.value = true
        runningJob?.cancel()
    }

    fun resumeAll() {
        _paused.value = false
        pump()
    }

    /** Stops downloading while the app is away ("keep going" off); false carries on. Separate from [pauseAll]. */
    fun hold(on: Boolean) {
        if (held == on) return
        held = on
        if (on) runningJob?.cancel() else pump()
    }

    fun forget(ids: Set<String>) {
        if (_collections.value.isEmpty()) return
        _collections.update { it.withoutTracks(ids) }
        save()
    }

    fun forgetFolder(id: String) {
        _collections.update { list -> list.filterNot { it.id == id } }
        save()
    }

    /** Takes the song out and deletes its file (finished or not). */
    fun remove(videoId: String) {
        if (runningId == videoId) runningJob?.cancel()
        forget(setOf(videoId))
        val gone = _files.value.filter { it.videoId == videoId }
        change { list -> list.filterNot { it.videoId == videoId } }
        val c = app ?: return
        scope.launch(Dispatchers.IO) { gone.forEach { f -> f.uri?.let { deleteFile(c, Uri.parse(it)) } } }
    }

    fun removeAll() {
        _collections.value = emptyList()
        _files.value.map { it.videoId }.forEach(::remove)
        save()
    }

    /** The finished file of a song, for the player or sharing; null while it isn't one. */
    fun finished(videoId: String): SongFile? =
        _files.value.firstOrNull { it.videoId == videoId && it.status == MusicDownloadStatus.COMPLETE && it.uri != null }

    /** Moves finished songs' files into [to]; the folder for new downloads doesn't change. */
    fun move(videoIds: Collection<String>, to: SongFolder) {
        val c = app ?: return
        scope.launch(Dispatchers.IO) {
            _moving.value = true
            try {
                for (id in videoIds) {
                    val f = finished(id) ?: continue
                    val from = Uri.parse(f.uri ?: continue)
                    val name = f.name ?: fileName(f.song, f.extension)
                    val moved = runCatching {
                        val target = create(c, to, name, mimeOf(f.extension), part = false, id = id)
                        c.contentResolver.openInputStream(from).use { input ->
                            c.contentResolver.openOutputStream(target, "w").use { output ->
                                checkNotNull(input).copyTo(checkNotNull(output))
                            }
                        }
                        publish(c, target, name, part = false)
                    }.getOrNull() ?: continue
                    change { list -> list.map { if (it.videoId == id) it.copy(uri = moved.toString(), name = name) else it } }
                    deleteFile(c, from)
                }
            } finally {
                _moving.value = false
            }
        }
    }

    private fun change(edit: (List<SongFile>) -> List<SongFile>) {
        _files.update(edit)
        save()
    }

    private fun save() {
        val c = app ?: return
        scope.launch(Dispatchers.IO) {
            lock.withLock {
                // An older save can acquire the lock after a newer enqueue.
                val snapshot = _files.value
                runCatching {
                    val array = JSONArray()
                    snapshot.forEach { array.put(toJson(it)) }
                    val folders = _collections.value
                    if (folders.isNotEmpty()) array.put(JSONObject().put("folders", encodeFolders(folders)))
                    val file = listFile(c)
                    val temp = File(file.parentFile, file.name + ".tmp")
                    temp.writeText(array.toString())
                    if (!temp.renameTo(file)) { file.delete(); temp.renameTo(file) }
                }
            }
        }
    }

    /** One worker takes queued songs in order while downloads aren't paused. */
    private fun pump() {
        val c = app ?: return
        if (worker?.isActive == true) return
        // "Keep going with the app closed": a notification keeps the downloads going while the app is away.
        if (!held && !_paused.value && _files.value.any { it.status == MusicDownloadStatus.QUEUED } && SharedDownloadRules.keepGoing(c)) {
            runCatching { MusicDownloadService.start(c) }
        }
        worker = scope.launch(Dispatchers.IO) {
            while (isActive && !_paused.value && !held) {
                val next = _files.value.firstOrNull { it.status == MusicDownloadStatus.QUEUED } ?: break
                runningId = next.videoId
                val job = launch { transfer(next.videoId) }
                runningJob = job
                job.join()
                runningId = null
                runningJob = null
                // A pause (one or all) leaves the song as it is; anything else that stopped it is a failure.
                val left = _files.value.firstOrNull { it.videoId == next.videoId }
                if (left?.status == MusicDownloadStatus.DOWNLOADING) {
                    val status = if (_paused.value || held) MusicDownloadStatus.QUEUED else MusicDownloadStatus.FAILED
                    change { list -> list.map { if (it.videoId == next.videoId) it.copy(status = status) else it } }
                }
            }
        }
    }

    private suspend fun transfer(videoId: String) {
        val c = app ?: return
        fun current() = _files.value.firstOrNull { it.videoId == videoId }
        fun patch(edit: (SongFile) -> SongFile) = change { list -> list.map { if (it.videoId == videoId) edit(it) else it } }
        patch { it.copy(status = MusicDownloadStatus.DOWNLOADING, error = null) }
        try {
            // Settings › Downloads › Only on Wi-Fi: wait for Wi-Fi, then carry on.
            if (!SharedDownloadRules.networkAllowed(c)) {
                _waitingForWifi.value = true
                try {
                    while (!SharedDownloadRules.networkAllowed(c)) kotlinx.coroutines.delay(5_000)
                } finally { _waitingForWifi.value = false }
            }
            var source = withContext(Dispatchers.IO) {
                MusicStreamResolver.downloadSource(videoId, MusicSettings.downloadQuality.value.maxKbps)
            }
            var entry = current() ?: return
            val name = entry.name?.takeIf { entry.extension == source.extension } ?: fileName(entry.song, source.extension)
            // A part from before stays only if it's the same file (same kind and size); otherwise start over.
            val fresh = entry.uri == null || entry.bytes <= 0L || entry.extension != source.extension ||
                (source.bytes > 0L && entry.total > 0L && entry.total != source.bytes) || !exists(c, Uri.parse(entry.uri))
            if (fresh) {
                entry.uri?.let { deleteFile(c, Uri.parse(it)) }
                val part = create(c, _folder.value, name, mimeOf(source.extension), part = true, id = videoId)
                patch { it.copy(uri = part.toString(), name = name, bytes = 0L, total = source.bytes, extension = source.extension) }
                entry = current() ?: return
            }
            val target = Uri.parse(entry.uri)
            var bytes = entry.bytes
            var total = source.bytes
            // YouTube clients whose link was refused; each refusal tries the next client, up to MAX_REFUSED.
            val refused = mutableSetOf<String>()
            var lastSave = 0L
            while (total <= 0L || bytes < total) {
                val end = if (total > 0L) minOf(bytes + CHUNK, total) - 1 else bytes + CHUNK - 1
                val request = okhttp3.Request.Builder().url(source.url)
                    .header("Range", "bytes=$bytes-$end")
                    .apply { if (source.userAgent.isNotBlank()) header("User-Agent", source.userAgent) }
                    .build()
                val response = client.newCall(request).execute()
                if (response.code == 403 || response.code == 410) {
                    response.close()
                    // YouTube refused this client's link (or it expired): look the song up through the next client.
                    report(entry.song, "YouTube answered ${response.code} at ${bytes / 1024} KB (client ${source.client.ifBlank { "add-on" }})")
                    if (source.client.isBlank() || refused.size + 1 >= MAX_REFUSED) {
                        throw IOException("The link stopped working. Try the download again.")
                    }
                    refused += source.client
                    source = MusicStreamResolver.downloadSource(videoId, MusicSettings.downloadQuality.value.maxKbps, refused)
                    // A different file kind or size can't carry on from the part already saved.
                    if (bytes > 0L && (source.extension != entry.extension || (source.bytes > 0L && total > 0L && source.bytes != total))) {
                        throw IOException("The link stopped working. Try the download again.")
                    }
                    continue
                }
                if (response.code == 416 && total <= 0L && bytes > 0L) { response.close(); break }
                if (!response.isSuccessful) { response.close(); throw IOException("Download failed (${response.code}).") }
                if (total <= 0L) {
                    total = response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: 0L
                    if (total > 0L) patch { it.copy(total = total) }
                }
                val full = response.code == 200
                response.use { r ->
                    val body = r.body ?: throw IOException("Download failed.")
                    // A server that ignored the range sends the whole file: write it from the start.
                    val mode = if (full) "wt" else "wa"
                    if (full) bytes = 0L
                    c.contentResolver.openOutputStream(target, mode).use { out ->
                        checkNotNull(out) { "The download folder can't be written to." }
                        val buffer = ByteArray(64 * 1024)
                        body.byteStream().use { input ->
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                out.write(buffer, 0, n)
                                bytes += n
                                val now = System.currentTimeMillis()
                                if (now - lastSave > 400) {
                                    lastSave = now
                                    val b = bytes
                                    _files.update { list -> list.map { if (it.videoId == videoId) it.copy(bytes = b) else it } }
                                }
                            }
                        }
                    }
                    if (full) { total = bytes }
                }
                patch { it.copy(bytes = bytes, total = total) }
                if (full) break
                if (total <= 0L && bytes < end + 1) break
            }
            if (bytes <= 0L) throw IOException("Nothing was downloaded.")
            val finished = publish(c, target, name, part = true)
            patch { it.copy(status = MusicDownloadStatus.COMPLETE, uri = finished.toString(), bytes = bytes, total = bytes) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            current()?.let { report(it.song, "failed: ${error.message ?: error.javaClass.simpleName}") }
            patch { it.copy(status = MusicDownloadStatus.FAILED, error = error.message ?: "Couldn't download this song.") }
        }
    }

    /** One line in the debug report about a song download. */
    private fun report(song: Song, what: String) {
        runCatching { com.nuvio.mobilemedia.MobileMedia.report("Music download \"${song.title}\": $what") }
    }

    // ---- Where the files go ----

    private fun mimeOf(ext: String) = when (ext) {
        "m4a" -> "audio/mp4"
        "webm" -> "audio/webm"
        "mp3" -> "audio/mpeg"
        "flac" -> "audio/flac"
        "ogg" -> "audio/ogg"
        "wav" -> "audio/wav"
        else -> "application/octet-stream"
    }

    /** "Artist - Album - Title.ext", without characters folders refuse. */
    private fun fileName(song: Song, ext: String): String {
        val parts = listOf(song.artist, song.albumName.orEmpty(), song.title).map { it.trim() }.filter { it.isNotEmpty() }
        val base = parts.joinToString(" - ").ifBlank { song.videoId }
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trimEnd('.').take(150)
        return "$base.$ext"
    }

    private fun treeOf(folder: SongFolder): Uri? = when (folder) {
        is SongFolder.Picked -> Uri.parse(folder.treeUri)
        SongFolder.OtherDownloads -> com.nuvio.mobilemedia.MobileMedia.downloadsFolder()?.let(Uri::parse)
        SongFolder.PhoneMusic -> null
    }

    private fun childFolder(c: Context, tree: Uri, parent: Uri, name: String): Uri {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(parent))
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE)
        val directory = DocumentsContract.Document.MIME_TYPE_DIR
        c.contentResolver.query(children, columns, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                if (cursor.getString(1) == name && cursor.getString(2) == directory) {
                    return DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0))
                }
            }
        } ?: throw IOException("Cannot read the download folder.")
        return DocumentsContract.createDocument(c.contentResolver, parent, directory, name)
            ?: throw IOException("Cannot create the music subfolder.")
    }

    /** A new, empty file; [part] marks it unfinished (hidden from other apps, or named .part). */
    private fun create(c: Context, folder: SongFolder, name: String, mime: String, part: Boolean, id: String): Uri {
        val child = _collections.value.firstOrNull { id in it.ids }?.directory
        val tree = treeOf(folder)
        if (tree != null) {
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            return DocumentsContract.createDocument(
                c.contentResolver, if (child == null) parent else childFolder(c, tree, parent, child),
                if (part) "application/octet-stream" else mime,
                if (part) "$name.part" else name,
            ) ?: throw IOException("The download folder can't be written to.")
        }
        if (folder == SongFolder.OtherDownloads) throw IOException("Choose a download folder first.")
        val relative = if (child == null) FOLDER_NAME else "$FOLDER_NAME/$child"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/" + relative)
                if (part) put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            return c.contentResolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                ?: throw IOException("The Music folder can't be written to.")
        }
        // Before Android 10 the shared Music folder needs a storage permission; the app's own Music folder doesn't.
        val dir = File(c.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: File(c.filesDir, "Music"), relative).apply { mkdirs() }
        var file = File(dir, if (part) "$name.part" else name)
        var n = 2
        while (file.exists() || (part && File(dir, file.name.removeSuffix(".part")).exists())) file = File(dir, (if (part) "${name.substringBeforeLast('.')} ($n).${name.substringAfterLast('.')}.part" else "${name.substringBeforeLast('.')} ($n).${name.substringAfterLast('.')}")).also { n++ }
        file.createNewFile()
        return Uri.fromFile(file)
    }

    /** Turns a finished part into the song's file and returns where it is now. */
    private fun publish(c: Context, uri: Uri, name: String, part: Boolean): Uri {
        if (!part) {
            if (uri.authority == MediaStore.AUTHORITY && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                c.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            }
            return uri
        }
        return when {
            uri.scheme == "file" -> {
                val file = File(checkNotNull(uri.path))
                val final = File(file.parentFile, file.name.removeSuffix(".part"))
                if (file.renameTo(final)) Uri.fromFile(final) else uri
            }
            uri.authority == MediaStore.AUTHORITY && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                c.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                uri
            }
            else -> runCatching { DocumentsContract.renameDocument(c.contentResolver, uri, name) }.getOrNull() ?: uri
        }
    }

    private fun exists(c: Context, uri: Uri): Boolean = runCatching {
        if (uri.scheme == "file") File(checkNotNull(uri.path)).isFile
        else c.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
    }.getOrDefault(false)

    private fun deleteFile(c: Context, uri: Uri) {
        runCatching {
            when {
                uri.scheme == "file" -> File(checkNotNull(uri.path)).delete()
                DocumentsContract.isDocumentUri(c, uri) -> DocumentsContract.deleteDocument(c.contentResolver, uri)
                else -> c.contentResolver.delete(uri, null, null)
            }
        }
    }

    // ---- Saved list ----

    private fun toJson(f: SongFile) = JSONObject().apply {
        put("song", JSONObject(String(songToData(f.song), Charsets.UTF_8)))
        put("status", f.status.name)
        put("bytes", f.bytes)
        put("total", f.total)
        put("ext", f.extension)
        put("uri", f.uri ?: JSONObject.NULL)
        put("name", f.name ?: JSONObject.NULL)
        put("error", f.error ?: JSONObject.NULL)
    }

    private fun fromJson(o: JSONObject): SongFile? {
        val song = songFromData(o.optJSONObject("song")?.toString()?.toByteArray(Charsets.UTF_8)) ?: return null
        fun str(k: String) = if (o.isNull(k)) null else o.optString(k).takeIf { it.isNotBlank() }
        return SongFile(
            song = song,
            status = runCatching { MusicDownloadStatus.valueOf(o.optString("status")) }.getOrDefault(MusicDownloadStatus.FAILED),
            bytes = o.optLong("bytes"),
            total = o.optLong("total"),
            extension = o.optString("ext", "m4a"),
            uri = str("uri"),
            name = str("name"),
            error = str("error"),
        )
    }

    private companion object {
        const val CHUNK = 8L * 1024 * 1024
        /** How many YouTube clients a download tries before giving up. */
        const val MAX_REFUSED = 4
        const val FOLDER_NAME = "Nuvio + IPTV"
    }
}

internal fun songToData(song: Song): ByteArray = JSONObject().apply {
    put("videoId", song.videoId)
    put("title", song.title)
    put("artist", song.artist)
    put("thumbnailUrl", song.thumbnailUrl ?: JSONObject.NULL)
    put("durationText", song.durationText ?: JSONObject.NULL)
    put("artistId", song.artistId ?: JSONObject.NULL)
    put("albumId", song.albumId ?: JSONObject.NULL)
    put("albumName", song.albumName ?: JSONObject.NULL)
    put("isVideo", song.isVideo)
    put("isPodcast", song.isPodcast)
}.toString().toByteArray(Charsets.UTF_8)

internal fun songFromData(data: ByteArray?): Song? = runCatching {
    val json = JSONObject(String(data ?: return null, Charsets.UTF_8))
    val videoId = json.optString("videoId").takeIf { it.isNotBlank() } ?: return null
    fun str(name: String) = if (json.isNull(name)) null else json.optString(name).takeIf { it.isNotBlank() }
    Song(
        videoId = videoId,
        title = json.optString("title", videoId),
        artist = json.optString("artist"),
        thumbnailUrl = str("thumbnailUrl"),
        durationText = str("durationText"),
        artistId = str("artistId"),
        albumId = str("albumId"),
        albumName = str("albumName"),
        isVideo = json.optBoolean("isVideo", false),
        isPodcast = json.optBoolean("isPodcast", false)
    )
}.getOrNull()
