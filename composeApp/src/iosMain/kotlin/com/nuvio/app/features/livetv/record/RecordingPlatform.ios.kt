package com.nuvio.app.features.livetv.record

import com.nuvio.app.features.notifications.IosNotificationAuthorization
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import platform.Foundation.NSFileManager
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.create
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeToFile
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskInvalid
import platform.posix.rename

@OptIn(ExperimentalForeignApi::class)
internal actual object RecordingPlatform {
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var backgroundTask = UIBackgroundTaskInvalid

    actual val available: Boolean get() = recordingsDirectory() != null

    actual fun recordingsRoot(): String = recordingsDirectory().orEmpty()

    actual fun listRecordingDirs(): List<String> {
        val root = recordingsDirectory() ?: return emptyList()
        val fileManager = NSFileManager.defaultManager
        return fileManager.contentsOfDirectoryAtPath(root, null)
            ?.filterIsInstance<String>()
            ?.map { "$root/$it" }
            ?.filter(::isDirectory)
            .orEmpty()
    }

    actual fun readText(path: String): String? =
        NSString.stringWithContentsOfFile(path, NSUTF8StringEncoding, null) as? String

    actual fun writeText(path: String, text: String) {
        val parent = path.substringBeforeLast('/', missingDelimiterValue = "")
        check(parent.isNotBlank() && NSFileManager.defaultManager.createDirectoryAtPath(parent, true, null, null)) {
            "The recording folder could not be created"
        }
        val temporary = "$path.tmp"
        check(NSString.create(string = text).writeToFile(temporary, true, NSUTF8StringEncoding, null)) {
            "Recording details could not be saved"
        }
        if (rename(temporary, path) != 0) {
            NSFileManager.defaultManager.removeItemAtPath(temporary, null)
            check(NSString.create(string = text).writeToFile(path, true, NSUTF8StringEncoding, null)) {
                "Recording details could not be saved"
            }
        }
    }

    actual fun exists(path: String): Boolean = NSFileManager.defaultManager.fileExistsAtPath(path)

    actual fun deleteDir(path: String) {
        runCatching { NSFileManager.defaultManager.removeItemAtPath(path, null) }
    }

    actual fun dirSize(path: String): Long {
        val fileManager = NSFileManager.defaultManager
        val pending = ArrayDeque<String>().apply { add(path) }
        var total = 0L
        while (pending.isNotEmpty()) {
            val current = pending.removeLast()
            if (isDirectory(current)) {
                fileManager.contentsOfDirectoryAtPath(current, null)
                    ?.filterIsInstance<String>()
                    ?.forEach { pending.add("$current/$it") }
            } else {
                total += fileSize(current)
            }
        }
        return total
    }

    actual fun fileSize(path: String): Long {
        val attributes = NSFileManager.defaultManager.attributesOfItemAtPath(path, error = null)
            ?: return 0L
        if ((attributes["NSFileType"] as? String) == "NSFileTypeDirectory") return 0L
        return (attributes["NSFileSize"] as? Number)?.toLong() ?: 0L
    }

    actual fun usableSpace(): Long {
        val path = recordingsDirectory() ?: return 0L
        val attributes = NSFileManager.defaultManager.attributesOfFileSystemForPath(path, error = null)
        return (attributes?.get("NSFileSystemFreeSize") as? Number)?.toLong() ?: Long.MAX_VALUE
    }

    actual fun playUrl(path: String): String = NSURL.fileURLWithPath(path).absoluteString.orEmpty()

    actual suspend fun download(
        url: String,
        headers: Map<String, String>,
        path: String,
        append: Boolean,
        shouldStop: () -> Boolean,
        mediaPolicy: com.nuvio.app.features.livetv.stalker.StalkerMediaPolicy?,
        onProgress: (Long) -> Unit,
    ) = IosRecordingHttp.download(url, headers, path, append, shouldStop, mediaPolicy, onProgress)

    actual suspend fun fetchText(
        url: String,
        headers: Map<String, String>,
        mediaPolicy: com.nuvio.app.features.livetv.stalker.StalkerMediaPolicy?,
    ): String = IosRecordingHttp.fetchTextAt(url, headers, mediaPolicy).first

    actual suspend fun fetchTextAt(
        url: String,
        headers: Map<String, String>,
        mediaPolicy: com.nuvio.app.features.livetv.stalker.StalkerMediaPolicy?,
    ): Pair<String, String> = IosRecordingHttp.fetchTextAt(url, headers, mediaPolicy)

    actual fun keepAlive(active: Boolean) {
        backgroundScope.launch {
            val app = UIApplication.sharedApplication
            if (active) {
                if (backgroundTask == UIBackgroundTaskInvalid) {
                    var task = UIBackgroundTaskInvalid
                    task = app.beginBackgroundTaskWithName("Live TV recording", {
                        if (task != UIBackgroundTaskInvalid) {
                            app.endBackgroundTask(task)
                            if (backgroundTask == task) backgroundTask = UIBackgroundTaskInvalid
                        }
                    })
                    backgroundTask = task
                }
            } else {
                val task = backgroundTask
                backgroundTask = UIBackgroundTaskInvalid
                if (task != UIBackgroundTaskInvalid) {
                    app.endBackgroundTask(task)
                }
            }
        }
    }

    actual fun scheduleAlarm(id: String, atMs: Long) = IosRecordingNotifications.scheduleAlarm(id, atMs)

    actual fun cancelAlarm(id: String) = IosRecordingNotifications.cancelAlarm(id)

    actual fun canScheduleExact(): Boolean = true

    actual fun requestExactAlarms() = Unit

    actual fun notificationsAllowed(): Boolean = IosNotificationAuthorization.isAuthorized()

    actual fun notify(id: String, title: String, text: String) = IosRecordingNotifications.notify(id, title, text)

    actual fun notifyReminder(id: String, title: String, text: String, openUrl: String?, important: Boolean) =
        IosRecordingNotifications.notifyReminder(id, title, text, openUrl, important)

    actual fun cancelNotification(id: String) = IosRecordingNotifications.cancelNotification(id)

    actual fun online(): Boolean = true

    private fun recordingsDirectory(): String? {
        val path = "${NSHomeDirectory().trimEnd('/')}/Library/Application Support/Nuvio/recordings"
        if (!NSFileManager.defaultManager.createDirectoryAtPath(path, true, null, null)) return null
        NSURL.fileURLWithPath(path).setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
        return path
    }

    private fun isDirectory(path: String): Boolean =
        (NSFileManager.defaultManager.attributesOfItemAtPath(path, error = null)?.get("NSFileType") as? String) == "NSFileTypeDirectory"
}
