package com.nuvio.app.features.livetv.calendar

import kotlin.test.Test
import kotlin.test.assertEquals

class CalendarAiringListTest {
    private fun show(id: String) = CalendarEntry(
        key = "today|$id", kind = CalendarKind.EPISODE, contentId = id, type = "series",
        title = id, poster = null, background = null, dayMs = 0, airMs = null,
    )

    @Test fun aHiddenShowLeavesAiringTodayAtOnceAndComesBackWhenUnhidden() {
        val loaded = listOf(show("tt1"), show("tvmaze:2"))
        assertEquals(listOf("tt1"), airingNotHidden(loaded, listOf(CalendarHidden("tvmaze:2", "Two"))).map { it.contentId })
        assertEquals(listOf("tt1", "tvmaze:2"), airingNotHidden(loaded, emptyList()).map { it.contentId })
    }
}
