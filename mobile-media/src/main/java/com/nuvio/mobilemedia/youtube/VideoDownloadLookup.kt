/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia.youtube

import com.nuvio.mobilemedia.inAppLanguage
import android.content.Context
import com.liskovsoft.mediaserviceinterfaces.data.MediaFormat
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import com.liskovsoft.sharedutils.rx.RxHelper
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData
import com.nuvio.mobilemedia.MobileMedia
import com.nuvio.mobilemedia.R
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** One quality a video can be saved in: its picture file and its sound file (sizes are 0 when not known). */
class VideoDownloadChoice(
    val height: Int,
    val videoUrl: String,
    val videoBytes: Long,
    val audioUrl: String,
    val audioBytes: Long,
)

/** The qualities of one video, best first, and the YouTube client whose links they are. */
class VideoDownloadLinks(val client: String, val userAgent: String, val choices: List<VideoDownloadChoice>)

/** YouTube has nothing to download. [reason] is its own reason in plain words, or null when it only gave no links. */
class VideoDownloadRefused(val reason: String?, val live: Boolean = false) : IOException(reason ?: "no download links")

/** Finds download links with NuTube's own player lookup, so a video that plays can also be saved. */
internal object VideoDownloadLookup {
    private const val MAX_CLIENT_SWITCHES = 5
    private const val LOOKUP_TIMEOUT_MS = 30_000L
    private const val LOOKUP_BUDGET_MS = 75_000L

    /** Clients whose links for finished videos usually answer 403 (the same list the player skips). */
    private val BROKEN_CLIENTS = setOf(
        "WEB", "WEB_CREATOR", "WEB_REMIX", "WEB_EMBEDDED_PLAYER", "MWEB",
        "ANDROID_VR", "iOS", "TVHTML5_SIMPLY_EMBEDDED_PLAYER"
    )

    private class Reply(val info: MediaItemFormatInfo?)

    /** The page that held the engine's sign-in was closed while looking. */
    private class EngineClosed : IOException("NuTube was closed")

    /** Blocking; call from an IO dispatcher. Clients in [refused] are skipped: their links didn't download. */
    fun find(context: Context, videoId: String, refused: Set<String>, ensureActive: () -> Unit): VideoDownloadLinks {
        runCatching { YouTubeContentRegion.apply(context) }
        runCatching { MediaServiceData.instance().setFormatEnabled(MediaServiceData.FORMATS_EXTENDED_HLS, false) }
        // Links kept from an earlier lookup may be the ones that were just refused.
        if (refused.isNotEmpty()) runCatching { PlaybackFormats.forgetLastFormat() }

        // Asked for before every step: NuTube or Music can be opened or closed while a download looks for its links.
        fun engine() = YouTubeAccountScopes.currentOrNull()?.let { scope ->
            runCatching { YouTubeAccountScopes.engine(context, scope) }.getOrNull()
        } ?: throw EngineClosed()

        val tried = mutableListOf<String>()
        runCatching { engine().resetPlaybackClient() }
        val deadline = android.os.SystemClock.elapsedRealtime() + LOOKUP_BUDGET_MS
        val info = try {
            lookupVideoFormats(
                maxSwitches = MAX_CLIENT_SWITCHES + refused.size,
                remainingMs = { (deadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L) },
                read = { remaining ->
                    ensureActive()
                    val media = engine().mediaItemService
                    RxHelper.fromCallable { Reply(media.getFormatInfo(videoId)) }
                        .timeout(minOf(LOOKUP_TIMEOUT_MS, remaining), TimeUnit.MILLISECONDS)
                        .blockingFirst().info
                },
                playable = { found ->
                    val good = found.isLive || usable(found, refused)
                    val answer = if (good) "ok" else if (found.isUnplayable) "refused" else "no links"
                    tried.add("${found.clientInfo?.clientName ?: "?"} $answer")
                    good
                },
                switchClient = {
                    ensureActive()
                    engine().switchNextClientNow()
                },
            )
        } catch (_: TimeoutException) {
            report(tried + "timed out")
            throw VideoDownloadRefused(context.inAppLanguage().getString(R.string.nutube_lookup_timeout))
        }
        report(tried)
        if (info == null) throw VideoDownloadRefused(null)
        if (info.isLive) throw VideoDownloadRefused(null, live = true)
        if (!usable(info, refused)) {
            if (!info.isUnplayable) throw VideoDownloadRefused(null)
            val signedIn = runCatching { engine().signInService.isSigned }.getOrDefault(false)
            throw VideoDownloadRefused(youTubeRefusalText(context, info.playabilityReason, signedIn))
        }
        return VideoDownloadLinks(
            client = info.clientInfo?.clientName.orEmpty(),
            userAgent = info.clientInfo?.userAgent.orEmpty(),
            choices = downloadChoices(info.adaptiveFormats.orEmpty()),
        )
    }

