/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.mobilemedia.youtube

/** Separators YouTube puts between the parts of a card's second line. */
private val YOUTUBE_INFO_SEPARATOR = Regex("\\s+[.·•|]\\s+|\\s*[•·|]\\s*|\\n")

/** Bidi and zero-width marks the engine wraps around these parts; they stop "@" checks matching. */
private val YOUTUBE_INVISIBLE = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069\\u061C\\uFEFF]")

private fun String.cleanYouTubeText(): String = replace(YOUTUBE_INVISIBLE, "").trim()

private fun youtubeInfoSegments(meta: String): List<String> =
    meta.split(YOUTUBE_INFO_SEPARATOR).map { it.cleanYouTubeText() }.filter { it.isNotBlank() }

/** Case and spacing don't matter when deciding whether two info parts are the same channel. */
private fun youtubeInfoKey(value: String): String =
    value.lowercase().filter { it.isLetterOrDigit() }

/**
 * The channel in a card's channel line, for telling channels apart by name. Some feeds add the handle, views and time
 * to that line; those are left out. Empty when there is no name.
 */
internal fun youtubeChannelKey(author: String?): String {
    val parts = youtubeInfoSegments(author.orEmpty()).filterNot { it.startsWith("@") }
    val name = parts.take(1) + parts.drop(1).takeWhile { !looksLikeYouTubeCount(it) && !looksLikeYouTubeTime(it) }
    return youtubeInfoKey(name.joinToString(""))
}

/** Whether a card is from a hidden channel: by its channel id, or by the channel's name when the card has no id. */
internal fun fromHiddenChannel(channelId: String?, author: String?, ids: Set<String>, names: Set<String>): Boolean =
    if (channelId != null) channelId in ids else names.isNotEmpty() && youtubeChannelKey(author) in names

/** A views line rather than a channel name. */
private fun looksLikeYouTubeCount(value: String): Boolean =
    value.any { it.isDigit() } && (
        value.contains("view", ignoreCase = true) ||
            value.contains("watch", ignoreCase = true) ||
            Regex("\\b\\d+(\\.\\d+)?\\s*[KMB]\\b", RegexOption.IGNORE_CASE).containsMatchIn(value)
        )

/** Whether a segment is a posted-time phrase rather than a count or channel. */
private fun looksLikeYouTubeTime(value: String): Boolean =
    value.contains("ago", ignoreCase = true) ||
        value.contains("yesterday", ignoreCase = true) ||
        value.contains("today", ignoreCase = true) ||
        Regex("\\b(19|20)\\d{2}\\b").containsMatchIn(value)

/** A card's text under the title: the [channel], then the views and upload time ([details]). Either can be empty. */
internal data class YouTubeCardInfo(val channel: String, val details: String)

/**
 * Sorts out a card's channel line, second line and post time, as the TV app does: feeds put the channel, handle,
 * views and time in different fields, and some repeat them. [channelName] is the channel's name when it's known.
 */
internal fun youtubeCardInfo(
    author: String?,
    meta: String?,
    postTime: String?,
    channelName: String? = null,
): YouTubeCardInfo {
    val authorParts = youtubeInfoSegments(author.orEmpty()).dropWhile { it.startsWith("@") }
    // A name can hold a separator itself ("Sky Sports | Boxing"), so it goes on until a handle, count or time.
    val nameParts = authorParts.take(1) + authorParts.drop(1).takeWhile { part ->
        !part.startsWith("@") && !looksLikeYouTubeTime(part) && part.none { it.isDigit() }
    }
    val channel = channelName?.cleanYouTubeText()?.takeIf { it.isNotBlank() }
        ?: if (nameParts.size == authorParts.size) author.orEmpty().cleanYouTubeText().takeIf { nameParts.isNotEmpty() }.orEmpty()
        else nameParts.joinToString(" · ")
    val names = (nameParts + nameParts.joinToString("") + channel).map(::youtubeInfoKey).toSet()
    fun parts(text: String?) = youtubeInfoSegments(text.orEmpty())
        .filter { !it.startsWith("@") && (youtubeInfoKey(it).isEmpty() || youtubeInfoKey(it) !in names) }
    val details = authorParts.drop(nameParts.size).filter { !it.startsWith("@") && youtubeInfoKey(it) !in names } + parts(meta)
    // Some feeds leave the upload time out of the second line; the post time still has it.
    val hasTime = details.any(::looksLikeYouTubeTime) || details.count { part -> part.any { it.isDigit() } } > 1
    val extra = if (hasTime) emptyList() else parts(postTime).filter { part -> looksLikeYouTubeTime(part) || part.any { it.isDigit() } }
    return YouTubeCardInfo(channel, (details + extra).distinctBy { youtubeInfoKey(it).ifEmpty { it } }.joinToString(" · "))
}
