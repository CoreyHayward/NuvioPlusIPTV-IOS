package com.nuvio.app.features.livetv.record

import com.nuvio.mobilemedia.inAppLanguage
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.nuvio.app.features.settings.AppIconPlatform
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.livetv_rec_notification_fallback
import nuvio.composeapp.generated.resources.livetv_rec_notification_title
import org.jetbrains.compose.resources.getString

/**
 * Keeps recordings going while the app is in the background: a foreground service (Android shows
 * a small "Recording" notification for it), with the phone kept awake and Wi-Fi kept on. Started
 * when a recording starts, stopped when none are left.
 */
class LiveTvRecordingService : Service() {
    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(newBase.inAppLanguage())


    companion object {
        private const val NOTIFICATION_ID = 7341

        /**
         * True once the service is in the foreground, until it stops. A start while it's already
         * running does nothing: each start makes Android write out every pending settings change on
         * the main thread first, which could freeze the app while storage was busy.
         */
        @Volatile private var running = false

        /** A start Android hasn't delivered yet, and whether it was asked to stop meanwhile. */
        private var starting = false
        private var stopWanted = false

        @Synchronized
        fun start(context: Context) {
            stopWanted = false
            if (running) return
            val intent = Intent(context, LiveTvRecordingService::class.java)
            starting = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
                else context.startService(intent)
            }.isSuccess
        }

        @Synchronized
        fun stop(context: Context) {
            // Stopping a foreground service before it has shown its notification closes the app:
            // let it start, and it stops itself.
            if (starting) {
                stopWanted = true
                return
            }
            running = false
            runCatching { context.stopService(Intent(context, LiveTvRecordingService::class.java)) }
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        RecordingPlatform.initialize(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val launchIntent = Intent().apply {
            component = AppIconPlatform.currentLauncherComponent(this@LiveTvRecordingService)
            action = Intent.ACTION_MAIN
            setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val notification: Notification = NotificationCompat.Builder(this, RecordingPlatform.CHANNEL_ID)
            .setContentTitle(LiveTvRecorder.text("Recording Live TV") { getString(Res.string.livetv_rec_notification_title) })
            .setContentText(LiveTvRecorder.recordings.value.filter { it.isRecording }.joinToString(", ") { it.title }.ifBlank { LiveTvRecorder.text("Recording") { getString(Res.string.livetv_rec_notification_fallback) } })
            .setSmallIcon(com.nuvio.app.R.drawable.ic_notification_small)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(android.app.PendingIntent.getActivity(this, 0, launchIntent, android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE))
            .build()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                // Android 14+: no daily time limit, so long or back-to-back recordings aren't cut off
                // (Android 15 stops data-sync services after 6 hours a day). Data sync if refused.
                try {
                    startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                } catch (e: Exception) {
                    if (e is SecurityException || e is IllegalArgumentException) {
                        startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                    } else throw e
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            running = true
        } catch (e: Exception) {
            // Not allowed right now (Android 12+ from the background): recording still runs while the app is open.
        }
        // A stop asked for holds until the next start(), for a second start still on its way.
        val stopNow = synchronized(Companion) {
            starting = false
            if (stopWanted) running = false
            stopWanted
        }
        if (stopNow) {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            // With its id, so a start asked for since then isn't stopped along with this one.
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (wakeLock == null) {
            wakeLock = runCatching {
                (getSystemService(Context.POWER_SERVICE) as PowerManager)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Nuvio:LiveTvRecording")
                    .apply { setReferenceCounted(false); acquire(12 * 60 * 60 * 1000L) }
            }.getOrNull()
        }
        if (wifiLock == null) {
            wifiLock = runCatching {
                @Suppress("DEPRECATION")
                (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                    .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Nuvio:LiveTvRecording")
                    .apply { setReferenceCounted(false); acquire() }
            }.getOrNull()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
        wifiLock = null
        super.onDestroy()
    }

    /**
     * Android 15+ reached the daily limit for this kind of service (only if it had to run as data
     * sync). The service must stop within seconds or Android closes the app; recordings already
     * going keep running while the app is open, and the next one starts the service again.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        running = false
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