    /** Which YouTube clients were asked and what they said; never links or account data. */
    private fun report(tried: List<String>) {
        MobileMedia.report("NuTube download lookup: " + tried.joinToString(", ").ifBlank { "no answer" })
    }

    private fun usable(info: MediaItemFormatInfo, refused: Set<String>): Boolean {
        val client = info.clientInfo?.clientName
        return !info.isUnplayable && client !in BROKEN_CLIENTS && client !in refused &&
            downloadChoices(info.adaptiveFormats.orEmpty()).isNotEmpty()
    }

    /** H.264 pictures with AAC sound (they fit an MP4 every phone plays), one per height, best first. */
    private fun downloadChoices(formats: List<MediaFormat>): List<VideoDownloadChoice> {
        fun MediaFormat.link(): String? = url?.takeIf { it.startsWith("https://") && formatType == MediaFormat.FORMAT_TYPE_DASH }
        fun MediaFormat.size(): Long = clen?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        fun MediaFormat.rate(): Long = bitrate?.toLongOrNull() ?: 0L
        fun MediaFormat.type(): String = mimeType.orEmpty().lowercase()
        // A Short is upright: its quality is its shorter side, as YouTube labels it.
        fun MediaFormat.lines(): Int = if (width > 0 && height > 0) minOf(width, height) else height
        val sounds = formats.filter { it.link() != null && it.type().startsWith("audio/mp4") && "mp4a" in it.type() && !it.isDrc }
        if (sounds.isEmpty()) return emptyList()
        // The video's own language (YouTube marks it ".4"), else the track with no language, else any.
        val own = sounds.filter { it.audioTrackId?.endsWith(".4") == true }
            .ifEmpty { sounds.filter { it.audioTrackId.isNullOrBlank() } }
            .ifEmpty { sounds }
        val sound = own.maxBy { it.rate() }
        return formats
            .filter { it.link() != null && it.type().startsWith("video/mp4") && "avc1" in it.type() && it.lines() > 0 }
            .groupBy { it.lines() }
            .map { (lines, same) ->
                val picture = same.maxBy { it.rate() }
                VideoDownloadChoice(lines, checkNotNull(picture.link()), picture.size(), checkNotNull(sound.link()), sound.size())
            }
            .sortedByDescending { it.height }
    }
}

/** Turns YouTube's reason for refusing a video into something that says what to do. */
internal fun youTubeRefusalText(context: Context, reason: String?, signedIn: Boolean): String {
    val r = reason.orEmpty().lowercase()
    fun text(id: Int) = context.getString(id)
    return when {
        "age" in r || "confirm your age" in r || "inappropriate" in r ->
            if (signedIn) text(R.string.nutube_age_account)
            else text(R.string.nutube_age_signin)
        "country" in r || "region" in r || "location" in r -> text(R.string.nutube_country)
        "private" in r -> text(R.string.nutube_private)
        "member" in r || "join this channel" in r -> text(R.string.nutube_members)
        "premiere" in r || "will begin" in r || "live event" in r -> text(R.string.nutube_not_started)
        "copyright" in r -> text(R.string.nutube_copyright)
        "removed" in r || "terminated" in r || "no longer available" in r || "unavailable" in r ->
            text(R.string.nutube_unavailable)
        "sign in" in r -> text(R.string.nutube_sign_in_watch)
        reason.isNullOrBlank() -> text(R.string.nutube_cant_play)
        else -> reason
    }
}
