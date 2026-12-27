package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.sports.SportsSettings
import com.nuvio.app.features.livetv.sports.editSportsSettingsJson
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PhoneSportsSwitchesTest {
    @Test
    fun thePhoneFollowsTheSharedSwitchesUntilItHasItsOwn() {
        val old = SportsSettings.fromJson("""{"goalPopups":false,"scoreOnInfoBar":false,"autoSwitch":true}""")
        assertFalse(old.goalsWhileWatching)
        assertFalse(old.scoresOnChannels)
        assertTrue(old.reminderPlaysGame)
    }

    @Test
    fun changingThePhonesSwitchLeavesTheTvsAlone() {
        val raw = editSportsSettingsJson("""{"goalPopups":true,"scoreOnInfoBar":true,"autoSwitch":false}""") {
            it.copy(phoneGoalPopups = false, phoneChannelScores = false, phoneReminderPlays = true)
        }
        val saved = SportsSettings.fromJson(raw)
        assertTrue(saved.goalPopups)
        assertTrue(saved.scoreOnInfoBar)
        assertFalse(saved.autoSwitch)
        assertFalse(saved.goalsWhileWatching)
        assertFalse(saved.scoresOnChannels)
        assertTrue(saved.reminderPlaysGame)
    }
}
