/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.livetv.media

import com.nuvio.mobilemedia.inAppLanguage
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.InAppMp4Muxer
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.nuvio.app.R
import com.nuvio.app.features.downloads.DownloadRules
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.trailer.TrailerPlaybackResolver
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * One NuTube video waiting, downloading, paused or failed. [height] is the picked quality (null = original);
 * [quality] is the looked-up link for it, used only by the first try (links expire, so a retry looks again).
 */
internal data class Transfer(
    val profile: Int,
    val clip: Clip,
    val height: Int? = null,
    val quality: VideoDownloadQuality? = null,
    val percent: Int = -1,
    val failed: Boolean = false,
    val paused: Boolean = false,
    val waitingForWifi: Boolean = false,
    /** Why it failed, in words to show (null: no particular reason known). */
    val problem: String? = null,
    val requestId: String = UUID.randomUUID().toString(),
) {
    val waiting get() = !failed && !paused
}

/** A finished NuTube download: [uri] is its file (in the app, or in the download folder). */
internal data class SavedVideo(
    val clip: Clip,
    val uri: Uri,
    val bytes: Long,
    val height: Int?,
    val savedAt: Long,
    /** True while the file lives inside the app (not in a picked folder). */
    val private: Boolean,
)

/** Where NuTube videos are saved and the quality they download in; kept per phone. */
internal object NuTubeDownloadSettings {
    private fun prefs(context: Context) = context.getSharedPreferences("nutube_downloads", Context.MODE_PRIVATE)

    /** Saved instead of a folder: videos stay inside the app, whatever folder Movies & TV has. */
    const val INSIDE_APP = ""

    /**
     * A folder of their own for videos ([INSIDE_APP] = kept inside the app), or null to save them with the
     * other downloads (Movies & TV).
     */
    fun folder(context: Context): Pair<String, String>? {
        val p = prefs(context)
        val uri = p.getString("folder_uri", null) ?: return null
        return uri to p.getString("folder_label", null).orEmpty()
    }

    fun setFolder(context: Context, uri: String?, label: String?) {
        prefs(context).edit().apply {
            if (uri == null) remove("folder_uri").remove("folder_label")
            else putString("folder_uri", uri).putString("folder_label", label.orEmpty())
        }.apply()
        revision.update { it + 1 }
    }

    /** Download quality: tallest picture up to this height, or 0 to ask each time. */
    fun height(context: Context): Int = prefs(context).getInt("height", 0)

    fun setHeight(context: Context, height: Int) {
        prefs(context).edit().putInt("height", height).apply()
        revision.update { it + 1 }
    }

    val revision = MutableStateFlow(0)

    /** The heights offered for "NuTube video quality" (0 = ask each time). */
    val heights = listOf(0, 2160, 1440, 1080, 720, 480, 360)
}

object NuTubeDownloads {
    private val _queue = MutableStateFlow<List<Transfer>>(emptyList())
    /** Every video waiting, downloading, paused or failed, oldest first. */
    internal val queue: StateFlow<List<Transfer>> = _queue.asStateFlow()
    /** The video downloading now (or the next to go). */
    internal val status = MutableStateFlow<Transfer?>(null)
    internal val revision = MutableStateFlow(0L)

    /**
     * Where finished videos are kept: one place for every profile, like films and shows. Earlier
     * versions kept a folder per profile; those are moved in the first time they're seen.
     */
    internal fun directory(context: Context, @Suppress("UNUSED_PARAMETER") profile: Int): File = synchronized(folders) {
        val root = File(context.noBackupFilesDir, "nutube")
        File(root, "shared").also { merge(root, it) }
    }

    private val folders = Any()

