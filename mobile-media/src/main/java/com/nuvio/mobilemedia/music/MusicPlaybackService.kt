/*
 * Nuvio One by zoga2o3-ops and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicPlaybackService.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.mobilemedia.music

import com.nuvio.mobilemedia.inAppLanguage
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaStyleNotificationHelper
import com.nuvio.mobilemedia.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps Music playing when the music screens are not on screen.
 *
 * This deliberately is not a MediaSessionService: Media3's service waits for a player state
 * change before calling startForeground(), and on newer Android versions a startForegroundService()
 * call that isn't followed quickly enough kills the process. A plain foreground service can call
 * startForeground() immediately, every time it is started, and still expose the MediaSession for
 * hardware buttons and the system's media controls.
 */
@UnstableApi
class MusicPlaybackService : Service() {
    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(newBase.inAppLanguage())

    companion object {
        private const val CHANNEL_ID = "nuvio_music_playback"
        private const val NOTIFICATION_ID = 7301
        private const val ACTION_TOGGLE = "com.nuvio.mobilemedia.music.TOGGLE"
        private const val ACTION_NEXT = "com.nuvio.mobilemedia.music.NEXT"
        private const val ACTION_PREVIOUS = "com.nuvio.mobilemedia.music.PREVIOUS"
        private const val ACTION_STOP = "com.nuvio.mobilemedia.music.STOP"

        @Volatile
        var running = false
            private set

        /** Starts the playback service. Safe to call before the first track plays. */
        fun start(context: Context) {
            if (running) return // the service already exists and follows the player state
            val app = context.applicationContext
            val intent = Intent(app, MusicPlaybackService::class.java)
            runCatching { ContextCompat.startForegroundService(app, intent) }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var notificationJob: Job? = null

    private val owner = MusicRuntime.current

    override fun onCreate() {
        super.onCreate()
        if (owner == null) { stopSelf(); return }
        running = true
        MusicPlayer.init(this)
        createChannel()
        // Satisfy the foreground start immediately; the notification is refined as tracks change.
        startForeground(NOTIFICATION_ID, buildNotification())
        notificationJob = scope.launch {
            MusicPlayer.state
                .map { Triple(it.song?.videoId, it.isPlaying, it.error) }
                .distinctUntilChanged()
                .collect {
                    if (MusicPlayer.state.value.song == null) return@collect
                    startForeground(NOTIFICATION_ID, buildNotification())
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (owner == null || owner !== MusicRuntime.current) { stopSelf(); return START_NOT_STICKY }
        // A repeated startForegroundService() still expects a startForeground() call, even when
        // the service is already running. Do it before anything else.
        startForeground(NOTIFICATION_ID, buildNotification())
        when (intent?.action) {
            ACTION_TOGGLE -> MusicPlayer.toggle()
            ACTION_NEXT -> MusicPlayer.next()
            ACTION_PREVIOUS -> MusicPlayer.previous()
            ACTION_STOP -> {
                MusicPlayer.stop()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (owner == null || owner !== MusicRuntime.current || !MusicPlayer.isPlayingNow) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        running = false
        notificationJob?.cancel()
        scope.cancel()
        if (owner != null && owner === MusicRuntime.current) owner.musicPlayer.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.music_playback_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.music_playback_channel_description)
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val state = MusicPlayer.state.value
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_music_notification)
            .setContentTitle(state.song?.title ?: "Nuvio Music")
            .setContentText(state.song?.artist ?: getString(com.nuvio.mobilemedia.R.string.mcode_ready_to_play))
            .setContentIntent(openAppIntent())
            .setDeleteIntent(serviceIntent(ACTION_STOP, 4))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setOngoing(state.isPlaying)
            .addAction(
                android.R.drawable.ic_media_previous,
                "Previous",
                serviceIntent(ACTION_PREVIOUS, 1)
            )
            .addAction(
                if (state.isPlaying) android.R.drawable.ic_media_pause
                else android.R.drawable.ic_media_play,
                getString(if (state.isPlaying) com.nuvio.mobilemedia.R.string.music_dl_pause else com.nuvio.mobilemedia.R.string.music_dl_play),
                serviceIntent(ACTION_TOGGLE, 2)
            )
            .addAction(
                android.R.drawable.ic_media_next,
                "Next",
                serviceIntent(ACTION_NEXT, 3)
            )

        MusicPlayer.mediaSession?.let { session ->
            builder.setStyle(
                MediaStyleNotificationHelper.MediaStyle(session)
                    .setShowActionsInCompactView(0, 1, 2)
            )
        }
        return builder.build()
    }

    private fun openAppIntent(): PendingIntent? {
        // The launcher alias may be unavailable. Keep notification controls and playback working.
        val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return null
        intent.apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun serviceIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, MusicPlaybackService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
