package com.nuvio.app.features.livetv.sports

import com.nuvio.app.features.livetv.model.EpgProgram
import com.nuvio.app.features.livetv.model.LiveChannel
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Games found in guides written in other alphabets. All listings here are made up. */
class SportsForeignNamesTest {
    private val now = 1_800_000_000_000L
    private val hour = 3_600_000L
    private val files = File("src/commonMain/composeResources/files/sports-names")

    @BeforeTest fun readFromTheSourceTree() {
        SportsForeignNames.read = { File(files, it).takeIf(File::isFile)?.readBytes() }
    }

    @AfterTest fun restore() {
        SportsForeignNames.read = SportsForeignNames::bundled
    }

    private fun channels(count: Int) = List(count) { i ->
        LiveChannel("guide-$i", "pl", "Playlist", "Station $i", null, null, null, "pl::Sports", "Sports", 1, "http://h/$i.ts")
    }

    private fun team(league: String, name: String, home: Boolean) =
        Side(TeamInfo(league, name, name, name, name.take(3).uppercase(), null, null, null, null), "0", null, false, home)

    private fun game(away: String, home: String, league: String = "soccer/eng.1") = SportsEvent(
        id = "$away-$home", leagueId = league, startMs = now, hasTime = true, state = GameState.LIVE,
        title = "$away at $home", subtitle = null, status = "1'",
        away = team(league, away, false), home = team(league, home, true),
    )

    /** Which of [titles] the game is found on, each on a guide channel of its own. */
    private fun found(game: SportsEvent, titles: List<String>): Set<String> {
        val guide = GuideSearch.InMemory(titles.indices.associate { "guide-$it" to listOf(EpgProgram(now, now + 3 * hour, titles[it])) })
        val input = SportsMatcher.Input(listOf(game), channels(titles.size), emptyMap(), 0, SportsSettings(), now)
        return SportsMatcher(guide).match(input).matches[game.id].orEmpty()
            .map { titles[it.channel.key.removePrefix("guide-").toInt()] }.toSet()
    }

    private fun check(game: SportsEvent, right: List<String>, wrong: List<String>) =
        assertEquals(right.toSet(), found(game, right + wrong))

    @Test fun hebrewListings() = check(
        game("Arsenal", "Chelsea"),
        right = listOf("כדורגל: ארסנל נגד צ'לסי", "פרמייר ליג: צ'לסי - ארסנל, שידור חי", "Arsenal v Chelsea"),
        wrong = listOf("ליברפול נגד מנצ'סטר סיטי", "תקציר: ארסנל נגד צ'לסי", "חדשות הערב", "ארסנל נגד ליברפול"),
    )

    @Test fun arabicListings() = check(
        game("Arsenal", "Chelsea"),
        right = listOf("مباراة أرسنال وتشيلسي", "الدوري الإنجليزي: تشيلسي ضد ارسنال"),
        wrong = listOf("ليفربول ضد مانشستر سيتي", "ملخص مباراة أرسنال وتشيلسي", "نشرة الأخبار"),
    )

    @Test fun russianListings() = check(
        game("Arsenal", "Chelsea"),
        right = listOf("Футбол. Арсенал — Челси", "Футбол. Англия. Челси - Арсенал. Прямая трансляция"),
        wrong = listOf("Футбол. Ливерпуль — Манчестер Сити", "Арсенал — Челси. Обзор матча", "Новости"),
    )

    @Test fun greekListings() = check(
        game("Arsenal", "Chelsea"),
        right = listOf("Άρσεναλ - Τσέλσι", "Ποδόσφαιρο: Τσέλσι - Άρσεναλ"),
        wrong = listOf("Λίβερπουλ - Μάντσεστερ Σίτι", "Άρσεναλ - Τσέλσι (Στιγμιότυπα)", "Ειδήσεις"),
    )

    @Test fun americanFootballByItsHebrewNames() = check(
        game("Kansas City Chiefs", "Buffalo Bills", league = "football/nfl"),
        right = listOf("פוטבול: קנזס סיטי צ'יפס נגד באפלו בילס"),
        wrong = listOf("פוטבול: דאלאס קאובויס נגד מיאמי דולפינס", "חדשות הערב"),
    )

    @Test fun nationalTeamsByTheirCountrysName() = check(
        game("France", "England", league = "soccer/fifa.world"),
        right = listOf("כדורגל: אנגליה נגד צרפת", "France v England"),
        wrong = listOf("כדורגל: ספרד נגד גרמניה", "מזג האוויר", "חדשות"),
    )

