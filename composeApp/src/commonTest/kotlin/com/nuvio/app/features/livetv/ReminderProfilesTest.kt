package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.data.LiveTvPreferencesStore
import com.nuvio.app.features.livetv.model.Reminder
import kotlin.test.Test
import kotlin.test.assertEquals

class ReminderProfilesTest {
    private val start = 1_900_000_000_000L
    private val first = Reminder("pl|a|A", "A", "Show A", start)
    private val second = Reminder("pl|b|B", "B", "Show B", start + 60_000L)

    private val store = LiveTvPreferencesStore().apply { installPersistence(load = { null }, save = {}) }

    @Test
    fun aReminderSetOnAnotherProfileIsStillFound() {
        store.onProfileChanged(2)
        store.addReminder(second)
        store.onProfileChanged(1)
        store.addReminder(first)

        assertEquals(listOf(first, second), store.allReminders())
        assertEquals(listOf(first), store.currentUserState().reminders)
    }

    @Test
    fun oneThatHasRungGoesFromEveryProfile() {
        store.addReminder(first)
        store.onProfileChanged(2)
        store.addReminder(first)
        store.addReminder(second)

        store.removeReminderEverywhere(first.channelKey, first.startMs)

        assertEquals(listOf(second), store.allReminders())
    }

    @Test
    fun aDeletedProfilesRemindersGoWithIt() {
        store.onProfileChanged(2)
        store.addReminder(second)
        store.onProfileChanged(1)

        store.forgetProfileReminders(2) { it }

        assertEquals(emptyList(), store.allReminders())
    }
}
