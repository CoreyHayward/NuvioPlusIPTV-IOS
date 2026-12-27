package com.nuvio.app.features.livetv.ui

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IosNuTubeParityTest {
    @Test
    fun pastedLinksAndIdsAreRecognizedWithoutAnAccount() {
        val id = "AbCdef123_-"
        assertEquals(id, IosVideoLibrary.clipFromInput(id)?.id)
        assertEquals(id, IosVideoLibrary.clipFromInput("https://youtu.be/$id")?.id)
        assertEquals(id, IosVideoLibrary.clipFromInput("https://www.youtube.com/watch?v=$id")?.id)
        assertTrue(IosVideoLibrary.clipFromInput("https://www.youtube.com/shorts/$id")!!.isShort)
        assertTrue(IosVideoLibrary.clipFromInput("https://youtube.com/live/$id")!!.isLive)
        assertNull(IosVideoLibrary.clipFromInput("https://youtube.com.evil.invalid/watch?v=$id"))
        assertNull(IosVideoLibrary.clipFromInput("https://guest@youtube.com/watch?v=$id"))
        assertNull(IosVideoLibrary.clipFromInput("ordinary search query"))
    }

    @Test
    fun continuationUsesTheOriginalEndpointRegardlessOfFilter() {
        assertEquals("search", iosYouTubeContinuationEndpoint(true))
        assertEquals("browse", iosYouTubeContinuationEndpoint(false))
    }

    @Test
    fun parseOnlyExplicitChapterRenderersAndSortTheirStartTimes() {
        val api = IosYouTubeApi(IosYouTubeAccounts(0, "nutube"))
        val fixture = Json.parseToJsonElement("""
            {
              "items": [
                {"chapterRenderer":{"title":{"simpleText":"Second"},"timeRangeStartMillis": "20000"}},
                {"commentRenderer":{"contentText":{"simpleText":"10:20 shouldn't be a chapter"},"startTimeSeconds": "620"}},
                {"macroMarkersListItemRenderer":{"title":{"simpleText":"First"},"onTap":{"watchEndpoint":{"startTimeSeconds":0}}}},
                {"chapterRenderer":{"title":{"simpleText":"Duplicate"},"timeRangeStartMillis": "20000"}}
              ]
            }
        """.trimIndent())
        val chapters = api.parseChapters(fixture)
        assertEquals(listOf(0L, 20_000L), chapters.map { it.startMs })
        assertEquals(listOf("First", "Second"), chapters.map { it.title })
    }

    @Test
    fun downloadRefusalReportsUsefulReasonsWithoutRepeatingUntrustedPayload() {
        assertNull(iosYouTubeRefusalMessage("OK", "", false))
        val refused = iosYouTubeRefusalMessage("UNPLAYABLE", "Video unavailable in your country", false)!!
        assertTrue(refused.contains("region"))
        val privateVideo = iosYouTubeRefusalMessage("UNPLAYABLE", "Video is private", true)!!
        assertTrue(privateVideo.contains("private"))
        val unknown = iosYouTubeRefusalMessage("UNPLAYABLE", "https://example.invalid/secret", false)!!
        assertFalse(unknown.contains("secret"))
        assertFalse(unknown.contains("https://"))
    }
}
