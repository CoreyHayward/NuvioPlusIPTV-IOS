package com.nuvio.app.features.livetv.sync

import kotlin.test.Test
import kotlin.test.assertEquals

class SyncAccountMemoryTest {
    private var last: String? = null
    private var copyOf: String? = null
    private val on = mutableSetOf<String>()
    private val accounts = SyncAccountMemory({ last }, { copyOf }, { last = it }, { on -= it })

    /** Signs in, then answers the question (if any) by turning sync on. */
    private fun signInWithSyncOn(uid: String) {
        accounts.signedIn(uid)
        on += uid
    }

    @Test
    fun aThenBThenAAsksAAgain() {
        signInWithSyncOn("a")
        signInWithSyncOn("b")
        accounts.signedIn("a")
        assertEquals(setOf("b"), on)
    }

    @Test
    fun bWhoHadSyncOnBeforeIsAskedAgainToo() {
        on += "b"
        signInWithSyncOn("a")
        accounts.signedIn("b")
        assertEquals(setOf("a"), on)
    }

    @Test
    fun theSameAccountBackAgainCarriesOn() {
        signInWithSyncOn("a")
        accounts.signedIn("a")
        assertEquals(setOf("a"), on)
    }

    @Test
    fun aGuestInBetweenMeansAskingAgain() {
        signInWithSyncOn("a")
        accounts.usedWithoutAccount()
        accounts.signedIn("a")
        assertEquals(emptySet(), on)
    }

    @Test
    fun aGuestBeforeAnyAccountChangesNothing() {
        on += "a"
        accounts.usedWithoutAccount()
        accounts.signedIn("a")
        assertEquals(setOf("a"), on)
    }
}
