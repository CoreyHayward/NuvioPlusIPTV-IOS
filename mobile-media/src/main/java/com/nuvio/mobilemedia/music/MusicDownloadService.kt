/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.mobilemedia.music

import com.nuvio.mobilemedia.inAppLanguage
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import com.nuvio.mobilemedia.R
import kotlinx.coroutines.*

/** Foreground lifetime only. Media3's DownloadService retains a process-wide manager
 * keyed by service class, which would carry the first profile's queue into the next. */
@UnstableApi
class MusicDownloadService : Service() {
    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(newBase.inAppLanguage())

    private var update: Job? = null
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val owner = MusicRuntime.current
        if (owner == null || intent?.getIntExtra("profile", -1) != owner.profile) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.music_downloads_channel_name), NotificationManager.IMPORTANCE_LOW)
            )
        }
        val helper = DownloadNotificationHelper(this, CHANNEL)
        val manager = owner.musicDownloads.downloadManager(this)
        update?.cancel()
        val songs = owner.musicDownloads.songFiles
        update = CoroutineScope(Dispatchers.Main.immediate + owner.job).launch {
            do {
                // Songs saved as files (one at a time, with their own progress), else Music's older queue.
                val files = songs.files.value
                val going = files.filter { it.status == MusicDownloadStatus.DOWNLOADING || it.status == MusicDownloadStatus.QUEUED }
                val notice = if (going.isNotEmpty() && !songs.paused.value && !songs.holding) {
                    val current = going.firstOrNull { it.status == MusicDownloadStatus.DOWNLOADING }
                    val percent = current?.takeIf { it.total > 0 }?.let { (it.bytes * 100 / it.total).toInt() } ?: -1
                    androidx.core.app.NotificationCompat.Builder(this@MusicDownloadService, CHANNEL)
                        .setSmallIcon(R.drawable.ic_music_notification)
                        .setContentTitle(getString(
                            if (songs.waitingForWifi.value) R.string.music_dl_waiting_wifi else R.string.music_dl_downloading_songs,
                            going.size))
                        .setContentText(current?.song?.title)
                        .setOnlyAlertOnce(true).setOngoing(true)
                        .setProgress(100, percent.coerceAtLeast(0), percent < 0)
                        .build()
                } else helper.buildProgressNotification(
                    this@MusicDownloadService, R.drawable.ic_music_notification, null, null,
                    manager.currentDownloads, manager.notMetRequirements
                )
                startForeground(7302, notice)
                delay(1000)
                val songsGoing = !songs.paused.value && !songs.holding && songs.files.value.any {
                    it.status == MusicDownloadStatus.DOWNLOADING || it.status == MusicDownloadStatus.QUEUED
                }
            } while ((!manager.isIdle && !manager.downloadsPaused) || songsGoing)
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        update?.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "music_downloads"
        fun start(app: Context) {
            val owner = MusicRuntime.current ?: return
            val intent = Intent(app, MusicDownloadService::class.java).putExtra("profile", owner.profile)
            ContextCompat.startForegroundService(app, intent)
        }
    }
}
