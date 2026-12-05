package com.nuvio.app.features.livetv.record

import com.nuvio.app.features.livetv.LiveTvAlarms
import com.nuvio.app.features.livetv.LiveTvDeepLinks
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSDate
import platform.Foundation.NSUserDefaults
import platform.Foundation.timeIntervalSince1970
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNTimeIntervalNotificationTrigger
import platform.UserNotifications.UNUserNotificationCenter

@OptIn(ExperimentalForeignApi::class)
internal object IosRecordingNotifications {
    private const val scheduledAlarmAtPrefix = "nuvio.alarm.scheduled_at."
    private const val alarmMarkerRetentionMs = 14L * 24 * 60 * 60 * 1_000
    private val alarmScheduleLock = SynchronizedObject()
    private val center get() = UNUserNotificationCenter.currentNotificationCenter()

    fun scheduleAlarm(id: String, atMs: Long) {
        synchronized(alarmScheduleLock) {
            val defaults = NSUserDefaults.standardUserDefaults
            val nowMs = (NSDate().timeIntervalSince1970 * 1_000.0).toLong()
            pruneOldAlarmMarkers(defaults, nowMs)

            val scheduleKey = scheduledAlarmAtKey(id)
            val previousAtMs = defaults.stringForKey(scheduleKey)?.toLongOrNull()
            if (shouldSuppressAlreadyDueAlarmRearm(previousAtMs, atMs, nowMs)) return@synchronized

            defaults.setObject(atMs.toString(), forKey = scheduleKey)
            val identifier = alarmRequestId(id)
            center.removePendingNotificationRequestsWithIdentifiers(listOf(identifier))
            val (title, body, openUrl) = scheduledNotice(id)
            val important = id.startsWith(LiveTvAlarms.REMINDER) ||
                id.startsWith(LiveTvAlarms.SPORTS) ||
                id.startsWith(LiveTvAlarms.LIVE)
            val content = content(title, body, openUrl, important)
            val seconds = ((atMs / 1000.0) - NSDate().timeIntervalSince1970).coerceAtLeast(1.0)
            val trigger = UNTimeIntervalNotificationTrigger.triggerWithTimeInterval(timeInterval = seconds, repeats = false)
            center.addNotificationRequest(
                UNNotificationRequest.requestWithIdentifier(identifier = identifier, content = content, trigger = trigger),
            ) { _ -> }
        }
    }

    fun cancelAlarm(id: String) {
        synchronized(alarmScheduleLock) {
            val identifier = alarmRequestId(id)
            center.removePendingNotificationRequestsWithIdentifiers(listOf(identifier))
            center.removeDeliveredNotificationsWithIdentifiers(listOf(identifier))
            NSUserDefaults.standardUserDefaults.removeObjectForKey(scheduledAlarmAtKey(id))
        }
    }

    fun notify(id: String, title: String, text: String) {
        post("nuvio.recording.$id", content(title, text, null, important = false))
    }

    fun notifyReminder(id: String, title: String, text: String, openUrl: String?, important: Boolean) {
        post("nuvio.reminder.$id", content(title, text, openUrl, important))
    }

    fun cancelNotification(id: String) {
        listOf("nuvio.recording.$id", "nuvio.reminder.$id").forEach { identifier ->
            center.removePendingNotificationRequestsWithIdentifiers(listOf(identifier))
            center.removeDeliveredNotificationsWithIdentifiers(listOf(identifier))
        }
    }

    private fun post(identifier: String, content: UNMutableNotificationContent) {
        center.removePendingNotificationRequestsWithIdentifiers(listOf(identifier))
        center.removeDeliveredNotificationsWithIdentifiers(listOf(identifier))
        center.addNotificationRequest(
            UNNotificationRequest.requestWithIdentifier(identifier = identifier, content = content, trigger = null),
        ) { _ -> }
    }

    private fun content(
        title: String,
        text: String,
        openUrl: String?,
        important: Boolean,
    ): UNMutableNotificationContent = UNMutableNotificationContent().apply {
        setTitle(title)
        setBody(text)
        if (openUrl != null) setUserInfo(mapOf("deeplink" to openUrl))
        if (important) setSound(UNNotificationSound.defaultSound())
    }

    private fun scheduledNotice(id: String): Triple<String, String, String?> = when {
        id.startsWith(LiveTvAlarms.REMINDER) -> {
            val payload = id.removePrefix(LiveTvAlarms.REMINDER)
            val delimiter = payload.lastIndexOf('|')
            val url = payload.takeIf { delimiter > 0 }
                ?.substring(0, delimiter)
                ?.let(LiveTvDeepLinks::channelUrl)
            Triple("Live TV reminder", "A programme you asked about is starting soon.", url)
        }
        id.startsWith(LiveTvAlarms.SPORTS) -> {
            val eventId = id.removePrefix(LiveTvAlarms.SPORTS)
            Triple("Game reminder", "A game you follow is starting soon.", LiveTvDeepLinks.sportsGameUrl(eventId))
        }
        id.startsWith(LiveTvAlarms.LIVE) -> {
            val eventId = id.removePrefix(LiveTvAlarms.LIVE)
            Triple("Game starting", "A game from your teams is starting. Open Nuvio for scores.", LiveTvDeepLinks.sportsGameUrl(eventId))
        }
        else -> Triple(
            "Recording due",
            "Open Nuvio to start this scheduled recording. iOS cannot start recordings in the background.",
            null,
        )
    }

    private fun alarmRequestId(id: String) = "nuvio.alarm.$id"

    private fun scheduledAlarmAtKey(id: String) = "$scheduledAlarmAtPrefix$id"

    private fun pruneOldAlarmMarkers(defaults: NSUserDefaults, nowMs: Long) {
        val oldestRetainedAt = nowMs - alarmMarkerRetentionMs
        defaults.dictionaryRepresentation().keys.forEach { rawKey ->
            val key = rawKey as? String ?: return@forEach
            if (!key.startsWith(scheduledAlarmAtPrefix)) return@forEach
            val scheduledAtMs = defaults.stringForKey(key)?.toLongOrNull()
            if (scheduledAtMs == null || scheduledAtMs < oldestRetainedAt) {
                defaults.removeObjectForKey(key)
            }
        }
    }
}
