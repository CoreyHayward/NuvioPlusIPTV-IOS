package com.nuvio.app.features.livetv.model

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/** Automatic switching may go to another country once every closer copy has failed. */
private const val SWITCH_TO_OTHER_COUNTRIES = true

/**
 * Which channels are copies of one another: the one answer used by the Backups list, automatic
 * switching, series recordings and the guide's folded rows. A guide row holds one country and
 * one feed; a station's copies also take in other countries.
 */
internal class LiveStationIndex private constructor(
    private val families: Map<String, List<Member>>,
    private val stationByFeed: Map<String, String>,
) {
    /**
     * [country] is "" when it can't be told; [east] marks an East feed; [language] is set only
     * for a copy in the country's other language (French in Canada).
     */
    private class Member(val key: String, val country: String, val east: Boolean, val language: String)

    val isEmpty: Boolean get() = families.isEmpty()

    /** The guide row [key] folds into, or null when it has a row of its own. */
    fun stationFor(key: String): String? = stationByFeed[key]

    private fun member(key: String): Member? = families[key]?.firstOrNull { it.key == key }

    /** The country of [key], or "" when it can't be told or it has no copies. */
    fun country(key: String): String = member(ChannelPlacement.baseKeyOf(key))?.country.orEmpty()

    /** Whether [a] and [b] air the same listings: one country and one language. */
    fun sameAirings(a: String, b: String): Boolean {
        val first = member(ChannelPlacement.baseKeyOf(a))
        val second = member(ChannelPlacement.baseKeyOf(b))
        return first?.country.orEmpty() == second?.country.orEmpty() && first?.language == second?.language
    }

    /** [key] and its copies: the same country first, then other countries, then unknown ones. */
    fun copiesFor(key: String): List<String> {
        val base = ChannelPlacement.baseKeyOf(key)
        if (member(base) == null) return emptyList()
        // East and unmarked copies go together: providers' guide ids for one station rarely agree.
        return families.getValue(base)
            .map { it.key }
            .sortedBy { listRank(base, it) }
    }

    /** Orders copies in a list: the same country, other countries by code, unknown; same language and feed first. */
    fun listRank(from: String, candidate: String): Int = rank(from, candidate, otherLanguage = 2) { mine, theirs ->
        when {
            theirs == mine -> 0
            theirs.isEmpty() -> 999
            else -> 1 + (theirs[0].code - 'a'.code) * 26 + (theirs[theirs.length - 1].code - 'a'.code)
        }
    }

    /**
     * The order automatic switching tries: the same country, then unknown ones, then the rest,
     * and copies in another language after all of those.
     */
    fun automaticRank(from: String, candidate: String): Int = rank(from, candidate, otherLanguage = 1_000_000) { mine, theirs ->
        when {
            theirs == mine -> 0
            theirs.isEmpty() -> 1
            else -> 2
        }
    }

    private inline fun rank(from: String, candidate: String, otherLanguage: Int, countryRank: (String, String) -> Int): Int {
        val me = member(ChannelPlacement.baseKeyOf(from)) ?: return Int.MAX_VALUE
        val other = member(ChannelPlacement.baseKeyOf(candidate)) ?: return Int.MAX_VALUE
        val language = if (other.language == me.language) 0 else otherLanguage
        return language + countryRank(me.country, other.country) * 4 + if (other.east == me.east) 0 else 1
    }

    fun maySwitchTo(from: String, candidate: String): Boolean =
        SWITCH_TO_OTHER_COUNTRIES || country(candidate).isEmpty() || country(candidate) == country(from)

    companion object {
        private val lock = SynchronizedObject()
        private var cached: Pair<List<LiveChannel>, LiveStationIndex>? = null

        fun forChannels(channels: List<LiveChannel>): LiveStationIndex = synchronized(lock) {
            cached?.takeIf { it.first === channels }?.second
                ?: build(channels).also { cached = channels to it }
        }

        internal fun build(channels: List<LiveChannel>): LiveStationIndex {
            // A name seen once keeps only its channel, so big lists don't hold thousands of one-item lists.
            val first = HashMap<StationName, Identified>()
            val repeated = LinkedHashMap<StationName, MutableList<Identified>>()
            val groups = HashMap<String, GroupFacts>()
            for (channel in channels) {
                val found = identify(channel, groups) ?: continue
                val original = first.getOrPut(found.name) { found }
                if (original !== found) repeated.getOrPut(found.name) { arrayListOf(original) }.add(found)
            }
            first.clear()
            val families = HashMap<String, List<Member>>()
            val stationByFeed = HashMap<String, String>()
            for (same in repeated.values) {
                val distinct = same.distinctBy { it.key }
                if (distinct.size < 2) continue
                // A shared guide id settles an untagged copy's country.
                val byGuide = HashMap<String, String>()
                for (feed in distinct) {
                    if (feed.guideId.isNotEmpty() && feed.country != null) byGuide.getOrPut(feed.guideId) { feed.country }
                }
                val family = distinct.map { Member(it.key, it.country ?: byGuide[it.guideId].orEmpty(), it.east, it.language) }
                for (member in family) families[member.key] = family
                // A copy with no known country joins the only known one.
                val only = family.map { it.country }.filter { it.isNotEmpty() }.distinct().singleOrNull().orEmpty()
                for (row in family.groupBy { Triple(it.country.ifEmpty { only }, it.east, it.language) }.values) {
                    if (row.size > 1) row.forEach { stationByFeed[it.key] = row.first().key }
                }
            }
            return LiveStationIndex(families, stationByFeed)
        }
    }
}

