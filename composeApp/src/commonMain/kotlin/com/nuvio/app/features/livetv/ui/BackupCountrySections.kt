package com.nuvio.app.features.livetv.ui

import com.nuvio.app.features.livetv.model.BackupSection
import com.nuvio.app.features.livetv.model.LiveChannel

/**
 * Headings for the player's Backups list. With every copy from the playing channel's country
 * ([own]) and headings that differ: the ones [organize] gives. Copies from other countries, or
 * headings that read the same (playlists sharing a name): one heading per country, [own] first,
 * then in the order the copies came. [all] is [copies] with any game channels.
 */
internal fun backupsByCountry(
    all: List<LiveChannel>,
    copies: List<LiveChannel>,
    countries: Map<String, String>,
    own: String,
    countryName: (String) -> String,
    organize: (List<LiveChannel>) -> List<BackupSection>,
): List<BackupSection> {
    fun countryOf(channel: LiveChannel) = countries[channel.key].orEmpty()
    val abroad = copies.filter { countryOf(it) != own }
    val abroadKeys = abroad.mapTo(HashSet()) { it.key }
    val home = all.filter { it.key !in abroadKeys }
    val sections = organize(home)
    val repeated = sections.distinctBy { it.title }.size < sections.size
    if (abroad.isEmpty() && sections.size >= 2 && !repeated) return sections
    // One country and nothing to tell apart: no heading at all.
    val title = if (abroad.isEmpty() && (!repeated || own.isEmpty())) "" else countryName(own)
    val inOrder = sections.flatMap { it.channels }.ifEmpty { home }
    val first = if (inOrder.isEmpty()) emptyList() else listOf(BackupSection("all", title, false, inOrder))
    return first + abroad.groupBy(::countryOf).map { (code, list) ->
        BackupSection("c:$code", countryName(code), false, organize(list).flatMap { it.channels }.ifEmpty { list })
    }
}
