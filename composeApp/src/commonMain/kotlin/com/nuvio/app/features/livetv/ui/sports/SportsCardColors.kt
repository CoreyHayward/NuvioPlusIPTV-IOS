package com.nuvio.app.features.livetv.ui.sports

import androidx.compose.ui.graphics.Color
import com.nuvio.app.features.livetv.sports.League
import com.nuvio.app.features.livetv.sports.TeamColors
import com.nuvio.app.features.livetv.sports.TeamInfo
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/*
 * The colours of the game cards, worked out the way the TV app does (its MuiCardMath.kt and MuiTheme.kt), so a team has
 * the same colour on both. Everything is done in OKLCH: "darker" never turns a colour into another one.
 */

/** The four card designs. The saved names are the TV app's: "gradient" was saved for everyone as the old default, so it means nobody picked one. */
internal enum class SportsCardStyle(val id: String) {
    SPLIT("split"), GRADIENT("color_fade"), STACKED("stacked"), TILES("tiles");

    companion object {
        fun of(id: String?): SportsCardStyle = entries.firstOrNull { it.id == id } ?: SPLIT
    }
}

/** Vivid colours for teams whose crest shows another colour than the feeds give. */
private val VIVID: List<Pair<Regex, Long>> = listOf(
    "arsenal" to 0xFFC71E27L, "chelsea" to 0xFF193B8BL, "sevilla" to 0xFFC5181DL, "valencia" to 0xFFE2821AL,
    "roma" to 0xFF851931L, "napoli" to 0xFF1899D2L, "lyon|lyonnais" to 0xFF1B4A9AL, "marseille" to 0xFF2C9ED3L,
).map { Regex("\\b(${it.first})\\b", RegexOption.IGNORE_CASE) to it.second }

/**
 * The one rule for a team's colour: the measured colour, then the feed's own colour that isn't black, white or grey (its
 * second colour when the first one is). Null: neither is known.
 */
internal fun knownTeamPaint(team: TeamInfo): Color? {
    VIVID.firstOrNull { it.first.containsMatchIn(team.name) }?.let { return Color(it.second) }
    val known = TeamColors.paint(team)
    if (!TeamColors.isReal(known)) return null
    fun coloured(rgb: Long): Boolean {
        val r = (rgb shr 16).toInt() and 255
        val g = (rgb shr 8).toInt() and 255
        val b = rgb.toInt() and 255
        return maxOf(r, g, b) - minOf(r, g, b) >= 24
    }
    return (known.color?.takeIf(::coloured) ?: known.altColor?.takeIf(::coloured))?.let { Color(it or 0xFF000000L) }
}

/** The leagues' official colours. */
private val OFFICIAL = mapOf(
    "soccer/fra.1" to 0xFF0033FFL,
    "soccer/eng.1" to 0xFF37003CL,
    "soccer/esp.1" to 0xFFFF4B44L,
    "soccer/ita.1" to 0xFF008FD7L,
    "soccer/ger.1" to 0xFFD20515L,
    "soccer/uefa.champions" to 0xFF0A1E5EL,
    "soccer/uefa.europa" to 0xFFF26B21L,
    "soccer/uefa.europa.conf" to 0xFF00A859L,
    "soccer/usa.1" to 0xFF13294BL,
    "soccer/usa.nwsl" to 0xFF1B2A5CL,
    "soccer/mex.1" to 0xFF0B7A3EL,
    "soccer/fifa.world" to 0xFF6B0F3AL,
    "soccer/eng.2" to 0xFF1B3A5CL,
    "soccer/eng.fa" to 0xFFB0102AL,
    "soccer/eng.league_cup" to 0xFF1F4E2EL,
    "soccer/sco.1" to 0xFF0B2B5BL,
    "basketball/nba" to 0xFF1D428AL,
    "basketball/wnba" to 0xFFE8531FL,
    "football/nfl" to 0xFF013369L,
    "hockey/nhl" to 0xFF2A2F3AL,
    "baseball/mlb" to 0xFF041E42L,
    "mma/ufc" to 0xFFD20A0AL,
    "mma/pfl" to 0xFF1E6FD9L,
    "racing/f1" to 0xFFE10600L,
    "racing/irl" to 0xFF0A4DA2L,
    "racing/nascar-premier" to 0xFF1A1A1AL,
    "golf/pga" to 0xFF0A2240L,
    "golf/lpga" to 0xFF0072BCL,
    "tennis/atp" to 0xFF0C2D57L,
    "tennis/wta" to 0xFF5B2A86L,
)

internal fun officialLeagueColor(l: League?): Color = l?.let { OFFICIAL[it.id] }?.let { Color(it) } ?: leagueColor(l)

/** Each side's colour for a band, tile or fade and the darker one it runs into, and the brighter run of Split's halves. */
internal class CardTones(val a0: Color, val a1: Color, val b0: Color, val b1: Color, val splitA: List<Color>, val splitB: List<Color>)

