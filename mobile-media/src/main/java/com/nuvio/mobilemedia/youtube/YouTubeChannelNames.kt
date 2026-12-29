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
