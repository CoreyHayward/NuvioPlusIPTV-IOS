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
            assertTrue(follows.alertsFor("football/nfl", "1", leagues = true))
            assertTrue(follows.alertsFor("football/nfl", "2", leagues = true))
            assertFalse(follows.alertsFor("basketball/nba", "1", leagues = true))
        }
        assertFalse(SportsFollows().alertsFor("football/nfl", "1", leagues = true))
    }

    @Test fun aFollowedLeagueIsQuietUntilItsAlertsAreTurnedOn() {
        val epl = SportsCatalog.league("soccer/eng.1")!!
        val follows = SportsFollows(pins = listOf(epl.id), teams = listOf(FollowedTeam(epl.id, "1", "Team", "TM", null, null)))
        assertTrue(follows.alertsFor(epl.id, "1", leagues = false))
        assertTrue(follows.everyScoreAlertsFor(epl, "1", leagues = false))
        assertFalse(follows.alertsFor(epl.id, "2", leagues = false))
        assertFalse(follows.everyScoreAlertsFor(epl, "2", leagues = false))
        assertTrue(follows.everyScoreAlertsFor(epl, "2", leagues = true))
        assertFalse(SportsSettings().leagueAlerts)
        assertFalse(SportsSettings.fromJson("{\"scoringAlerts\":true}").leagueAlerts)
        assertTrue(SportsSettings.fromJson(SportsSettings(leagueAlerts = true).toJson()).leagueAlerts)
    }

    @Test fun aBasketballLeagueFollowedWholeOnlySendsFinalScores() {
        val nba = SportsCatalog.league("basketball/nba")!!
        val nfl = SportsCatalog.league("football/nfl")!!
        val whole = SportsFollows(pins = listOf(nba.id, nfl.id))
        assertTrue(whole.alertsFor(nba.id, "1", leagues = true))
        assertFalse(whole.everyScoreAlertsFor(nba, "1", leagues = true))
        assertTrue(whole.everyScoreAlertsFor(nfl, "1", leagues = true))
        val team = whole.copy(teams = listOf(FollowedTeam(nba.id, "1", "Team", "TM", null, null)))
        assertTrue(team.everyScoreAlertsFor(nba, "1", leagues = true))
        assertFalse(team.everyScoreAlertsFor(nba, "2", leagues = true))
    }

    @Test fun onlyHighScoringSportsAreFinalScoresOnly() {
        assertEquals(
            setOf(Sport.BASKETBALL, Sport.HANDBALL, Sport.NETBALL, Sport.AUSSIE_RULES),
            Sport.entries.filter { it.leagueAlertsFinalOnly }.toSet()
        )
    }
}
