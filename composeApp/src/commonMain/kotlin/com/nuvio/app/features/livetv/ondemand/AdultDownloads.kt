package com.nuvio.app.features.livetv.ondemand

import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.livetv.data.LiveTvDirs
import com.nuvio.app.features.livetv.data.LiveTvFiles
import com.nuvio.app.features.livetv.data.liveTvJson
import com.nuvio.app.features.livetv.parental.ParentalControls
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer

/**
 * Which downloads are adult titles, by video id. Downloads are shared by every profile and the
 * entry itself doesn't say, so a profile that locks adult content looks it up here.
 */
internal object AdultDownloads {
    private const val FILE = "adult_downloads.json"
    private val format = SetSerializer(String.serializer())
    private var cached: Set<String>? = null

    fun all(): Set<String> = cached ?: runCatching {
        LiveTvFiles.readSmall(LiveTvDirs.STATE, FILE)?.let { liveTvJson.decodeFromString(format, it) }
    }.getOrNull().orEmpty().also { cached = it }

    fun note(videoId: String, adult: Boolean) {
        val before = all()
        val after = if (adult) before + videoId else before - videoId
        if (after == before) return
        cached = after
        runCatching {
            LiveTvFiles.writeSmall(LiveTvDirs.STATE, "$FILE.tmp", liveTvJson.encodeToString(format, after))
            LiveTvFiles.replace(LiveTvDirs.STATE, "$FILE.tmp", FILE)
        }
    }

    /** What the catalog said about downloads not in the list, so it's only asked once. */
    private val looked = mutableMapOf<String, Boolean>()
    private val lookLock = SynchronizedObject()

    /**
     * Whether [item] is an adult title. One the list doesn't have is looked up in the catalog by
     * its video id; one the catalog no longer has is judged by its title.
     */
    fun isAdult(item: DownloadItem): Boolean {
        if (item.playlistSource?.adult == true || item.videoId in all()) return true
        val prefix = "${OnDemandPlayback.PROVIDER_ID}:"
        if (!item.videoId.startsWith(prefix)) return false
        synchronized(lookLock) { looked[item.videoId] }?.let { return it }
        var uid = item.videoId.removePrefix(prefix)
        // An episode's video id ends in its season and number.
        if (item.episodeNumber != null) uid = uid.substringBeforeLast(':').substringBeforeLast(':')
        val parts = uid.split(':', limit = 3)
        val found = if (parts.size != 3) null
            else runCatching { OnDemandStore.item(parts[1], VodKind.of(parts[0]), parts[2]) }.getOrNull()
        if (found == null) return ParentalControls.isAdultTitle(item.title, null)
        val adult = runCatching { OnDemandStore.isAdult(found) }.getOrDefault(true)
        synchronized(lookLock) { looked[item.videoId] = adult }
        return adult
    }

    /** Read the file, and ask the catalog, again next time. */
    fun forget() {
        cached = null
        synchronized(lookLock) { looked.clear() }
    }
}
