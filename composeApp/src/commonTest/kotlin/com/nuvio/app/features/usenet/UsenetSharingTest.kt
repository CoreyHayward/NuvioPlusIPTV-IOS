package com.nuvio.app.features.usenet

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class UsenetSharingTest {
    private fun provider(id: String, host: String = "$id.test") =
        UsenetProvider(id = id, name = id, host = host, username = "user", password = "secret")

    private fun indexer(id: String) = UsenetIndexer(id = id, name = id, apiUrl = "https://$id.test/api", apiKey = "key")

    private fun setup(vararg names: String) =
        UsenetSourceConfiguration(enabled = true, providers = names.map { provider("p$it") }, indexers = names.map { indexer("i$it") })

    private fun shared(value: UsenetSourceConfiguration) =
        assertIs<UsenetSharing.Step.Give>(UsenetSharing.settle(value, null, null)).shared

    @Test fun nothingToShareYet() {
        assertEquals(UsenetSharing.Step.Leave, UsenetSharing.settle(UsenetSourceConfiguration(), null, null))
        assertEquals(UsenetSharing.Step.Leave, UsenetSharing.settle(null, null, null))
    }

    @Test fun aNewPhoneTakesTheTvsLogins() {
        val tv = setup("tv")
        assertEquals(UsenetSharing.Step.Take(tv), UsenetSharing.settle(UsenetSourceConfiguration(), shared(tv), null))
        assertEquals(UsenetSharing.Step.Take(tv), UsenetSharing.settle(null, shared(tv), null))
        assertEquals(UsenetSharing.Step.Agree, UsenetSharing.settle(tv, shared(tv), null))
    }

    @Test fun loginsOnBothSidesAreCombinedTheFirstTime() {
        val step = assertIs<UsenetSharing.Step.Give>(UsenetSharing.settle(setup("phone"), shared(setup("tv")), null))
        assertEquals(listOf("ptv", "pphone"), step.sources.providers.map { it.id })
        assertEquals(listOf("itv", "iphone"), step.sources.indexers.map { it.id })
        assertEquals(UsenetSharing.Step.Agree, UsenetSharing.settle(step.sources, step.shared, true))
    }

    @Test fun theSameAccountTypedTwiceIsListedOnce() {
        val tv = UsenetSourceConfiguration(providers = listOf(provider("a", "News.Test")))
        val phone = UsenetSourceConfiguration(providers = listOf(provider("b", "news.test")))
        assertEquals(shared(tv), UsenetSharing.combine(shared(tv), shared(phone)))
    }

    @Test fun afterwardsTheNewerSideWinsAndRemovalsStick() {
        val both = setup("tv", "phone")
        val raw = shared(both)
        val removedHere = setup("tv")
        assertEquals(removedHere, assertIs<UsenetSharing.Step.Give>(UsenetSharing.settle(removedHere, raw, true)).sources)
        assertEquals(UsenetSharing.Step.Take(both), UsenetSharing.settle(removedHere, raw, false))
        val emptied = UsenetSourceConfiguration()
        assertEquals(emptied, assertIs<UsenetSharing.Step.Give>(UsenetSharing.settle(emptied, raw, true)).sources)
    }

    @Test fun whatOnlyTheTvKnowsIsKept() {
        val raw = shared(setup("tv")).replaceFirst("{", """{"tvOnly":5,""").replace("\"id\":\"itv\"", "\"id\":\"itv\",\"tvCategories\":\"5040\"")
        val edited = setup("tv").copy(maxResults = 100)
        val out = assertIs<UsenetSharing.Step.Give>(UsenetSharing.settle(edited, raw, true)).shared
        assertTrue("\"tvOnly\":5" in out && "\"tvCategories\":\"5040\"" in out && "\"maxResults\":100" in out)
    }

    @Test fun anUnreadableEntryIsNeverReplaced() {
        assertEquals(UsenetSharing.Step.Leave, UsenetSharing.settle(setup("phone"), "{\"sort\":\"FROM_THE_FUTURE\"}", null))
        assertEquals("not json", UsenetSharing.combine("not json", shared(setup("a"))))
    }

    @Test fun tooManyLoginsTogetherKeepTheSavedOnes() {
        val tv = shared(setup(*Array(15) { "t$it" }))
        assertEquals(tv, UsenetSharing.combine(tv, shared(setup(*Array(15) { "p$it" }))))
        assertFalse("pp1\"" in tv)
    }
}