    /** A fault in how the files are built once left most of two leagues out. The teams are the score schedules'. */
    @Test fun bigLeaguesKeepNearlyAllTheirTeams() {
        val leagues = File("src/androidHostTest/resources/sports-big-leagues.tsv").readLines()
            .map { it.split('\t') }.groupBy({ it[0] }, { it[1] + "\t" + it[2] })
        val big = listOf("soccer/eng.1", "soccer/eng.2", "soccer/sco.1", "soccer/esp.1", "soccer/ita.1", "soccer/ger.1",
            "soccer/fra.1", "soccer/ned.1", "soccer/por.1", "soccer/usa.1", "soccer/uefa.champions", "basketball/nba",
            "football/nfl", "hockey/nhl", "baseball/mlb")
        val short = ArrayList<String>()
        for (language in listOf("he", "ar", "ru", "zh")) {
            val have = File(files, "$language.tsv").readLines().map { it.split('\t').take(2).joinToString("\t") }.toHashSet()
            for (league in big) {
                val teams = leagues.getValue(league)
                val named = teams.count { it in have }
                if (named < teams.size * 0.9) short += "$language $league $named/${teams.size}"
            }
        }
        assertEquals(emptyList<String>(), short)
    }

    @Test fun onlyTheLanguagesTheGuideIsWrittenInAreLoaded() {
        assertTrue(SportsForeignNames.reading(sequenceOf("Arsenal v Chelsea", "News ᴴᴰ", "Ω 4K", "Ωω"), "en").languages.isEmpty())
        assertEquals(listOf("he"), SportsForeignNames.reading(sequenceOf("News", "חדשות", "Sport"), "en").languages)
        assertEquals(listOf("he"), SportsForeignNames.reading(emptySequence(), "iw").languages)
        assertEquals(listOf("ru", "uk", "bg", "sr"), SportsForeignNames.reading(sequenceOf("IL | Спорт 1"), "de").languages)
    }

    @Test fun oneShowInHebrewInABigEnglishGuideIsEnough() {
        val titles = List(3_000) { if (it == 2_345) "כדורגל: ארסנל נגד צ'לסי" else "News $it" }
        assertEquals(setOf(titles[2_345]), found(game("Arsenal", "Chelsea"), titles))
    }

    /** The sports with no score schedule are found by the guide's own words for them. */
    @Test fun dartsAndSnookerInHebrewRussianAndKoreanGuides() {
        val titles = listOf("דארטס: אליפות העולם, שידור חי", "Снукер. Чемпионат Британии. Прямая трансляция",
            "다트 세계 선수권 생중계", "ליגת הרוגבי - שידור חי", "חדשות הערב, שידור חי", "תקציר: דארטס",
            "אליפות העולם בדארטס, שידור חי", "Чемпионат мира по снукеру. Прямая трансляция")
        val guide = GuideSearch.InMemory(titles.indices.associate { "guide-$it" to listOf(EpgProgram(now, now + 3 * hour, titles[it])) })
        val matcher = SportsMatcher(guide)
        val leagues = SportsCatalog.all.filter { it.guideOnly }
        val candidates = matcher.guideCandidates(now - hour, now + 24 * hour, leagues, emptyList(),
            channels(titles.size).associateBy { it.key }, 0)
        val found = matcher.guideEvents(candidates, SportsGuideTitleExclusions(emptyList()), now)
        // Every one of them by its own title, however many games they were grouped into.
        val byTitle = found.flatMap { event -> event.guideHits.map { it.second.title to event.leagueId } }.toMap()
        assertEquals(mapOf("דארטס: אליפות העולם, שידור חי" to "guide/darts", "다트 세계 선수권 생중계" to "guide/darts",
            "אליפות העולם בדארטס, שידור חי" to "guide/darts", "ליגת הרוגבי - שידור חי" to "guide/rugby-league",
            "Снукер. Чемпионат Британии. Прямая трансляция" to "guide/snooker",
            "Чемпионат мира по снукеру. Прямая трансляция" to "guide/snooker"), byTitle)
    }

    @Test fun everyNamesFileLoads() {
        val every = listOf("he", "ar", "fa", "ru", "uk", "bg", "sr", "el", "zh", "ja", "ko", "th", "ka", "hy", "hi")
        val arsenal = TeamInfo("soccer/eng.1", "1", "Arsenal", "Arsenal", "ARS", null, null, null, null)
        val league = SportsCatalog.league("soccer/eng.1")!!
        val world = SportsCatalog.league("soccer/fifa.world")!!
        val france = TeamInfo("soccer/fifa.world", "2", "France", "France", "FRA", null, null, null, null)
        for (language in every) {
            val names = SportsForeignNames.reading(emptySequence(), language)
            val (strong, weak) = names.team(arsenal, league)
            assertTrue((strong + weak).isNotEmpty(), language)
            assertTrue(names.league("soccer/eng.1").isNotEmpty(), language)
            assertTrue(names.team(france, world).first.isNotEmpty(), language)
            (strong + weak + names.league("soccer/eng.1")).forEach {
                assertEquals(it, SportsCatalog.norm(it).trim(), "$language $it")
            }
        }
    }
}