    private fun merge(root: File, shared: File) {
        val old = root.listFiles().orEmpty().filter { it.isDirectory && it.name.toIntOrNull() != null }
            .sortedBy { it.name.toInt() }
        if (old.isEmpty() || !(shared.isDirectory || shared.mkdirs())) return
        for (dir in old) {
            val ids = dir.listFiles().orEmpty().filter { it.extension == "mp4" || it.extension == "info" }
                .map { it.nameWithoutExtension }.distinct()
            for (id in ids) {
                val mine = listOf("$id.mp4", "$id.json", "$id.info").map { File(dir, it) }.filter { it.exists() }
                // The same video saved twice is kept once; a copy inside the app beats a bare record of one.
                val keep = File(shared, "$id.mp4").exists() ||
                    (File(shared, "$id.info").exists() && mine.none { it.extension == "mp4" })
                if (keep) mine.forEach { it.delete() }
                else {
                    File(shared, "$id.info").delete()
                    mine.forEach { it.renameTo(File(shared, it.name)) }
                }
            }
            // Where each profile got to stays that profile's, like films and shows.
            dir.listFiles().orEmpty().filter { it.extension == "position" }
                .forEach { it.renameTo(positionFile(shared, dir.name.toInt(), it.nameWithoutExtension)) }
            dir.listFiles().orEmpty().filter { it.extension != "mp4" && it.extension != "info" && it.extension != "json" }
                .forEach { it.delete() }
            dir.delete()
        }
    }
    internal fun file(dir: File, clip: Clip): File {
        require(VideoLibrary.id(clip.id) == clip.id)
        return File(dir, clip.id + ".mp4")
    }
    private fun info(dir: File, id: String) = File(dir, "$id.info")

    /** Finished videos, newest first: files in the app, then files saved to a folder. */
    internal fun saved(context: Context, profile: Int): List<SavedVideo> {
        val dir = directory(context, profile)
        val ids = dir.listFiles().orEmpty().mapNotNull { f ->
            when (f.extension) {
                "mp4" -> f.nameWithoutExtension.takeIf { f.length() > 0 }
                "info" -> f.nameWithoutExtension
                else -> null
            }?.takeIf { VideoLibrary.id(it) == it }
        }.distinct()
        return ids.mapNotNull { id ->
            val clip = runCatching { VideoLibrary.decode(File(dir, "$id.json").readText()).firstOrNull { it.id == id } }
                .getOrNull() ?: Clip(id, id)
            val meta = runCatching { JSONObject(info(dir, id).readText()) }.getOrNull()
            val height = meta?.optInt("height", 0)?.takeIf { it > 0 }
            val local = File(dir, "$id.mp4")
            if (local.isFile && local.length() > 0) {
                return@mapNotNull SavedVideo(clip, Uri.fromFile(local), local.length(), height, local.lastModified(), private = true)
            }
            val uri = meta?.optString("uri")?.takeIf { it.isNotBlank() }?.let(Uri::parse) ?: return@mapNotNull null
            val bytes = sizeOf(context, uri) ?: return@mapNotNull null
            SavedVideo(clip, uri, bytes, height, meta.optLong("saved", 0L), private = false)
        }.sortedByDescending { it.savedAt }
    }

    internal fun list(dir: File): List<Clip> = dir.listFiles().orEmpty()
        .filter { (it.extension == "mp4" && it.length() > 0) || it.extension == "info" }
        .sortedByDescending { it.lastModified() }
        .mapNotNull { video ->
            val id = video.nameWithoutExtension.takeIf { VideoLibrary.id(it) == it } ?: return@mapNotNull null
            runCatching { VideoLibrary.decode(File(dir, "$id.json").readText()).firstOrNull { it.id == id } }
                .getOrNull() ?: Clip(id, id)
        }.distinctBy { it.id }

    /** The finished file of [clip], or null. */
    internal fun localUri(context: Context, profile: Int, clip: Clip): Uri? =
        saved(context, profile).firstOrNull { it.clip.id == clip.id }?.uri

