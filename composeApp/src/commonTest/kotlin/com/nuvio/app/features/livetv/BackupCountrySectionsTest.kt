package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.model.BackupSection
import com.nuvio.app.features.livetv.model.LiveChannel
import com.nuvio.app.features.livetv.ui.backupsByCountry
import kotlin.test.Test
import kotlin.test.assertEquals

class BackupCountrySectionsTest {
    private fun feed(key: String) = LiveChannel(key, "p", "P", key, null, null, null, "p/g", "G", 1, "https://example.test/$key")
    private fun one(list: List<LiveChannel>) =
        if (list.isEmpty()) emptyList() else listOf(BackupSection("s", "Playlist", false, list))
    private val name: (String) -> String = { it.ifEmpty { "unknown" } }

    @Test
    fun oneCountryHasNoHeading() {
        val copies = listOf(feed("a"), feed("b"))
        val sections = backupsByCountry(copies, copies, mapOf("a" to "ca", "b" to "ca"), "ca", name, ::one)
        assertEquals(listOf("" to copies), sections.map { it.title to it.channels })
    }

    @Test
    fun otherCountriesFollowThePlayingChannelsOwn() {
        val (a, b, c) = listOf("a", "b", "c").map(::feed)
        val sections = backupsByCountry(listOf(a, b, c), listOf(a, b, c), mapOf("a" to "ca", "b" to "us"), "ca", name, ::one)
        assertEquals(listOf("ca" to listOf(a), "us" to listOf(b), "unknown" to listOf(c)), sections.map { it.title to it.channels })
    }

    @Test
    fun aListOfOnlyOtherCountriesStillNamesThem() {
        val copies = listOf(feed("a"))
        val sections = backupsByCountry(copies, copies, mapOf("a" to "us"), "ca", name, ::one)
        assertEquals(listOf("us" to copies), sections.map { it.title to it.channels })
    }
}
