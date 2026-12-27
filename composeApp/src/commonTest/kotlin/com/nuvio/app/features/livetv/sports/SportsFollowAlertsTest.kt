package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SportsFollowAlertsTest {
    @Test fun followingEveryGameOfALeagueCoversAnyTeamAfterAReload() {
        // Follow every game pins the league; an old "leagues" entry is turned into a pin when read.
        for (saved in listOf(SportsFollows(pins = listOf("football/nfl")), SportsFollows(leagues = setOf("football/nfl")))) {
            val follows = SportsFollows.fromJson(saved.toJson())
            assertTrue(follows.alertsFor("football/nfl", "1"))
            assertTrue(follows.alertsFor("football/nfl", "2"))
            assertFalse(follows.alertsFor("basketball/nba", "1"))
        }
        assertFalse(SportsFollows().alertsFor("football/nfl", "1"))
    }
}
