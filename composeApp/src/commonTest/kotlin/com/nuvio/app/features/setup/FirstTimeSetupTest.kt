package com.nuvio.app.features.setup

import kotlin.test.Test
import kotlin.test.assertEquals

class FirstTimeSetupTest {
    @Test
    fun `the add-ons every account starts with do not count as a setup`() {
        val starters = listOf("https://v3-cinemeta.strem.io/manifest.json", "https://opensubtitles-v3.strem.io/manifest.json")
        assertEquals(emptyList(), addedAddons(starters))
        assertEquals(listOf("https://example.com/manifest.json"), addedAddons(starters + "https://example.com/manifest.json"))
    }
}
