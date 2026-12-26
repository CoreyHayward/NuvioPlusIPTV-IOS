package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.data.XmltvParser
import kotlin.test.Test
import kotlin.test.assertEquals

class XmltvOffsetAndEpisodeTest {
    private fun show(start: String, extra: String = "") = XmltvParser.parse(
        sequenceOf("<tv><programme channel=\"one\" start=\"$start\" stop=\"20261108230000 +0000\"><title>A</title>$extra</programme></tv>"),
        Long.MIN_VALUE, Long.MAX_VALUE,
    ) { null }.programs.getValue("one").single()

    @Test
    fun anOffsetWrittenWithAColonKeepsItsMinutes() {
        assertEquals(show("20261108120000 +0530").startMs, show("20261108120000 +05:30").startMs)
        assertEquals(show("20261108063000 +0000").startMs, show("20261108120000 +05:30").startMs)
    }

    @Test
    fun anIdGivenAsTheOnScreenNumberDoesNotWipeTheEpisode() {
        val numbers = "<episode-num system=\"xmltv_ns\">1.4.</episode-num><episode-num system=\"onscreen\">609178259</episode-num>"
        assertEquals("S2 E5", show("20261108120000 +0000", numbers).episode)
    }
}
