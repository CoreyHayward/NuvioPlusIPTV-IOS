package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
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

    @Test fun aBasketballLeagueFollowedWholeOnlySendsFinalScores() {
        val nba = SportsCatalog.league("basketball/nba")!!
        val nfl = SportsCatalog.league("football/nfl")!!
        val whole = SportsFollows(pins = listOf(nba.id, nfl.id))
        assertTrue(whole.alertsFor(nba.id, "1"))
        assertFalse(whole.everyScoreAlertsFor(nba, "1"))
        assertTrue(whole.everyScoreAlertsFor(nfl, "1"))
        val team = whole.copy(teams = listOf(FollowedTeam(nba.id, "1", "Team", "TM", null, null)))
        assertTrue(team.everyScoreAlertsFor(nba, "1"))
        assertFalse(team.everyScoreAlertsFor(nba, "2"))
    }

    @Test fun onlyHighScoringSportsAreFinalScoresOnly() {
        assertEquals(
            setOf(Sport.BASKETBALL, Sport.HANDBALL, Sport.NETBALL, Sport.AUSSIE_RULES),
            Sport.entries.filter { it.leagueAlertsFinalOnly }.toSet()
        )
    }
}
