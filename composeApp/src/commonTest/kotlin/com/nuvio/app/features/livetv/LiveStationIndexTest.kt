package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.model.ChannelPlacement
import com.nuvio.app.features.livetv.model.LiveChannel
import com.nuvio.app.features.livetv.model.LiveStationIndex
import com.nuvio.app.features.livetv.model.LiveTvSettings
import com.nuvio.app.features.livetv.ui.GuideStations
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LiveStationIndexTest {
    private fun feed(key: String, name: String, id: String? = "ESPN.us", source: String = key, group: String = "US| Sports") =
        LiveChannel(key, source, source, name, id, null, null, source, group, 1, "https://example.test/$key")

    @Test
    fun espnProviderAliasesShareAGuideRowAndBackupMembership() {
        val raw = listOf(
            feed("dream-sling", "US| ESPN 1 HD (S)", "1861102", "Dream", "|US| ✪ SLING SPORTS"),
            feed("strong-hd", "US: ESPN HD", source = "Strong"),
            feed("trex-25", "US| ESPN ᴴᴰ ²⁵ᶠᵖˢ", source = "Trex"),
            feed("trex-60", "US| ESPN ᴴᴰ ⁶⁰ᶠᵖˢ", source = "Trex"),
            feed("trex-hd", "US| ESPN HD", source = "Trex"),
            feed("strong-usa", "US: ESPN USA HD", source = "Strong"),
            feed("strong-att", "AT&T: ESPN ᴿᴬᵂ", "2163095", "Strong", "US| AT&T ᴿᴬᵂ ⁶⁰ᶠᵖˢ"),
            feed("dream-usa", "|US| ESPN USA", source = "Dream"),
            feed("dino", "SP - ESPN 1 HD", source = "Dino", group = "|NA| USA SPORTS"),
            feed("cloud", "US: ESPN ᴴᴰ", source = "Cloud"),
        )
        val display = raw.map { it.copy(name = "Custom label " + it.key) }
        val byKey = display.associateBy { it.key }
        val keys = byKey.keys
        val stations = LiveStationIndex.build(raw)
        assertEquals(keys, stations.copiesFor("trex-hd").toSet())

        val order = linkedMapOf("Trex" to "Trex", "Strong" to "Strong", "Dream" to "Dream", "Dino" to "Dino", "Cloud" to "Cloud")
        val guide = GuideStations.build(display, raw, LiveTvSettings(), order)
        val all = guide.rows(display, keys)
        assertEquals(1, all.size)
        assertEquals("Trex", all.single().sourceId)
        assertEquals(keys - all.single().key, stations.copiesFor(all.single().key).toSet() - all.single().key)

        val strong = display.filter { it.sourceId == "Strong" }
        assertEquals("Strong", guide.rows(strong, keys).single().sourceId)
        val hiddenCopy = display.first()
        assertEquals(
            listOf(hiddenCopy, all.single()),
            guide.rows(display, keys - hiddenCopy.key),
        )
    }

    @Test
    fun otherNetworksAndAmbiguousFeedsRemainDistinct() {
        val main = feed("main", "ESPN HD")
        val copy = feed("copy", "US: ESPN RAW")
        val separate = listOf(
            feed("plus", "ESPN+"),
            feed("two", "ESPN2"),
            feed("u", "ESPN U"),
            feed("news", "ESPN NEWS"),
            feed("deportes", "ESPN Deportes"),
            feed("acc-network", "ACCN HD"),
            feed("alternate", "ESPN Alternate"),
            feed("time-note", "ESPN (West)"),
            feed("time-id", "ESPN HD", "ESPNWest.us"),
            feed("time-shift", "ESPN +1"),
            feed("country-conflict", "UK: ESPN", group = "UK| Sports"),
            feed("undecorated-sling", "US: ESPN 1 HD (S)"),
            feed("undecorated-sp", "SP - ESPN 1 HD"),
            feed("undecorated-att", "AT&T: ESPN HD"),
            feed("event-a", "US: (ESPN+ 95) | Team A vs Team B"),
            feed("event-b", "US: (ESPN+ 95) | Team A vs Team B"),
            feed("fox-ny", "FOX (WNYW)", "fox.us"),
            feed("fox-la", "FOX (KTTV)", "fox.us"),
            feed("numeric-station", "Shop 720", "shop.us"),
            feed("shop", "Shop", "shop.us"),
        )
        val stations = LiveStationIndex.build(listOf(main, copy) + separate)
        assertEquals(setOf("main", "copy"), stations.copiesFor(main.key).toSet())
        separate.forEach { assertNull(stations.stationFor(it.key), it.name) }
    }

    @Test
    fun exactUsNetworkAliasesDoNotUseGuideIdsAsIdentity() {
        val groups = listOf(
            listOf(feed("fox-news-short", "Fox News"), feed("fox-news-long", "Fox News Channel")),
            listOf(feed("fox-one", "FS1"), feed("fox-one-long", "Fox Sports 1 USA")),
            listOf(feed("fox-two", "FS2"), feed("fox-two-long", "Fox Sports 2")),
            listOf(feed("golf", "Golf Channel"), feed("nbc-golf", "NBC Golf"), feed("golf-long", "NBC Golf Channel")),
            listOf(feed("cbs", "CBS Sports Network"), feed("provider-cbs", "SP - CBS SPORTS HD",
                "US-CBS Sports Network USA", group = "|NA| USA SPORTS")),
        )
        val ambiguousCbs = feed("cbs-bare", "CBS Sports", "US-CBS Sports Network USA")
        val spanishFox = feed("fox-other", "Fox Sports 1", "FOX.MX", group = "MX| Deportes")
        val stations = LiveStationIndex.build(groups.flatten() + listOf(ambiguousCbs, spanishFox))
        // Mexico's Fox Sports 1 is another country's copy: listed, but never the same guide row.
        groups.forEach { feeds ->
            val own = stations.copiesFor(feeds.first().key).filter { stations.country(it) != "mx" }
            assertEquals(feeds.map { it.key }.toSet(), own.toSet())
        }
        assertNull(stations.stationFor(ambiguousCbs.key))
        assertNull(stations.stationFor(spanishFox.key))
    }

    @Test
    fun everyWayOfWritingACountryTagIsOneChannel() {
        val channels = listOf("CA| Northstar", "CA - Northstar", "CA: Northstar", "[CA] Northstar", "(CA) Northstar",
            "|CA| Northstar", "CAN| Northstar", "CANADA: Northstar", "CA VIP: Northstar", "4K| CA: Northstar")
            .mapIndexed { i, name -> feed("k$i", name, null, group = "General") } +
            feed("group", "Northstar", null, group = "CA| NEWS")
        val index = LiveStationIndex.build(channels)
        assertEquals(channels.map { it.key }.toSet(), index.copiesFor("k0").toSet())
        channels.forEach { assertEquals("ca", index.country(it.key), it.name) }
    }

    @Test
    fun everyCopyListsTheOthersWhateverTheGuideIdsAndSpelling() {
        val ctv = listOf("CA: CTV Comedy East", "CA: CTV Comedy", "CA - CTV COMEDY EAST HD", "CTV Comedy Channel",
            "CA| CTV COMEDY CHANNEL HD", "CA - CTV COMEDY CHANNEL HD")
        val ids = listOf("ctvcomedyeast.ca", "CTVComedy.ca", null, "ctvcomedychannel.ca", "I123.guide.ca", null)
        val ecran = listOf("QC: SUPER \u00c9CRAN 1", "CA: SUPER \u00c9CRAN 1", "PRIME| SUPER \u00c9CRAN 1 (RAW)",
            "Super Ecran 1", "CA| SUPER ECRAN 1 HD", "CAFR - SUPER ECRAN 1 HEVC", "CAFR - SUPER ECRAN 1 HD")
        val channels = ctv.mapIndexed { i, name -> feed("c$i", name, ids[i], group = "General") } +
            ecran.mapIndexed { i, name -> feed("e$i", name, null, group = "General") }
        val index = LiveStationIndex.build(channels)
        ctv.indices.forEach { assertEquals(ctv.size, index.copiesFor("c$it").size, ctv[it]) }
        ecran.indices.forEach { assertEquals(ecran.size, index.copiesFor("e$it").size, ecran[it]) }
    }

    @Test
    fun aFrenchCanadianCopyIsTriedAfterEveryOtherCopy() {
        fun peak(key: String, name: String, group: String = "General") = feed(key, name, null, group = group)
        val index = LiveStationIndex.build(listOf(
            peak("english", "CA: Peak"), peak("french", "CAFR - Peak"), peak("american", "US: Peak"),
            peak("group", "Peak", "CA FR| SPORTS"),
        ))
        assertEquals(listOf("american", "group", "french").toSet(),
            (index.copiesFor("english") - "english").toSet())
        assertEquals("american", (index.copiesFor("english") - "english").minByOrNull { index.automaticRank("english", it) })
        assertEquals(false, index.sameAirings("english", "french"))
        assertEquals(true, index.sameAirings("french", "group"))
        assertNull(index.stationFor("english"))
        assertEquals(index.stationFor("french"), index.stationFor("group"))
    }

    @Test
    fun otherCountriesAreCopiesButNotTheSameGuideRow() {
        fun summit(key: String, name: String) = feed(key, name, null, group = "General")
        val index = LiveStationIndex.build(listOf(
            summit("own", "CA: Summit"), summit("other", "US: Summit"), summit("untagged", "Summit"),
            summit("same", "CA| Summit HD"),
        ))
        assertEquals(listOf("own", "same", "other", "untagged"), index.copiesFor("own"))
        assertEquals(listOf("same", "untagged", "other"),
            listOf("other", "same", "untagged").sortedBy { index.automaticRank("own", it) })
        assertEquals(index.stationFor("own"), index.stationFor("same"))
        assertNull(index.stationFor("other"))
    }

    @Test
    fun eastGoesWithUnmarkedAndALeagueTagIsNotPartOfAStation() {
        val index = LiveStationIndex.build(listOf(
            feed("action", "US: Summit Action (EAST)", null), feed("packaged", "AT&T: Summit Action", null),
            feed("west", "US: Summit Action West", null), feed("network", "US: Summit Network", null),
            feed("dashed", "NFL - Summit Network HD", null), feed("team", "NHL: Summit Hawks", null),
            feed("hawks", "US: Summit Hawks", null), feed("event", "Summit Arena", null, group = "|NA| USA XCBA"),
            feed("arena", "US: Summit Arena", null),
        ))
        assertEquals(setOf("action", "packaged"), index.copiesFor("action").toSet())
        assertEquals(setOf("network", "dashed"), index.copiesFor("network").toSet())
        assertNull(index.stationFor("team"))
        assertEquals("us", index.country("event"))
    }

    @Test
    fun copiedChannelUsesTheOriginalStationsBackups() {
        val channels = listOf(feed("first", "ESPN HD"), feed("backup", "US: ESPN"))
        val index = LiveStationIndex.build(channels)
        val copy = ChannelPlacement.keyFor("first", "custom:pittsburgh")
        assertEquals(listOf("first", "backup"), index.copiesFor(copy))
    }

    @Test
    fun affiliateFormatsMatchWithoutJoiningOtherMarketsOrServices() {
        val wpXi = listOf(
            feed("trex", "US| NBC 11 PITTSBURGH PA (WPXI)", "WPXI.us", group = "US| NBC NETWORK"),
            feed("strong", "US: NBC (WPXI) PITTSBURGH, PA (D) RAW", "1820387", group = "US| NBC HD/RAW"),
            feed("strong-market", "US: PITTSBURGH, PA WPXI NBC 11 (A) RAW", "1820328", group = "US| NBC HD/RAW"),
            feed("dream", "|US| NBC 11 (WPXI) Pittsburgh HD", "76569", group = "|US| * LOCAL - NBC"),
        )
        val separate = listOf(
            feed("other-market", "US: NBC 4 (KNBC) LOS ANGELES", "KNBC.us", group = "US| NBC HD/RAW"),
            feed("conflicting-guide", "US: NBC (WPXI) PITTSBURGH HD", "nbc30wvit.us", group = "US| NBC HD/RAW"),
            feed("subchannel", "US: NBC 11.2 PITTSBURGH (WPXI)", "WPXI-DT2.us", group = "US| NBC HD/RAW"),
            feed("timeshift", "US: NBC (WPXI) PITTSBURGH WEST HD", "WPXI.us", group = "US| NBC HD/RAW"),
            feed("weather", "US: NBC (WPXI) PITTSBURGH WEATHER HD", "WPXI.us", group = "US| NBC HD/RAW"),
        )
        val index = LiveStationIndex.build(wpXi + separate)
        assertEquals(wpXi.map { it.key }.toSet(), index.copiesFor("trex").toSet())
        separate.forEach { assertNull(index.stationFor(it.key), it.name) }
    }

    @Test
    fun namedNhlTeamFeedsMatchWithinUsLeaguePackages() {
        val index = LiveStationIndex.build(listOf(
            feed("trex", "NHL TEAM| PITTSBURGH PENGUINS", "836383", group = "US| NHL PACKAGE"),
            feed("dino", "NHL PITTSBURGH PENGUINS", "1234", group = "|NA| USA NHL"),
            feed("unrelated", "NHL TEAM| PITTSBURGH PENGUINS", "5555", group = "Other"),
        ))
        assertEquals(setOf("trex", "dino"), index.copiesFor("trex").toSet())
        assertNull(index.stationFor("unrelated"))
    }

    @Test
    fun sportsNetworksMatchWithCountryAndMarketEvidence() {
        val stations = LiveStationIndex.build(listOf(
            feed("snp-trex", "US| SPORTSNET PITTSBURGH HD", "ATTSportsNetPittsburgh.us"),
            feed("snp-strong", "US: AT&T SPORTSNET PITTSBURGH HD", "ATTSportsNetPittsburgh.us"),
            feed("snp-dream", "|US| AT&T SPORTSNET [PITTSBURGH]", "277499"),
            feed("snp-alt", "US| SPORTSNET PITTSBURGH ALTERNATE", "1932409"),
            feed("snp-other-market", "US| AT&T SPORTSNET [SOUTHWEST]", "42"),
            feed("fs1-prime", "US-P| FS1 HD", "1847702", group = "|US| * PRIME SPORTS"),
            feed("fs1", "US| FOX SPORTS 1 HD", "FoxSports1.us"),
            feed("fs1-without-prime", "US-P| FOX SPORTS 1 HD", "43"),
        ))
        assertEquals(setOf("snp-trex", "snp-strong", "snp-dream"), stations.copiesFor("snp-trex").toSet())
        assertEquals(setOf("fs1-prime", "fs1"), stations.copiesFor("fs1").toSet())
        listOf("snp-alt", "snp-other-market", "fs1-without-prime").forEach { assertNull(stations.stationFor(it), it) }
    }
}