    /** Deletes a finished video (its file, wherever it was saved). */
    internal fun remove(context: Context, profile: Int, id: String): Boolean {
        val dir = directory(context, profile)
        val meta = runCatching { JSONObject(info(dir, id).readText()) }.getOrNull()
        var gone = true
        File(dir, "$id.mp4").takeIf { it.exists() }?.let { gone = it.delete() }
        meta?.optString("uri")?.takeIf { it.isNotBlank() }?.let { uri ->
            gone = runCatching { DocumentsContract.deleteDocument(context.contentResolver, Uri.parse(uri)) }.getOrDefault(false) ||
                sizeOf(context, Uri.parse(uri)) == null
        }
        if (gone) {
            info(dir, id).delete()
            File(dir, "$id.json").delete()
            positions(dir).filter { it.name.startsWith("$id.") }.forEach { it.delete() }
            revision.update { it + 1 }
        }
        return gone
    }

    private fun positionFile(dir: File, profile: Int, id: String) = File(dir, "$id.$profile.position")

    private fun positions(dir: File) = dir.listFiles().orEmpty().filter { it.extension == "position" }

    /** Where this profile left a downloaded video, or 0 to start from the beginning. */
    internal fun position(context: Context, profile: Int, id: String): Long =
        runCatching { positionFile(directory(context, profile), profile, id).readText().trim().toLong() }.getOrDefault(0L)

    /** Keeps where a downloaded video was left; the start and the end both clear it. */
    internal fun notePosition(context: Context, profile: Int, id: String, positionMs: Long, durationMs: Long, ended: Boolean) {
        if (VideoLibrary.id(id) != id) return
        val done = ended || (durationMs > 0 && positionMs >= durationMs - minOf(15_000L, durationMs / 20))
        if (!done && positionMs < 1_000L) return
        val file = positionFile(directory(context, profile), profile, id)
        runCatching {
            if (done || positionMs < 5_000L) file.delete()
            else if (file.parentFile?.isDirectory == true) file.writeText(positionMs.toString())
        }
    }

