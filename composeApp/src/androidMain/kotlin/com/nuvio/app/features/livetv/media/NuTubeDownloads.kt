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
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.nuvio.app.R
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.trailer.TrailerPlaybackResolver
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class Transfer(val profile: Int, val clip: Clip, val percent: Int = -1, val failed: Boolean = false)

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

    internal fun start(context: Context, profile: Int, clip: Clip) {
        if (status.value?.failed == false) return
        val request = Transfer(profile, clip)
        status.value = request
        try {
            ContextCompat.startForegroundService(context, Intent(context, VideoDownloadService::class.java)
                .putExtra("profile", profile).putExtra("clip", VideoLibrary.encode(listOf(clip))))
        } catch (_: RuntimeException) {
            status.value = request.copy(failed = true)
        }
    }

    internal fun cancel(context: Context) {
        context.stopService(Intent(context, VideoDownloadService::class.java))
        status.value = null
    }

    /** Publish only complete, playable files. Never present an HLS manifest as an MP4. */
    fun hasAudioAndVideo(file: File): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.path)
            val types = (0 until extractor.trackCount).mapNotNull {
                val format = extractor.getTrackFormat(it)
                if (format.containsKey(MediaFormat.KEY_DURATION) && format.getLong(MediaFormat.KEY_DURATION) <= 0) null
                else format.getString(MediaFormat.KEY_MIME)?.substringBefore('/')
            }
            "video" in types && "audio" in types
        } finally {
            extractor.release()
        }
    }

    /** Media3 reads the HLS master (including separate audio), or a single progressive stream. */
    suspend fun export(context: Context, source: String, part: File, progress: (Int) -> Unit) = coroutineScope {
        val exporter = Transformer.Builder(context).build()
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
                exporter.start(MediaItem.fromUri(source), part.path)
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
    private val manager get() = getSystemService(NotificationManager::class.java)
    private val notificationId = 48371
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "cancel") {
            stopSelf()
            return START_NOT_STICKY
        }
        if (running?.isActive == true) return START_NOT_STICKY
        val profile = intent?.getIntExtra("profile", -1) ?: -1
        val clip = VideoLibrary.decode(intent?.getStringExtra("clip")).singleOrNull()
        if (clip == null || profile != LiveTvPreferences.activeProfile.value ||
            NuTubeDownloads.status.value != Transfer(profile, clip)) {
            stopSelf()
            return START_NOT_STICKY
        }
        val channel = "nutube_downloads"
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(channel, "NuTube", NotificationManager.IMPORTANCE_LOW))
        }
        val cancel = PendingIntent.getService(this, 0, Intent(this, VideoDownloadService::class.java)
            .setAction("cancel"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notice = NotificationCompat.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle(getString(R.string.nt_downloading))
            .setOnlyAlertOnce(true).setOngoing(true)
            .addAction(0, getString(android.R.string.cancel), cancel)
        startForeground(notificationId, notice.setProgress(100, 0, true).build())
        val dir = NuTubeDownloads.directory(this, profile)
        val part = File(dir, clip.id + ".part")
        running = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    check(dir.isDirectory || dir.mkdirs())
                    dir.listFiles()?.filter { it.extension == "part" }?.forEach { it.delete() }
                    check(dir.usableSpace > 32L * 1024 * 1024)
                }
                val source = checkNotNull(TrailerPlaybackResolver.resolveSingleUrlFromYouTubeUrl(clip.watch))
                ensureActive()
                NuTubeDownloads.export(this@VideoDownloadService, source, part) { percent ->
                    if (NuTubeDownloads.status.value?.percent != percent) {
                        NuTubeDownloads.status.value = Transfer(profile, clip, percent)
                        manager.notify(notificationId, notice.setProgress(100, percent, false).build())
                    }
                }
                withContext(Dispatchers.IO) {
                    check(NuTubeDownloads.hasAudioAndVideo(part))
                    ensureActive()
                    check(profile == LiveTvPreferences.activeProfile.value)
                    val final = NuTubeDownloads.file(dir, clip)
                    check(!final.exists())
                    File(dir, clip.id + ".json").writeText(VideoLibrary.encode(listOf(clip)))
                    check(part.renameTo(final))
                }
                NuTubeDownloads.revision.value++
                NuTubeDownloads.status.value = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                NuTubeDownloads.status.value = Transfer(profile, clip, failed = true)
            } finally {
                part.delete()
                stopSelf()
            }
        }
        scope.launch {
            LiveTvPreferences.activeProfile.collect { if (it != profile) stopSelf() }
        }
        scope.launch {
            LiveTvPreferences.settings.collect { if (!it.videosEnabled) stopSelf() }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }

    override fun onDestroy() {
        scope.cancel()
        if (NuTubeDownloads.status.value?.failed == false) NuTubeDownloads.status.value = null
        super.onDestroy()
    }
}
