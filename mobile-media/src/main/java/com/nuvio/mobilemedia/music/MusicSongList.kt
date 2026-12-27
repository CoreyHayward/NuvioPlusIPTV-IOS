/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.mobilemedia.music

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private val perProfile = Regex("""music_song_files_p([0-9]+)\.json""")
private val lock = Any()

/**
 * The list of songs saved as files: one for every profile, like films and shows. Earlier versions
 * kept a list per profile; those are merged in the first time they're seen.
 */
internal fun songListFile(filesDir: File): File = synchronized(lock) {
    val shared = File(filesDir, "music_song_files.json")
    val old = filesDir.listFiles().orEmpty()
        .mapNotNull { file -> perProfile.matchEntire(file.name)?.let { it.groupValues[1].toInt() to file } }
        .sortedBy { it.first }.map { it.second }
    if (old.isNotEmpty()) runCatching {
        val lists = (listOf(shared) + old).filter { it.isFile }.map { it.readText() }
        val temp = File(filesDir, shared.name + ".tmp")
        temp.writeText(mergeSongLists(lists))
        if (!temp.renameTo(shared)) { shared.delete(); check(temp.renameTo(shared)) }
        old.forEach { it.delete() }
    }
    shared
}

/**
 * Joins saved song lists: a song saved twice is listed once (a finished copy wins, else the first),
 * and albums and playlists with the same id become one. Song files are left where they are.
 */
internal fun mergeSongLists(lists: List<String>): String {
    val songs = LinkedHashMap<String, JsonObject>()
    val folders = LinkedHashMap<String, MusicFolder>()
    fun JsonElement?.text() = (this as? JsonPrimitive)?.content
    for (list in lists) {
        // One unreadable list doesn't stop the others.
        val entries = runCatching { Json.parseToJsonElement(list) as JsonArray }.getOrNull() ?: continue
        for (entry in entries.filterIsInstance<JsonObject>()) {
            val id = (entry["song"] as? JsonObject)?.get("videoId").text()
            if (id == null) {
                for (folder in decodeFolders(entry["folders"].text().orEmpty())) {
                    val known = folders[folder.id]
                    folders[folder.id] = known?.copy(ids = (known.ids + folder.ids).distinct()) ?: folder
                }
                continue
            }
            val known = songs[id]
            if (known == null || (known["status"].text() != "COMPLETE" && entry["status"].text() == "COMPLETE")) {
                songs[id] = entry
            }
        }
    }
    val all = songs.values.toMutableList()
    if (folders.isNotEmpty()) all.add(JsonObject(mapOf("folders" to JsonPrimitive(encodeFolders(folders.values.toList())))))
    return JsonArray(all).toString()
}
