package com.nuvio.app.features.livetv.sports

import kotlin.concurrent.Volatile
import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.Res
import org.jetbrains.compose.resources.ExperimentalResourceApi

/**
 * What teams and competitions are called in other alphabets, for guides written in them. Only the
 * languages the person's guide (or channel list, or device) uses are loaded. The team names come
 * from Wikidata (CC0): one file per language, `sport<TAB>English name<TAB>names<TAB>shared names`.
 * Country names (for national teams) are Java's, written out: `English name<TAB>name`.
 */
internal class SportsForeignNames private constructor(val languages: List<String>) {

    /** Names that are enough with the other team's, and ones that aren't (two teams share them). */
    fun team(team: TeamInfo, league: League): Pair<List<String>, List<String>> {
        if (languages.isEmpty() || league.schoolNames) return NOTHING
        val strong = LinkedHashSet<String>()
        val weak = LinkedHashSet<String>()
        val name = SportsCatalog.norm(team.fullName).trim()
        val key = sportKey(league.sport) + "|" + name
        for (language in languages) {
            teams(language)[key]?.let { strong += it.first; weak += it.second }
        }
        if (league.national) strong += country(name)
        weak.removeAll(strong)
        return strong.toList() to weak.toList()
    }

    fun league(id: String): List<String> = languages.flatMap { leagues(it)[id].orEmpty() }.distinct()

    /**
     * The guide words of the sports with no score schedule (darts, snooker...) in the other languages, longest
     * first: a title naming rugby league in one of them names rugby too.
     */
    fun guideWords(leagues: List<League>): List<Pair<String, League>> =
        leagues.filter { it.guideOnly }.flatMap { l -> league(l.id).map { it to l } }.sortedByDescending { it.first.length }

    private fun country(english: String): List<String> =
        languages.mapNotNull { countries(it)[english] }.distinct()

    companion object {
        val NONE = SportsForeignNames(emptyList())
        private val NOTHING = emptyList<String>() to emptyList<String>()

        /**
         * Adds the alphabets [text] has a word in: three letters in a row, or two where words are that short.
         * One stray letter (a Greek one in a quality tag, say) is not a word.
         */
        fun scriptsIn(text: String, into: MutableSet<SportsScript>) {
            var last: SportsScript? = null
            var run = 0
            for (c in text) {
                val script = SportsScripts.scriptOf(c)
                if (script == null) { last = null; continue }
                run = if (script == last) run + 1 else 1
                last = script
                if (run == (if (script in SHORT_WORDS) 2 else 3)) into += script
            }
        }

        /** [seen]: the alphabets of the guide and channel names; [device]: the device's language. */
        fun of(seen: Set<SportsScript>, device: String = SportsPlatform.languageCode()): SportsForeignNames {
            val languages = LinkedHashSet<String>()
            // Android still calls Hebrew "iw" on some devices.
            val own = if (device == "iw") "he" else device
            if (LANGUAGES.values.any { own in it }) languages += own
            for ((script, names) in LANGUAGES) if (script in seen) languages += names
            return if (languages.isEmpty()) NONE else SportsForeignNames(languages.toList())
        }

        /** [of] for the alphabets [texts] are written in. */
        fun reading(texts: Sequence<String>, device: String = SportsPlatform.languageCode()): SportsForeignNames {
            val seen = HashSet<SportsScript>()
            texts.forEach { scriptsIn(it, seen) }
            return of(seen, device)
        }

        private val SHORT_WORDS = setOf(SportsScript.HAN, SportsScript.HIRAGANA, SportsScript.KATAKANA, SportsScript.HANGUL)

        private val LANGUAGES: Map<SportsScript, List<String>> = mapOf(
            SportsScript.HEBREW to listOf("he"),
            SportsScript.ARABIC to listOf("ar", "fa"),
            SportsScript.CYRILLIC to listOf("ru", "uk", "bg", "sr"),
            SportsScript.GREEK to listOf("el"),
            SportsScript.HAN to listOf("zh", "ja"),
            SportsScript.HIRAGANA to listOf("ja"),
            SportsScript.KATAKANA to listOf("ja"),
            SportsScript.HANGUL to listOf("ko"),
            SportsScript.THAI to listOf("th"),
            SportsScript.GEORGIAN to listOf("ka"),
            SportsScript.ARMENIAN to listOf("hy"),
            SportsScript.DEVANAGARI to listOf("hi"),
        )

        private fun sportKey(sport: Sport): String = when (sport) {
            Sport.FOOTBALL -> "soccer"
            Sport.AMERICAN_FOOTBALL -> "football"
            Sport.AUSSIE_RULES -> "australian-football"
            else -> sport.name.lowercase()
        }

        private fun clean(name: String) = SportsCatalog.norm(name).trim()

        /** How a names file is read; a test reads them from the source tree instead. */
        @Volatile var read: (String) -> ByteArray? = ::bundled

        @OptIn(ExperimentalResourceApi::class)
        fun bundled(file: String): ByteArray? =
            runCatching { runBlocking { Res.readBytes("files/sports-names/$file") } }.getOrNull()

        // Replaced whole, never changed in place: searches run on more than one thread.
        @Volatile private var teamFiles = emptyMap<String, Map<String, Pair<List<String>, List<String>>>>()
        @Volatile private var leagueFiles = emptyMap<String, Map<String, List<String>>>()
        @Volatile private var countryFiles = emptyMap<String, Map<String, String>>()

        private fun lines(file: String): List<String> = read(file)?.decodeToString()?.lines().orEmpty()

        private fun names(column: String?): List<String> =
            column.orEmpty().split('|').map(::clean).filter { it.length >= 2 }.distinct()

        private fun teams(language: String): Map<String, Pair<List<String>, List<String>>> = teamFiles[language] ?: run {
            val out = HashMap<String, Pair<List<String>, List<String>>>()
            for (line in lines("$language.tsv")) {
                val columns = line.split('\t')
                if (columns.size < 3) continue
                out[columns[0] + "|" + clean(columns[1])] = names(columns[2]) to names(columns.getOrNull(3))
            }
            // A file that couldn't be read is tried again next time.
            if (out.isNotEmpty()) teamFiles = teamFiles + (language to out)
            out
        }

        private fun leagues(language: String): Map<String, List<String>> = leagueFiles[language]
            ?: lines("leagues-$language.tsv").mapNotNull { line ->
                val columns = line.split('\t')
                if (columns.size < 2) null else columns[0] to names(columns[1])
            }.toMap().also { if (it.isNotEmpty()) leagueFiles = leagueFiles + (language to it) }

        private fun countries(language: String): Map<String, String> = countryFiles[language]
            ?: lines("countries-$language.tsv").mapNotNull { line ->
                val columns = line.split('\t')
                val name = columns.getOrNull(1)?.let(::clean).orEmpty()
                if (name.length < 2) null else clean(columns[0]) to name
            }.toMap().also { if (it.isNotEmpty()) countryFiles = countryFiles + (language to it) }
    }
}