private data class StationName(
    val name: String,
    val note: List<String>,
    val timeFeed: Set<String>,
    val delay: String?,
    val localId: String?,
)

private class Identified(
    val key: String,
    val name: StationName,
    val country: String?,
    val east: Boolean,
    val guideId: String,
    val language: String = "",
)

/** What a group's title says, read once per title. */
private class GroupFacts(val folded: String, val label: String, val country: String?, val language: String?)

private val guideCountry = Regex("""\.([a-z]{2})$""")
private val usGroup = Regex("""\b(?:usa|united states)\b""")
/** "IT| MOVIES" may not be Italy; "ITALY MOVIES" is. */
private val ambiguousCode = Regex("""^[^\p{L}]*(?:ar|es|it|in)(?![\p{L}])""")
private val att = Regex("""^at\s*&\s*t\s*:\s*""")
private val attGroup = Regex("""^at\s*&\s*t(?:\s|$)""")
private val sp = Regex("""^sp\s*-\s*""")
private val usaSportsGroup = Regex("""^(?:\|\s*na\s*\|\s*)?usa sports\b""")
private val sling = Regex("""\bsling\s+sports\b""")
private val prime = Regex("""\bprime\s+(?:sports|live)\b""")
private val primePrefix = Regex("""^us-p\s*\|\s*""")
private val slingNote = Regex("""\s*\(s\)\s*$""")
private val bracket = Regex("""[\[(]([^\])]+)[\])]""")
private val sound = Regex("""\b[257]\.[01]\b""")
private val presentation = Regex(
    """\b(?:fhd|uhd|hdtv|hd|sd|[48]k|hevc|avc|h\.?26[45]|(?:2160|1080|720|576|480)[pi](?:\s*\d{2})?|\d{2}\s*fps|backup|bkp|bk|raw)\b""",
)
// A TV package or league written in front of a station: "NBA: ...", "AT&T - ...".
private val packagePrefix = Regex("""^(at&t|nba|nfl|nhl|mlb)(?:\s*:|\s+-)\s+""")
private val numbered = Regex("""(?:stream|event|match|ppv|live)(?:\s*\d+)?""")
private val countrySuffix = Regex("""(?:[\[(]\s*(us|usa|uk|gb|ca|au|nz|ie)\s*[\])]|\|\s*(us|usa|uk|ca|au|nz)\s*$)""")
private val languageSuffix = Regex("""[\[(]\s*(fr|french|français|francais|es|spanish|español|espanol)\s*[\])]""")
private val eastNote = Regex("""[\[(]\s*(?:e|east)\s*[\])]""")
private val beforeDirection = setOf("middle", "far", "big", "north", "south", "mid")
/** An accent on a Latin letter: "Écran" and "Ecran" are one word. */
private val latinAccents = Regex("""([a-z])[\u0300-\u036f]+""")
// "01" is 1; a longer run ("001") numbers a slot and stays.
private val leadingZeros = Regex("""\b0(?=\d\b)""")
private val timeWord = Regex("""\b(?:east|west|pacific|mountain|central)\b""")
private val timeId = Regex("""(?:east|west)(?=$|[._-])""")
private val delayTag = Regex("""(?:^|\s)\+\s*(\d{1,2})\b""")
private val eventSlot = Regex(
    """(?:\b(?:espn\+|peacock|paramount\+?|netflix|ppv)\s+(?:ppv\s+)?\d{1,4}\b|^(?:nfl|nhl|nba|wnba|mlb|ncaaf|ncaab)\s+\d+\s*[-:|])""",
)
private val explicitUsName = setOf("espn usa", "fox sports 1 us", "fox sports 1 usa", "fox sports 2 us", "fox sports 2 usa")
private val nonStationChars = Regex("""[^\p{L}\p{N}+]+""")
private val genericLocal = setOf("abc", "cbs", "nbc", "fox", "pbs", "cw", "the cw", "my network tv", "univision", "telemundo")

