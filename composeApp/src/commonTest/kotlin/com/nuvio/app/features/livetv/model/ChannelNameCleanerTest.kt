package com.nuvio.app.features.livetv.model

import kotlin.test.Test
import kotlin.test.assertEquals

class ChannelNameCleanerTest {
    @Test
    fun cleanupWorksOnNativeAndKeepsRealNames() {
        val cases = listOf(
            "UK: Sky Sports" to "Sky Sports",
            "nl:ESPN" to "ESPN",
            "|UK| Sky Sports" to "Sky Sports",
            "[FR] Canal+" to "Canal+",
            "【NL】 - ESPN" to "ESPN",
            "★ DE ★ Sky" to "Sky",
            "Netherlands | Ziggo" to "Ziggo",
            "United Kingdom: BBC One" to "BBC One",
            "ESPN (US)" to "ESPN",
            "Sky Sports | UK" to "Sky Sports",
            "ESPN US HD" to "ESPN HD",
            "ESPN (NL) FHD" to "ESPN FHD",
            "ESPN | NL FHD 50FPS" to "ESPN FHD 50FPS",
            "ESPN NL" to "ESPN",
            "US Open" to "US Open",
            "Italia 1" to "Italia 1",
            "France 24" to "France 24",
            "Canal+ Info" to "Canal+ Info",
            "Discovery" to "Discovery",
            "Sky Sports News" to "Sky Sports News",
            "US-Open" to "US-Open",
            "in: the news" to "in: the news",
            "ESPN (in)" to "ESPN (in)",
            "IN: ESPN" to "ESPN",
            "ESPN (IN)" to "ESPN",
            "UK" to "UK",
            "NL: A" to "NL: A",
            "[UK] NL: ESPN" to "ESPN",
            "[UK] Équidia" to "Équidia"
        )
        cases.forEach { (input, expected) ->
            val actual = ChannelNameCleaner.clean(input)
            assertEquals(expected, actual, input)
        }
    }
}
