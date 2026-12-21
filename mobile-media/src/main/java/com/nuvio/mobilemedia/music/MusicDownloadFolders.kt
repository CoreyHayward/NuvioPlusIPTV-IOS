/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.mobilemedia.music

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** One audio file can belong to several offline playlists without losing its album tags. */
@Serializable
internal data class MusicFolder(
    val id: String,
    val title: String,
    val album: Boolean = false,
    val directory: String = "",
    val ids: List<String> = emptyList()
)

internal fun musicFolder(id: String, name: String, album: Boolean = false): MusicFolder? {
    val key = id.removePrefix("account:playlist:").removePrefix("VL")
    if (key.isBlank() || name.isBlank()) return null
    return MusicFolder(key, name.trim(), album || key.startsWith("MPREb") || key.startsWith("OLAK5uy"))
}

private val invalidPath = Regex("""[\\/:*?"<>|\p{Cc}]""")
internal fun safeMusicDirectory(title: String): String {
    val clean = title.replace(invalidPath, " ").trim { it.isWhitespace() || it == '.' }
    val short = clean.take(72).trimEnd { it.isWhitespace() || it == '.' || it.isHighSurrogate() }
    return when {
        short.isBlank() -> "Music"
        short.substringBefore('.').matches(Regex("(?i)CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]")) -> "_$short"
        else -> short
    }
}

internal fun List<MusicFolder>.saveFolder(folder: MusicFolder, ids: List<String>): List<MusicFolder> {
    val tracks = ids.filter(String::isNotBlank).distinct()
    if (tracks.isEmpty()) return this
    val old = firstOrNull { it.id == folder.id }
    val base = safeMusicDirectory(folder.title)
    var directory = old?.directory ?: base
    var suffix = 2
    while (any { it.id != folder.id && it.directory.equals(directory, ignoreCase = true) }) {
        directory = base.take(60).trimEnd { it.isWhitespace() || it.isHighSurrogate() } + " (" + suffix++ + ")"
    }
    val saved = folder.copy(directory = directory, ids = tracks)
    return if (old == null) this + saved else map { if (it.id == folder.id) saved else it }
}

internal fun List<MusicFolder>.withoutTracks(ids: Set<String>) = mapNotNull { folder ->
    val kept = folder.ids.filterNot { it in ids }
    if (kept.isEmpty()) null else folder.copy(ids = kept)
}

internal fun List<MusicFolder>.byTrack(): Map<String, MusicFolder> = buildMap {
    for (folder in this@byTrack) for (id in folder.ids) putIfAbsent(id, folder)
}

internal fun encodeFolders(folders: List<MusicFolder>) = Json.encodeToString(folders)
internal fun decodeFolders(data: String): List<MusicFolder> = if (data.isBlank()) emptyList() else runCatching {
    Json.decodeFromString<List<MusicFolder>>(data).filter {
        it.id.isNotBlank() && it.directory == safeMusicDirectory(it.directory)
    }
}.getOrDefault(emptyList())