    private fun sizeOf(context: Context, uri: Uri): Long? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) it.getLong(0).takeIf { size -> size > 0 } else null
        }
    }.getOrNull()

    /**
     * Adds [clip] to the download queue in [quality]'s height (null: the quality setting, else original).
     * False when it's already saved or waiting.
     */
    internal fun start(context: Context, profile: Int, clip: Clip, quality: VideoDownloadQuality? = null,
                       height: Int? = quality?.height): Boolean {
        if (VideoLibrary.id(clip.id) != clip.id) return false
        if (_queue.value.any { it.profile == profile && it.clip.id == clip.id && !it.failed }) return false
        val request = Transfer(profile, clip, height, quality)
        _queue.update { list -> list.filterNot { it.profile == profile && it.clip.id == clip.id } + request }
        return kick(context)
    }

    /** True while [clip] is waiting or downloading in this profile. */
    internal fun queued(profile: Int, id: String) = _queue.value.any { it.profile == profile && it.clip.id == id && !it.failed }

    internal fun pause(context: Context, requestId: String) {
        _queue.update { list -> list.map { if (it.requestId == requestId) it.copy(paused = true, percent = -1) else it } }
        if (status.value?.requestId == requestId) stopCurrent(context)
    }

    internal fun resume(context: Context, requestId: String) {
        _queue.update { list -> list.map { if (it.requestId == requestId) it.copy(paused = false, failed = false, problem = null, quality = null) else it } }
        kick(context)
    }

    internal fun pauseAll(context: Context) {
        _queue.update { list -> list.map { if (it.failed) it else it.copy(paused = true, percent = -1) } }
        stopCurrent(context)
    }

    internal fun resumeAll(context: Context) {
        _queue.update { list -> list.map { if (it.paused) it.copy(paused = false, quality = null) else it } }
        kick(context)
    }

    /** Takes a waiting, paused or failed video out of the queue (stopping it if it's downloading). */
    internal fun drop(context: Context, requestId: String) {
        val running = status.value?.requestId == requestId
        _queue.update { list -> list.filterNot { it.requestId == requestId } }
        if (running) stopCurrent(context)
    }

    /** Stops the current download and empties the queue. */
    internal fun cancel(context: Context) {
        _queue.value = emptyList()
        stopCurrent(context)
    }

    /**
     * The profile was removed: its waiting videos and its place in saved ones go. Its downloads stay,
     * moved in from an older per-profile folder if need be.
     */
    internal fun forget(context: Context, profile: Int) {
        val running = status.value?.profile == profile
        _queue.update { list -> list.filterNot { it.profile == profile } }
        positions(directory(context, profile)).filter { it.name.endsWith(".$profile.position") }.forEach { it.delete() }
        if (running) stopCurrent(context)
    }

    private fun stopCurrent(context: Context) {
        status.value = null
        context.stopService(Intent(context, VideoDownloadService::class.java))
        kick(context)
    }

    internal fun patch(requestId: String, edit: (Transfer) -> Transfer) {
        _queue.update { list -> list.map { if (it.requestId == requestId) edit(it) else it } }
        status.update { if (it?.requestId == requestId) edit(it) else it }
    }

    internal fun finished(requestId: String) {
        _queue.update { list -> list.filterNot { it.requestId == requestId } }
        status.update { if (it?.requestId == requestId) null else it }
    }

    internal fun failed(requestId: String, problem: String? = null) {
        _queue.update { list -> list.map { if (it.requestId == requestId) it.copy(failed = true, problem = problem, percent = -1, waitingForWifi = false) else it } }
        status.update { if (it?.requestId == requestId) null else it }
    }

    /** True while the app is in the background with "Keep going with the app closed" off. */
    @Volatile private var held = false

    /** Stops the download for now (the app was left with "keep going" off); [release] carries on. */
    internal fun hold(context: Context) {
        held = true
        if (status.value != null) {
            status.value = null
            context.stopService(Intent(context, VideoDownloadService::class.java))
        }
    }

    internal fun release(context: Context) {
        held = false
        kick(context)
    }

    /** Starts the next waiting video when nothing is downloading. */
    internal fun kick(context: Context): Boolean {
        if (held || status.value != null) return true
        val next = _queue.value.firstOrNull { it.waiting } ?: return true
        status.value = next
        return try {
            ContextCompat.startForegroundService(context, Intent(context, VideoDownloadService::class.java)
                .putExtra("request", next.requestId))
            true
        } catch (_: RuntimeException) {
            failed(next.requestId)
            false
        }
    }

    /** Publish only complete, playable files. Never present an HLS manifest as an MP4. */
    fun hasAudioAndVideo(file: File, expectedHeight: Int? = null): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.path)
            val types = (0 until extractor.trackCount).mapNotNull {
                val format = extractor.getTrackFormat(it)
                val type = format.getString(MediaFormat.KEY_MIME)?.substringBefore('/')
                if (format.containsKey(MediaFormat.KEY_DURATION) && format.getLong(MediaFormat.KEY_DURATION) <= 0) null
                else if (type == "video" && expectedHeight != null &&
                    (!format.containsKey(MediaFormat.KEY_HEIGHT) || format.getInteger(MediaFormat.KEY_HEIGHT) != expectedHeight)
                ) null
                else type
            }
            "video" in types && "audio" in types
        } finally {
            extractor.release()
        }
    }

    /** Media3 reads the HLS master (including separate audio), or a single progressive stream. */
    suspend fun export(context: Context, quality: VideoDownloadQuality, part: File, progress: (Int) -> Unit) = coroutineScope {
        val exporter = Transformer.Builder(context).apply {
            // The framework MP4 writer can lose H.264 parameter sets from TS segments.
            // Keep the platform path for single files.
            if (quality.item.localConfiguration?.mimeType == MimeTypes.APPLICATION_M3U8) {
                setMuxerFactory(InAppMp4Muxer.Factory())
            }
        }.build()
        val monitor = launch {
            val holder = ProgressHolder()
            while (isActive) {
                delay(750)
                if (exporter.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress(holder.progress)
            }
        }
        try {
            suspendCancellableCoroutine<Unit> { continuation ->
                exporter.addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (continuation.isActive) continuation.resume(Unit)
                    }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        if (continuation.isActive) continuation.resumeWithException(exportException)
                    }
                })
                exporter.start(quality.item, part.path)
            }
        } finally {
            monitor.cancel()
            exporter.cancel()
        }
    }

    /** NuTube's own link lookup (context, profile, video, clients to skip); not there in builds without NuTube's player. */
    internal var links: (suspend (Context, Int, String, Set<String>) -> List<VideoDownloadQuality>)? = null

    /**
     * The qualities [clip] can be saved in, best first: the way NuTube's player finds its streams, else the way
     * trailers do. Throws [VideoDownloadProblem] with the reason when there are none.
     */
    internal suspend fun choices(
        context: Context, profile: Int, clip: Clip, refused: Set<String> = emptySet(),
        resolve: suspend (String) -> String? = TrailerPlaybackResolver::resolveSingleUrlFromYouTubeUrl,
    ): List<VideoDownloadQuality> {
        var problem: VideoDownloadProblem? = null
        val find = links
        if (find != null) {
            try {
                return find(context, profile, clip.id, refused)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (known: VideoDownloadProblem) {
                if (known.final) throw known
                problem = known
            } catch (error: Exception) {
                report(clip, "link lookup failed: ${describe(error)}")
            }
        }
        val source = resolve(clip.watch)
            ?: throw (problem ?: VideoDownloadProblem(context.inAppLanguage().getString(R.string.nt_download_no_link)))
        return downloadQualities(context, source)
    }

    /** One line in the debug report about a video download. */
    internal fun report(clip: Clip, what: String) {
        com.nuvio.app.features.livetv.model.LiveTvLoadReport.add("NuTube download \"${clip.title}\": $what")
    }

    /** The error in a few words, never with a link in it. */
    internal fun describe(error: Throwable): String = error.message?.takeIf { "://" !in it } ?: error.javaClass.simpleName

    /** The picked quality, looked up fresh: the tallest picture up to [height] (null: the original). */
    internal suspend fun lookUp(
        context: Context, profile: Int, clip: Clip, height: Int?, refused: Set<String> = emptySet(),
    ): VideoDownloadQuality {
        val choices = choices(context, profile, clip, refused)
        if (height == null) return choices.first()
        return choices.filter { (it.height ?: 0) in 1..height }.maxByOrNull { it.height ?: 0 }
            ?: choices.filter { it.height != null }.minByOrNull { it.height ?: 0 }
            ?: choices.first()
    }

    /**
     * Where a finished video goes: its own picked folder or inside the app when that was chosen, else the
     * folder the profile's films and shows download to, else (no folder picked) inside the app. Null = inside.
     */
    internal fun destination(context: Context): String? =
        (NuTubeDownloadSettings.folder(context)?.first
            ?: context.getSharedPreferences("playlist_download_folders", Context.MODE_PRIVATE)
                .getString("uri_${com.nuvio.app.features.profiles.ProfileRepository.activeProfileId}", null))
            ?.takeIf { it != NuTubeDownloadSettings.INSIDE_APP }

    /** Copies [part] into the folder [tree] as "Title - id.mp4"; returns the new file. */
    internal fun copyOut(context: Context, tree: Uri, part: File, clip: Clip): Uri {
        val resolver = context.contentResolver
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val title = clip.title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().take(120)
        val name = (if (title.isBlank() || title == clip.id) clip.id else "$title - ${clip.id}") + ".mp4"
        val target = checkNotNull(DocumentsContract.createDocument(resolver, parent, "video/mp4", name)) {
            "The download folder can't be written to."
        }
        try {
            part.inputStream().use { input ->
                checkNotNull(resolver.openOutputStream(target, "w")).use { output -> input.copyTo(output, 256 * 1024) }
            }
        } catch (error: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, target) }
            throw error
        }
        return target
    }

    /** True when [video] is already in [tree] (null: inside the app). */
    private fun isIn(video: SavedVideo, tree: String?): Boolean =
        if (tree == null) video.private
        else !video.private && runCatching {
            val folder = Uri.parse(tree)
            video.uri.authority == folder.authority &&
                DocumentsContract.getTreeDocumentId(video.uri) == DocumentsContract.getTreeDocumentId(folder)
        }.getOrDefault(false)

    /** The finished videos that aren't in [tree] (null: inside the app). */
    internal fun elsewhere(context: Context, profile: Int, tree: String?): List<String> =
        saved(context, profile).filterNot { isIn(it, tree) }.map { it.clip.id }

    /** How far a move of finished videos has got: this video of so many. */
    internal data class Moving(val number: Int, val total: Int)

    private val _moving = MutableStateFlow<Moving?>(null)
    /** The move going on now, or null. */
    internal val moving: StateFlow<Moving?> = _moving.asStateFlow()
    private val oneMove = kotlinx.coroutines.sync.Mutex()

    /**
     * Moves finished videos into [tree] (a folder of their own or the downloads folder); null = inside the app.
     * One that can't be moved stays where it was. Returns how many couldn't.
     */
    internal suspend fun move(context: Context, profile: Int, ids: Collection<String>, tree: String?): Int = withContext(Dispatchers.IO) {
        oneMove.lock()
        try {
            val dir = directory(context, profile)
            // Left behind when the app was closed halfway through a move.
            dir.listFiles().orEmpty().filter { it.extension == "move" }.forEach { it.delete() }
            val videos = saved(context, profile).filter { it.clip.id in ids && !isIn(it, tree) }
            var failed = 0
            videos.forEachIndexed { index, video ->
                ensureActive()
                _moving.value = Moving(index + 1, videos.size)
                runCatching { moveOne(context, dir, video, tree) }.onFailure {
                    failed++
                    report(video.clip, "couldn't be moved: ${describe(it)}")
                }
                revision.update { it + 1 }
            }
            failed
        } finally {
            _moving.value = null
            oneMove.unlock()
        }
    }

    /** The new copy is finished and noted down before the old one is deleted. */
    private fun moveOne(context: Context, dir: File, video: SavedVideo, tree: String?) {
        val id = video.clip.id
        val own = File(dir, "$id.mp4")
        val temp = File(dir, "$id.move")
        try {
            if (!video.private) {
                check(dir.usableSpace > video.bytes + MOVE_ROOM) { "Not enough free space." }
                context.contentResolver.openInputStream(video.uri).use { input ->
                    temp.outputStream().use { checkNotNull(input).copyTo(it, 256 * 1024) }
                }
                check(temp.length() > 0) { "The video is empty." }
            }
            if (tree == null) {
                temp.setLastModified(video.savedAt)
                check(temp.renameTo(own))
                writeInfo(dir, id, null, video.height, video.savedAt)
            } else {
                val target = copyOut(context, Uri.parse(tree), if (video.private) own else temp, video.clip)
                writeInfo(dir, id, target.toString(), video.height, video.savedAt)
            }
            if (!video.private) runCatching { DocumentsContract.deleteDocument(context.contentResolver, video.uri) }
            else own.delete()
        } finally {
            temp.delete()
        }
    }

    /** Free space always left on the phone by a move. */
    private const val MOVE_ROOM = 32L * 1024 * 1024

    internal fun writeInfo(dir: File, id: String, uri: String?, height: Int?, saved: Long) {
        info(dir, id).writeText(JSONObject().apply {
            if (uri != null) put("uri", uri)
            if (height != null) put("height", height)
            put("saved", saved)
        }.toString())
    }
}

