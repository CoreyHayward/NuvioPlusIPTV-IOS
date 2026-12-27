/*
 * Adapted from Nuvio One M by zoga2o3-ops and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One-M/blob/4039fe24c906c83bc09fa373faa83ec85e3092c9/composeApp/src/androidMain/kotlin/com/nuvio/app/youtube/YouTubeSignInReturn.kt
 * Adapted for Nuvio + IPTV on 2026-12-20. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.mobilemedia.youtube

import com.nuvio.mobilemedia.inAppLanguage
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.content.ContextCompat
import com.nuvio.mobilemedia.R
import com.music.bitchord.data.DebugLog as Log

/**
 * Opens YouTube's activate page in a web browser, never in the YouTube app (which claims youtube.com links
 * and can't show that page), and brings the app back once the code is approved.
 */
object YouTubeSignInReturn {
    private const val TAG = "YouTubeSignInReturn"
    private const val YOUTUBE_APP = "com.google.android.youtube"
    private const val CUSTOM_TABS_SERVICE = "android.support.customtabs.action.CustomTabsService"
    private const val EXTRA_SESSION = "android.support.customtabs.extra.SESSION"
    private const val EXTRA_TITLE_VISIBILITY = "android.support.customtabs.extra.TITLE_VISIBILITY"

    /** Browsers to try by name when Android can't name one. */
    private val BROWSERS = listOf(
        "com.android.chrome",
        "com.google.android.browser",
        "org.mozilla.firefox",
        "com.microsoft.emmx",
        "com.brave.browser",
        "com.duckduckgo.mobile.android",
        "com.sec.android.app.sbrowser",
    )

    /** True while an activate page opened from here may still be on screen. */
    @Volatile
    private var tabOpen = false

    /** Opens [link] in a browser tab (or a plain browser), so it is the web sign-in page. */
    fun openActivatePage(context: Context, link: String) {
        val uri = Uri.parse(link)
        if (uri.scheme != "https" || uri.host != "www.youtube.com") return
        val app = context.applicationContext
        YouTubeSignInKeepAlive.start(app)
        val browser = browserPackage(context)
        Log.i(TAG, "opening the activate page in ${browser ?: "a browser"}")
        val newTask = context !is android.app.Activity
        // A browser tab: the standard Custom Tabs extras on a normal view intent, aimed at one browser.
        val tab = Intent(Intent.ACTION_VIEW, uri)
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .putExtras(Bundle().apply { putBinder(EXTRA_SESSION, null) })
            .putExtra(EXTRA_TITLE_VISIBILITY, 1)
        if (newTask) tab.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val opened = browser != null && supportsTabs(context, browser) &&
            runCatching { context.startActivity(tab.setPackage(browser)) }
                .onFailure { Log.w(TAG, "browser tab unavailable", it) }.isSuccess
        tabOpen = opened || openInBrowser(context, uri, browser, newTask)
        if (!tabOpen) YouTubeSignInKeepAlive.stop(app)
    }

    private fun openInBrowser(context: Context, uri: Uri, browser: String?, newTask: Boolean): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
        if (newTask) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (browser != null) intent.setPackage(browser)
        return runCatching { context.startActivity(intent) }
            .onFailure { Log.w(TAG, "couldn't open the activate page", it) }.isSuccess
    }

    private fun supportsTabs(context: Context, pkg: String): Boolean = runCatching {
        context.packageManager.queryIntentServices(Intent(CUSTOM_TABS_SERVICE).setPackage(pkg), 0).isNotEmpty()
    }.getOrDefault(false)

    private fun installed(context: Context, pkg: String): Boolean = runCatching {
        context.packageManager.getPackageInfo(pkg, 0)
        true
    }.getOrDefault(false)

    /**
     * A web browser, never the YouTube app. Prefers the phone's default browser, then any browser
     * that supports tabs, then a known browser by name.
     */
    private fun browserPackage(context: Context): String? {
        val pm = context.packageManager
        val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.example.com")).addCategory(Intent.CATEGORY_BROWSABLE)
        val default = runCatching { pm.resolveActivity(web, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName }
            .getOrNull()?.takeIf { it != "android" && it != YOUTUBE_APP }
        val all = runCatching { pm.queryIntentActivities(web, 0).map { it.activityInfo.packageName } }
            .getOrDefault(emptyList()).distinct().filter { it != YOUTUBE_APP && it != "android" }
        return default?.takeIf { supportsTabs(context, it) }
            ?: all.firstOrNull { supportsTabs(context, it) }
            ?: default
            ?: all.firstOrNull()
            ?: BROWSERS.firstOrNull { installed(context, it) }
    }

    /** Brings the app's own screen back over the browser, but only when this sign-in opened one. */
    fun backToApp(context: Context) {
        YouTubeSignInKeepAlive.stop(context.applicationContext)
        if (!tabOpen) return
        tabOpen = false
        runCatching {
            val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            context.startActivity(launch)
        }.onFailure { Log.w(TAG, "couldn't return to the app", it) }
    }

    /** The sign-in was cancelled or failed, so there is nothing to return from. */
    fun cancelled(context: Context) {
        tabOpen = false
        YouTubeSignInKeepAlive.stop(context.applicationContext)
    }
}

/**
 * Keeps the app running while the YouTube sign-in page is open in the browser. Without it Android treats
 * the app as in the background and holds back its network, so the approval isn't noticed until you return.
 */
class YouTubeSignInKeepAlive : Service() {
    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(newBase.inAppLanguage())

    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.nutube_sign_in_channel), NotificationManager.IMPORTANCE_LOW)
            )
        }
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        val notification = builder
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(getString(R.string.nutube_sign_in_waiting))
            .setOngoing(true)
            .build()
        val started = runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.isSuccess
        if (!started) {
            stopSelf()
            return START_NOT_STICKY
        }
        // A sign-in code stops working after a while, so never outlive it.
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ stopSelf() }, MAX_WAIT_MS)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "youtube_sign_in"
        private const val NOTIFICATION_ID = 7421
        private const val MAX_WAIT_MS = 10 * 60 * 1000L

        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, YouTubeSignInKeepAlive::class.java)) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, YouTubeSignInKeepAlive::class.java)) }
        }
    }
}