private fun cleanStationText(text: String): String =
    nonStationChars.replace(presentation.replace(sound.replace(text, " "), " "), " ").trim()

private fun unaccented(text: String): String {
    if (text.all { it.code < 128 }) return text
    return stationCompatibilityText(latinAccents.replace(stationDecomposedText(text), "$1"))
}

private fun fold(text: String): String = stationCompatibilityText(text).lowercase().trim()

private fun groupFacts(title: String): GroupFacts {
    val folded = fold(title)
    val tag = ChannelTags.group(folded)
    val stated = tag.country?.takeIf { it.isNotEmpty() && (it !in ChannelTags.ambiguous || !ambiguousCode.containsMatchIn(folded)) }
    return GroupFacts(folded, tag.rest, stated ?: "us".takeIf { usGroup.containsMatchIn(folded) }, tag.language)
}

/** "NBA: Summit TV" is Summit TV; "NBA: TV" and "NHL: Summit Hawks" keep their tag. */
private fun withoutPackage(label: String): String {
    if (':' !in label && '-' !in label) return label
    val match = packagePrefix.find(label) ?: return label
    val rest = label.substring(match.range.last + 1)
    val words = cleanStationText(bracket.replace(rest, " ")).split(' ')
        .filter { it.isNotEmpty() && it != "east" && it != "west" && it != "pacific" }
    val station = words.size >= 2 && (match.groupValues[1] == "at&t" || words.last() == "tv" || words.last() == "network")
    return if (station) rest else label
}

private fun mainLanguage(country: String?): String? = when (country) {
    "fr" -> "fr"
    "es", "mx", "ar" -> "es"
    else -> null
}