internal class VideoDownloadService : Service() {
    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(newBase.inAppLanguage())

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var running: Job? = null
    private var owner: String? = null
    private val manager get() = getSystemService(NotificationManager::class.java)
    private val notificationId = 48371

    private companion object {
        /** Free space always left on the phone. */
        const val MIN_FREE = 32L * 1024 * 1024
        /** How many refused links before giving up. */
        const val MAX_REFUSED = 4
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra("request")
        val request = NuTubeDownloads.status.value
        if (intent?.action == "cancel") {
            if (id != null) NuTubeDownloads.pause(applicationContext, id)
            if (id == owner || running?.isActive != true) stopSelf()
            return START_NOT_STICKY
        }
        // The service can receive an old intent after a cancellation and immediate retry.
        if (request == null || request.requestId != id) {
            if (running?.isActive != true) stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if (owner == id && running?.isActive == true) return START_NOT_STICKY
        owner = id
        running?.cancel()
        val profile = request.profile
        val clip = request.clip
        val channel = "nutube_downloads"
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(channel, "NuTube", NotificationManager.IMPORTANCE_LOW))
        }
        val cancel = PendingIntent.getService(this, id.hashCode(), Intent(this, VideoDownloadService::class.java)
            .setAction("cancel").putExtra("request", id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notice = NotificationCompat.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle(getString(R.string.nt_downloading))
            .setContentText(clip.title)
            .setOnlyAlertOnce(true).setOngoing(true)
            .addAction(0, getString(R.string.nt_pause), cancel)
        try {
            startForeground(notificationId, notice.setProgress(100, 0, true).build())
        } catch (_: RuntimeException) {
            NuTubeDownloads.failed(id)
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if (profile != LiveTvPreferences.activeProfile.value || !LiveTvPreferences.settings.value.videosEnabled) {
            // Another profile's video (or NuTube turned off): it waits for its profile to come back.
            NuTubeDownloads.patch(id) { it.copy(paused = true) }
            NuTubeDownloads.status.compareAndSet(NuTubeDownloads.status.value?.takeIf { it.requestId == id }, null)
            stopSelf()
            NuTubeDownloads.kick(applicationContext)
            return START_NOT_STICKY
        }
        val dir = NuTubeDownloads.directory(this, profile)
        val part = File(dir, "${clip.id}.$id.part")
        var done = false
        running = scope.launch {
            val profileWatch = launch {
                LiveTvPreferences.activeProfile.collect { if (it != profile) stopSelf() }
            }
            val featureWatch = launch {
                LiveTvPreferences.settings.collect { if (!it.videosEnabled) stopSelf() }
            }
            try {
                val existing = withContext(Dispatchers.IO) {
                    check(dir.isDirectory || dir.mkdirs())
                    // Discover can request an item that is already in Saved & downloads.
                    if (NuTubeDownloads.saved(this@VideoDownloadService, profile).any { it.clip.id == clip.id }) return@withContext true
                    dir.listFiles()?.filter { it.extension == "part" }?.forEach { it.delete() }
                    if (dir.usableSpace <= MIN_FREE) throw VideoDownloadProblem(getString(R.string.nt_download_no_space))
                    false
                }
                if (existing) {
                    done = true
                    NuTubeDownloads.revision.value++
                    return@launch
                }
                // "Only on Wi-Fi": wait for Wi-Fi here, then carry on.
                if (!DownloadRules.networkAllowed(this@VideoDownloadService)) {
                    NuTubeDownloads.patch(id) { it.copy(waitingForWifi = true) }
                    manager.notify(notificationId, notice.setContentTitle(getString(R.string.dl_waiting_wifi)).build())
                    DownloadRules.awaitNetwork(this@VideoDownloadService)
                    NuTubeDownloads.patch(id) { it.copy(waitingForWifi = false) }
                    manager.notify(notificationId, notice.setContentTitle(getString(R.string.nt_downloading)).build())
                }
                var source = request.quality ?: NuTubeDownloads.lookUp(this@VideoDownloadService, profile, clip, request.height)
                ensureActive()
                val show: (Int) -> Unit = { percent ->
                    val current = NuTubeDownloads.status.value
                    if (current != null && current.requestId == id && current.percent != percent) {
                        NuTubeDownloads.patch(id) { it.copy(percent = percent) }
                        manager.notify(notificationId, notice.setProgress(100, percent, false).build())
                    }
                }
                // A refused link is looked up again through YouTube's next client, a few times.
                val refused = mutableSetOf<String>()
                var refusals = 0
                while (true) {
                    val parts = source.parts
                    if (parts == null) {
                        NuTubeDownloads.export(this@VideoDownloadService, source, part, show)
                        break
                    }
                    // Both files and the joined one are on the phone for a moment.
                    val needed = (parts.videoBytes + parts.audioBytes) * 2 + MIN_FREE
                    if (withContext(Dispatchers.IO) { dir.usableSpace } < needed) {
                        throw VideoDownloadProblem(getString(R.string.nt_download_no_space))
                    }
                    try {
                        VideoPartsDownload.save(parts, part, show)
                        break
                    } catch (no: VideoLinkRefused) {
                        NuTubeDownloads.report(clip, "${no.message} (client ${parts.client})")
                        if (++refusals >= MAX_REFUSED) throw VideoDownloadProblem(getString(R.string.nt_download_no_link))
                        refused += parts.client
                        source = NuTubeDownloads.lookUp(this@VideoDownloadService, profile, clip, source.height, refused)
                        ensureActive()
                    }
                }
                val height = source.height
                withContext(Dispatchers.IO) {
                    check(NuTubeDownloads.hasAudioAndVideo(part, height.takeIf { source.parts == null }))
                    ensureActive()
                    check(profile == LiveTvPreferences.activeProfile.value && LiveTvPreferences.settings.value.videosEnabled)
                    check(NuTubeDownloads.status.value?.requestId == id)
                    File(dir, clip.id + ".json").writeText(VideoLibrary.encode(listOf(clip)))
                    val now = System.currentTimeMillis()
                    val tree = NuTubeDownloads.destination(this@VideoDownloadService)
                    val copied = tree?.let {
                        // A folder that can't be written to (removed card, lost permission) keeps the video in the app.
                        runCatching { NuTubeDownloads.copyOut(this@VideoDownloadService, Uri.parse(it), part, clip) }.getOrNull()
                    }
                    if (copied != null) {
                        part.delete()
                        NuTubeDownloads.writeInfo(dir, clip.id, copied.toString(), source.height, now)
                    } else {
                        val final = NuTubeDownloads.file(dir, clip)
                        check(!final.exists() || (final.isFile && final.length() == 0L && final.delete()))
                        check(part.renameTo(final))
                        NuTubeDownloads.writeInfo(dir, clip.id, null, source.height, now)
                    }
                }
                done = true
                NuTubeDownloads.revision.value++
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                NuTubeDownloads.report(clip, "failed: ${NuTubeDownloads.describe(error)}")
                NuTubeDownloads.failed(id, when {
                    error is VideoDownloadProblem -> error.message
                    withContext(Dispatchers.IO) { dir.usableSpace } < MIN_FREE -> getString(R.string.nt_download_no_space)
                    else -> null
                })
            } finally {
                profileWatch.cancel()
                featureWatch.cancel()
                part.delete()
                if (done) NuTubeDownloads.finished(id)
                if (owner == id) {
                    owner = null
                    stopSelf()
                }
                NuTubeDownloads.kick(applicationContext)
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }

    override fun onDestroy() {
        scope.cancel()
        // Stopped before it finished (pause, profile switch, app closed with "keep going" off): it waits.
        owner?.let { id ->
            NuTubeDownloads.patch(id) { if (it.failed) it else it.copy(percent = -1) }
            NuTubeDownloads.status.update { if (it?.requestId == id) null else it }
        }
        super.onDestroy()
    }
}
