package com.nuvio.app.features.livetv.ui.sports

import com.nuvio.app.features.livetv.sports.GameState
import com.nuvio.app.features.livetv.sports.SportsEvent
import com.nuvio.app.features.livetv.sports.Standing
import kotlin.test.Test
import kotlin.test.assertEquals

class SportsCardStylesTest {
    private fun event(title: String, bouts: List<String> = emptyList(), state: GameState = GameState.PRE) = SportsEvent(
        id = "e", leagueId = "mma/ufc", startMs = 0L, hasTime = true, state = state, title = title, subtitle = null, status = null,
        away = null, home = null, standings = bouts.map { Standing("", it, null) },
    )

    @Test fun aDesignNobodyPickedIsSplit() {
        for (saved in listOf(null, "", "gradient", "ghost", "studio", "split")) assertEquals(SportsCardStyle.SPLIT, SportsCardStyle.of(saved))
        for (style in SportsCardStyle.entries) assertEquals(style, SportsCardStyle.of(style.id))
    }

    @Test fun aFightCardNamesTheFighters() {
        assertEquals("Silva vs. Reyes" to "UFC 330", fightWords(event("UFC 330: Silva vs. Reyes"), null, false))
        assertEquals("Boxing" to null, fightWords(event("Boxing"), "Main card", false))
    }

    @Test fun hiddenScoresDoNotTellWhoWonTheFight() {
        val one = event("Fight Night", listOf("Reyes def. Silva"), GameState.POST)
        val other = event("Fight Night", listOf("Silva def. Reyes"), GameState.POST)
        assertEquals(fightWords(one, null, true), fightWords(other, null, true))
    }
}
