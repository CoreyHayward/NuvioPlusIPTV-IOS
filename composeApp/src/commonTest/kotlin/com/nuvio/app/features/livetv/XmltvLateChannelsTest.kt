package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.data.XmltvParser
import kotlin.test.Test
import kotlin.test.assertEquals

class XmltvLateChannelsTest {
    private val hour = 3_600_000L

    @Test fun keepsAChannelListedAfterTheFirstShow() {
        val xml = """<tv><channel id="a"><display-name>A</display-name></channel>
            <programme channel="a" start="20260101100000 +0000" stop="20260101110000 +0000"><title>One</title></programme>
            <channel id="b"><display-name>B</display-name></channel>
            <programme channel="b" start="20260101100000 +0000" stop="20260101110000 +0000"><title>Two</title></programme></tv>"""
        val result = XmltvParser.parse(xml, 0L, Long.MAX_VALUE, selectLater = { it.id == "b" }) { setOf("a") }
        assertEquals("Two", result.programs["b"]?.single()?.title)
    }

    @Test fun aShowWithoutAnEndRunsUntilTheNextOne() {
        val xml = """<tv><channel id="a"/>
            <programme channel="a" start="20260101100000 +0000"><title>One</title></programme>
            <programme channel="a" start="20260101113000 +0000"><title>Two</title></programme></tv>"""
        val shows = XmltvParser.parse(xml, 0L, Long.MAX_VALUE) { null }.programs.getValue("a")
        assertEquals(listOf("One", "Two"), shows.map { it.title })
        assertEquals(shows[1].startMs, shows[0].stopMs)
        // Nothing follows the last one: an hour.
        assertEquals(hour, shows[1].stopMs - shows[1].startMs)
    }
}