internal fun cardTones(a: Color, b: Color): CardTones {
    val (x, y) = pair(a, b, vivid = 1.05, lmin = 0.42, lmax = 0.58)
    val (s, t) = pair(a, b, vivid = 1.20, lmin = 0.42, lmax = 0.63)
    fun dark(c: Lch) = color((c.l - 0.14).coerceAtLeast(0.16), c.c * 0.85, c.h)
    fun run(c: Lch) = listOf(
        color((c.l + 0.21 * 0.75).coerceIn(0.36, 0.84), c.c * 1.05, c.h), color(c.l, c.c, c.h),
        color((c.l - 0.21 * 1.1).coerceIn(0.16, 0.68), c.c * 0.94, c.h),
    )
    return CardTones(color(x.l, x.c, x.h), dark(x), color(y.l, y.c, y.h), dark(y), run(s), run(t))
}

/** One team's colour on its own, as strong as on a card. */
internal fun cardTone(c: Color): Color = norm(c, vivid = 1.05, lmin = 0.42, lmax = 0.58).let { color(it.l, it.c, it.h) }

/** A second colour for a match with only one (tennis): the same one turned along the wheel. */
internal fun companion(c: Color): Color = lchOf(c).let { color(it.l, it.c, (it.h + 32.0) % 360.0) }

private class Lch(val l: Double, val c: Double, val h: Double)

private fun hueDist(a: Double, b: Double): Double { val d = abs(a - b) % 360.0; return min(d, 360.0 - d) }

/** One team's colour prepared for a card: vivid, inside the lightness range; a neutral one becomes a calm blue-grey. */
private fun norm(rgb: Color, vivid: Double, lmin: Double, lmax: Double): Lch {
    val x = lchOf(rgb)
    if (x.c < 0.032) return Lch((0.30 + 0.34 * x.l).coerceIn(0.32, 0.54), 0.014, 262.0)
    // Yellow turns to khaki when darkened, so it stays lighter.
    val w = max(0.0, 1.0 - hueDist(x.h, 98.0) / 56.0)
    val hi = lmax + 0.13 * w
    val lo = lmin + 0.08 * w
    val t = (x.l.coerceIn(0.18, 0.86) - 0.18) / (0.86 - 0.18)
    return Lch(lo + t * (hi - lo), (max(x.c, 0.12) * vivid).coerceIn(0.12 * 0.8, 0.25), (x.h - 10.0 * w + 360.0) % 360.0)
}

/** Two of the same family are pulled apart in lightness. */
private fun pair(a: Color, b: Color, vivid: Double, lmin: Double, lmax: Double): Pair<Lch, Lch> {
    val x = norm(a, vivid, lmin, lmax)
    val y = norm(b, vivid, lmin, lmax)
    if (x.c <= 0.04 || y.c <= 0.04 || hueDist(x.h, y.h) >= 26.0) return x to y
    return if (x.l >= y.l) Lch(x.l + 0.05, x.c, x.h) to Lch(y.l - 0.06, y.c, y.h) else Lch(x.l - 0.06, x.c, x.h) to Lch(y.l + 0.05, y.c, y.h)
}

private fun toLinear(v: Double) = if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
private fun toSrgb(v: Double) = if (v <= 0.0031308) v * 12.92 else 1.055 * v.pow(1 / 2.4) - 0.055

private fun lchOf(rgb: Color): Lch {
    val lr = toLinear(rgb.red.toDouble()); val lg = toLinear(rgb.green.toDouble()); val lb = toLinear(rgb.blue.toDouble())
    val l = cbrt(0.4122214708 * lr + 0.5363325363 * lg + 0.0514459929 * lb)
    val m = cbrt(0.2119034982 * lr + 0.6806995451 * lg + 0.1073969566 * lb)
    val s = cbrt(0.0883024619 * lr + 0.2817188376 * lg + 0.6299787005 * lb)
    val a = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
    val b = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
    val c = hypot(a, b)
    var h = atan2(b, a) * 180.0 / PI
    if (h < 0) h += 360.0
    return Lch(0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s, c, if (c < 1e-4) 0.0 else h)
}

private fun linear(L: Double, a: Double, b: Double): DoubleArray {
    val l = (L + 0.3963377774 * a + 0.2158037573 * b).let { it * it * it }
    val m = (L - 0.1055613458 * a - 0.0638541728 * b).let { it * it * it }
    val s = (L - 0.0894841775 * a - 1.2914855480 * b).let { it * it * it }
    return doubleArrayOf(
        4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
        -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
        -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s,
    )
}

/** A colour a screen can't show keeps its lightness and hue and loses strength. */
private fun color(l: Double, c: Double, h: Double): Color {
    val L = l.coerceIn(0.0, 1.0)
    val x = cos(h * PI / 180.0)
    val y = sin(h * PI / 180.0)
    fun at(chroma: Double) = linear(L, chroma * x, chroma * y)
    fun shows(v: DoubleArray) = v.all { it >= -0.0005 && it <= 1.0005 }
    var rgb = at(c)
    if (!shows(rgb)) {
        var lo = 0.0
        var hi = c
        repeat(13) { val mid = (lo + hi) / 2; if (shows(at(mid))) lo = mid else hi = mid }
        rgb = at(lo)
    }
    fun ch(v: Double) = toSrgb(v.coerceIn(0.0, 1.0)).coerceIn(0.0, 1.0).toFloat()
    return Color(ch(rgb[0]), ch(rgb[1]), ch(rgb[2]))
}