private fun identify(channel: LiveChannel, groups: HashMap<String, GroupFacts>): Identified? {
    val tag = ChannelTags.strip(fold(channel.name))
    val group = groups.getOrPut(channel.group) { groupFacts(channel.group) }
    val id = channel.tvgId.orEmpty().trim().lowercase()
    val idCountry = if ('.' in id) guideCountry.find(id)?.groupValues?.get(1)?.let(ChannelTags::countryCode) else null

    var name = tag.rest
    val usaSports = usaSportsGroup.containsMatchIn(group.folded) || usaSportsGroup.containsMatchIn(group.label)
    var wrappedCountry: String? = null
    if (attGroup.containsMatchIn(group.label) && att.containsMatchIn(name)) {
        name = att.replace(name, "")
        wrappedCountry = group.country
    }
    if (usaSports && sp.containsMatchIn(name)) {
        name = sp.replace(name, "")
        wrappedCountry = "us"
    }
    if (group.country == "us" && prime.containsMatchIn(group.label) && primePrefix.containsMatchIn(name)) {
        name = primePrefix.replace(name, "")
        wrappedCountry = "us"
    }
    name = withoutPackage(name)
    if (sling.containsMatchIn(group.label)) name = slingNote.replace(name, "")

    /** What a code written in the name means here: null when it can't be told. */
    fun resolve(written: String?): String? = when {
        written.isNullOrEmpty() -> null
        written in ChannelTags.ambiguous -> group.country ?: idCountry
        written == "ca" && group.country == "us" -> "us" // California
        else -> written
    }

    var language = tag.language ?: group.language
    var written = tag.country
    var east = false
    countrySuffix.find(name)?.let { suffix ->
        val code = suffix.groupValues[1].ifEmpty { suffix.groupValues[2] }
        if (written == null) written = ChannelTags.countryCode(code)
        name = countrySuffix.replace(name, " ").trim()
    }
    languageSuffix.find(name)?.let {
        language = ChannelTags.languages[it.groupValues[1]]
        name = languageSuffix.replace(name, " ").trim()
    }
    if (eastNote.containsMatchIn(name)) {
        east = true
        name = eastNote.replace(name, " ").trim()
    }
    val labelCountry = resolve(written)
    val nhlPackage = isUsNhlPackage(group.label) && (group.country == "us" || group.folded.startsWith("|na|") || group.label.startsWith("usa "))
    var country = labelCountry ?: idCountry ?: wrappedCountry ?: if (nhlPackage) "us" else group.country
    if (country == "us") {
        name = normalizeUsStationLabel(name)
        if (nhlPackage) name = normalizeNhlTeam(name)
    }
    if (eventSlot.containsMatchIn(name)) return null
    if (labelCountry != null && labelCountry != country || idCountry != null && idCountry != country ||
        wrappedCountry != null && wrappedCountry != country
    ) return null

    val idTimes = timeId.findAll(id).map { it.value }.toSet()
    if ("east" in idTimes) east = true
    if (country == "us") {
        val affiliate = usAffiliateIdentity(name, id, isUsAffiliateGroup(group.label))
        if (affiliate != null) {
            return Identified(channel.key, StationName(affiliate, emptyList(), idTimes - "east", null, null), country, east, id)
        }
    }

    // Retain alternate-feed wording and notes such as call signs, language or region.
    val notes = bracket.findAll(name).map { cleanStationText(it.groupValues[1]) }.filter(String::isNotEmpty).toList()
    val delay = delayTag.find(name)?.groupValues?.get(1)
    val timeFeed = (timeWord.findAll(name).map { it.value }.toSet() + idTimes) - "east"
    val words = cleanStationText(bracket.replace(name, " ").replace("&", " and "))
        .split(' ').filterTo(ArrayList()) { it.isNotEmpty() }
    var trailing: String? = null
    while (words.size > 1) {
        val last = words.last()
        when {
            last == "east" && words[words.size - 2] !in beforeDirection -> east = true
            last == "uk" || last == "usa" || last == "au" || last == "nz" -> trailing = ChannelTags.countryCode(last)
            last in ChannelTags.languages -> language = ChannelTags.languages[last]
            else -> break
        }
        words.removeAt(words.lastIndex)
    }
    if (words.size > 1 && words[0] == "the" && words[1] != "cw") words.removeAt(0)
    // "Comedy Channel" is "Comedy"; a one-word name ("Golf Channel") needs the word.
    if (words.size > 2 && words.last() == "channel") words.removeAt(words.lastIndex)
    var label = leadingZeros.replace(unaccented(words.joinToString(" ")), "")
    val suffixCountry = trailing ?: "us".takeIf { label in explicitUsName }
    if (suffixCountry != null) {
        if (country != null && country != suffixCountry) return null
        country = suffixCountry
    }
    // Keep exact spelling equivalents separate from regional aliases.
    label = when (label) {
        "espn2", "espn 2" -> "espn2"
        "espnu", "espn u" -> "espnu"
        "espnews", "espnnews", "espn news" -> "espnews"
        "espn plus" -> "espn+"
        else -> label
    }
    if (country == "us") label = when (label) {
        "espn 1", "espn1", "espn usa" -> "espn"
        "fox news channel" -> "fox news"
        "fs1", "fox sports 1 us", "fox sports 1 usa" -> "fox sports 1"
        "fs2", "fox sports 2 us", "fox sports 2 usa" -> "fox sports 2"
        "nbc golf", "nbc golf channel" -> "golf channel"
        "cbs sports" -> if (usaSports && id in setOf("us-cbs sports network usa", "cbssportsnetwork.us")) {
            "cbs sports network"
        } else label
        else -> label
    }
    if (label.length < 2 || numbered.matches(label)) return null
    val localId = if (label in genericLocal || label.all { it.isDigit() }) id.ifBlank { channel.key } else null
    // "Sports1" and "Sports 1" are one name. "(FR)" on a French channel says nothing new. In
    // Canada it is a copy to try last (many channels there are only French, and providers mark
    // just some copies). Elsewhere it is another feed.
    var station = label.replace(" ", "")
    val other = language?.takeIf { it != mainLanguage(country) }
    val canadianFrench = country == "ca" && other == "fr"
    if (other != null && !canadianFrench) station = "$station $other~"
    return Identified(channel.key, StationName(station, notes, timeFeed, delay, localId), country, east, id,
        if (canadianFrench) "fr" else "")
}

internal expect fun stationCompatibilityText(text: String): String

/** Letters and their accents as separate characters. */
internal expect fun stationDecomposedText(text: String): String

/** A two-letter country code as its name in the device's language. */
internal expect fun stationCountryName(code: String): String
