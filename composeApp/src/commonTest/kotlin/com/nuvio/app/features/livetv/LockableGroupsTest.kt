package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.model.ChannelGroup
import com.nuvio.app.features.livetv.model.CustomGroup
import com.nuvio.app.features.livetv.model.LiveChannel
import com.nuvio.app.features.livetv.model.LiveUserState
import com.nuvio.app.features.livetv.ui.lockableGroups
import kotlin.test.Test
import kotlin.test.assertEquals

class LockableGroupsTest {
    private val news = LiveChannel("news", "pl", "Playlist", "News One", null, null, null, "g-news", "News", 1, "http://h/news.ts")
    private val film = LiveChannel("film", "pl", "Playlist", "Film One", null, null, null, "g-film", "Films", 2, "http://h/film.ts")
    private val listed = listOf(
        ChannelGroup(ChannelGroup.FAVORITES, "Favorites", 1, special = true),
        ChannelGroup("g-news", "News", 1),
    )

    @Test fun aLockedGroupWithNothingShowingStaysInTheList() {
        val user = LiveUserState(lockedGroups = setOf("g-film", "custom:mine"), customGroups = listOf(CustomGroup("custom:mine", "Mine")))
        val ids = lockableGroups(listed, listOf(news, film), user).map { it.id to it.title }
        assertEquals(listOf("g-news" to "News", "g-film" to "Films", "custom:mine" to "Mine"), ids)
    }

    @Test fun unlockedOrGoneGroupsAreNotAdded() {
        val user = LiveUserState(lockedGroups = setOf("g-gone"))
        assertEquals(listOf("g-news"), lockableGroups(listed, listOf(news, film), user).map { it.id })
    }
}
