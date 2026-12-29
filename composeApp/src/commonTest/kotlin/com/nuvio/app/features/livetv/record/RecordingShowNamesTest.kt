package com.nuvio.app.features.livetv.record

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RecordingShowNamesTest {
    @Test fun titlesThatOpenWithAnEpisodeNumberAreEpisodes() {
        for (title in listOf("S4.E26 · The Maid", "S04E26 - The Maid", "4x26 The Maid", "New: S1 E2 Pilot")) assertTrue(RecordingShowNames.isEpisodeTitle(title), title)
        for (title in listOf("The Maid", "24", "Star Trek: Voyager S4 E2", "S.W.A.T.")) assertFalse(RecordingShowNames.isEpisodeTitle(title), title)
    }

    @Test fun aChannelIsNamedAfterItsShow() {
        assertTrue(RecordingShowNames.is247("US: 24/7 South Park HD"))
        assertFalse(RecordingShowNames.is247("CNN"))
        assertEquals("South Park", RecordingShowNames.showOf("US: 24/7 South Park HD"))
        assertEquals("My Wife and Kids", RecordingShowNames.showOf("24/7: My Wife and Kids"))
    }
}
