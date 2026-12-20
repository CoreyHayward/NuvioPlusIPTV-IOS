/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.livetv.media

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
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
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.trailer.TrailerPlaybackResolver
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class Transfer(
    val profile: Int,
    val clip: Clip,
    val quality: VideoDownloadQuality? = null,
    val percent: Int = -1,
    val failed: Boolean = false,
    val requestId: String = UUID.randomUUID().toString(),
)

object NuTubeDownloads {
    internal val status = MutableStateFlow<Transfer?>(null)
    internal val revision = MutableStateFlow(0L)

    internal fun directory(context: Context, profile: Int) = File(context.noBackupFilesDir, "nutube/$profile")
    internal fun file(dir: File, clip: Clip): File {
        require(VideoLibrary.id(clip.id) == clip.id)
        return File(dir, clip.id + ".mp4")
    }

    internal fun list(dir: File): List<Clip> = dir.listFiles().orEmpty()
        .filter { it.extension == "mp4" && it.length() > 0 }
        .sortedByDescending { it.lastModified() }
        .mapNotNull { video ->
            val id = video.nameWithoutExtension.takeIf { VideoLibrary.id(it) == it } ?: return@mapNotNull null
            runCatching { VideoLibrary.decode(File(dir, "$id.json").readText()).firstOrNull { it.id == id } }
                .getOrNull() ?: Clip(id, id)
        }

    internal fun start(context: Context, profile: Int, clip: Clip, quality: VideoDownloadQuality? = null): Boolean {
        val previous = status.value
        if (previous?.failed == false || VideoLibrary.id(clip.id) != clip.id) return false
        val request = Transfer(profile, clip, quality)
        if (!status.compareAndSet(previous, request)) return false
        try {
            ContextCompat.startForegroundService(context, Intent(context, VideoDownloadService::class.java)
                .putExtra("request", request.requestId))
            return true
        } catch (_: RuntimeException) {
            status.compareAndSet(request, request.copy(failed = true))
            return false
        }
    }

    internal fun cancel(context: Context) {
        context.stopService(Intent(context, VideoDownloadService::class.java))
        status.value = null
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
                else if (type == "video" && expectedHeight != null && format.getInteger(MediaFormat.KEY_HEIGHT) != expectedHeight) null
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
}

internal class VideoDownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var running: Job? = null
    private var owner: String? = null
    private val manager get() = getSystemService(NotificationManager::class.java)
    private val notificationId = 48371
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra("request")
        val request = NuTubeDownloads.status.value
        if (intent?.action == "cancel") {
            if (id == owner || running?.isActive != true) stopSelf()
            return START_NOT_STICKY
        }
        // The service can receive an old intent after a cancellation and immediate retry.
        if (request == null || request.failed || request.requestId != id) {
            if (running?.isActive != true) stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if (owner == id && running?.isActive == true) return START_NOT_STICKY
        owner = id
        running?.cancel()
        val profile = request.profile
        val clip = request.clip
        if (profile != LiveTvPreferences.activeProfile.value || !LiveTvPreferences.settings.value.videosEnabled) {
            stopSelf()
            return START_NOT_STICKY
        }
        val channel = "nutube_downloads"
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(channel, "NuTube", NotificationManager.IMPORTANCE_LOW))
        }
        val cancel = PendingIntent.getService(this, id.hashCode(), Intent(this, VideoDownloadService::class.java)
            .setAction("cancel").putExtra("request", id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notice = NotificationCompat.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle(getString(R.string.nt_downloading))
            .setOnlyAlertOnce(true).setOngoing(true)
            .addAction(0, getString(android.R.string.cancel), cancel)
        try {
            startForeground(notificationId, notice.setProgress(100, 0, true).build())
        } catch (_: RuntimeException) {
            NuTubeDownloads.status.compareAndSet(request, request.copy(failed = true))
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        val dir = NuTubeDownloads.directory(this, profile)
        val part = File(dir, "${clip.id}.$id.part")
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
                    val saved = NuTubeDownloads.file(dir, clip)
                    if (saved.isFile && saved.length() > 0L) return@withContext true
                    dir.listFiles()?.filter { it.extension == "part" }?.forEach { it.delete() }
                    check(dir.usableSpace > 32L * 1024 * 1024)
                    false
                }
                if (existing) {
                    NuTubeDownloads.revision.value++
                    return@launch
                }
                val source = request.quality ?: VideoDownloadQuality(null,
                    MediaItem.fromUri(checkNotNull(TrailerPlaybackResolver.resolveSingleUrlFromYouTubeUrl(clip.watch))))
                ensureActive()
                NuTubeDownloads.export(this@VideoDownloadService, source, part) { percent ->
                    val current = NuTubeDownloads.status.value
                    if (current != null && current.requestId == id && current.percent != percent &&
                        NuTubeDownloads.status.compareAndSet(current, current.copy(percent = percent))
                    ) {
                        manager.notify(notificationId, notice.setProgress(100, percent, false).build())
                    }
                }
                withContext(Dispatchers.IO) {
                    check(NuTubeDownloads.hasAudioAndVideo(part, request.quality?.height))
                    ensureActive()
                    check(profile == LiveTvPreferences.activeProfile.value && LiveTvPreferences.settings.value.videosEnabled)
                    check(NuTubeDownloads.status.value?.requestId == id)
                    val final = NuTubeDownloads.file(dir, clip)
                    check(!final.exists() || (final.isFile && final.length() == 0L && final.delete()))
                    File(dir, clip.id + ".json").writeText(VideoLibrary.encode(listOf(clip)))
                    check(part.renameTo(final))
                }
                NuTubeDownloads.revision.value++
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                NuTubeDownloads.status.update { if (it?.requestId == id) request.copy(failed = true) else it }
            } finally {
                profileWatch.cancel()
                featureWatch.cancel()
                part.delete()
                clearRunning(id)
                if (owner == id) stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun clearRunning(id: String) {
        NuTubeDownloads.status.update { if (it?.requestId == id && !it.failed) null else it }
    }

    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }

    override fun onDestroy() {
        scope.cancel()
        owner?.let(::clearRunning)
        super.onDestroy()
    }
}
