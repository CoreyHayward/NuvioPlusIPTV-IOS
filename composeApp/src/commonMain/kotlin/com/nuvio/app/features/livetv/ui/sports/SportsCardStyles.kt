package com.nuvio.app.features.livetv.ui.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.SportsBaseball
import androidx.compose.material.icons.filled.SportsBasketball
import androidx.compose.material.icons.filled.SportsCricket
import androidx.compose.material.icons.filled.SportsFootball
import androidx.compose.material.icons.filled.SportsGolf
import androidx.compose.material.icons.filled.SportsHockey
import androidx.compose.material.icons.filled.SportsMma
import androidx.compose.material.icons.filled.SportsMotorsports
import androidx.compose.material.icons.filled.SportsRugby
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.SportsTennis
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioProgressBar
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.livetv.sports.GameState
import com.nuvio.app.features.livetv.sports.League
import com.nuvio.app.features.livetv.sports.Side
import com.nuvio.app.features.livetv.sports.Sport
import com.nuvio.app.features.livetv.sports.SportsEvent
import com.nuvio.app.features.livetv.sports.SportsFollows
import com.nuvio.app.features.livetv.sports.SportsRepository
import com.nuvio.app.features.livetv.sports.Standing
import com.nuvio.app.features.livetv.sports.Standings
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.livetv_sports_you_follow_team
import org.jetbrains.compose.resources.stringResource

/*
 * The four game card designs (Split, Gradient, Stacked, Tiles) for every game card on the phone: Sports, My Sports' rows,
 * the big card, Home and Multiview's games. The TV app has the same four under the same saved names.
 */

/** The design picked in Sports settings. */
@Composable
internal fun sportsCardStyle(): SportsCardStyle {
    val settings by SportsRepository.settings.collectAsStateWithLifecycle()
    return SportsCardStyle.of(settings.cardDesign)
}

/** How big the middle of a card is drawn. */
internal enum class FaceSize(
    val logo: Dp, val bareLogo: Dp, val score: TextUnit, val nameSize: TextUnit, val band: Dp, val bandLogo: Dp, val bandScore: TextUnit, val tile: Dp, val tileScore: TextUnit, val icon: Dp,
) {
    /** As wide as the screen. */
    BIG(50.dp, 58.dp, 34.sp, 14.sp, 44.dp, 32.dp, 22.sp, 98.dp, 46.sp, 58.dp),
    /** A card in a row. */
    SMALL(36.dp, 42.dp, 23.sp, 12.sp, 34.dp, 24.dp, 17.sp, 76.dp, 32.sp, 42.dp),
    /** A poster-shaped card. */
    TALL(40.dp, 48.dp, 22.sp, 13.sp, 58.dp, 32.dp, 17.sp, 122.dp, 32.sp, 52.dp),
}

/** One team as the card shows it. [note]: its record; [extra]: what goes beside the name (the star, who has the ball). */
internal class FaceTeam(val name: String, val short: String, val note: String? = null, val extra: @Composable () -> Unit = {})

/** A card with no two teams. [rows]: the running order, when scores may be shown. */
internal class FaceEvent(val icon: ImageVector, val title: String, val detail: String?, val rows: List<Standing>, val league: String, val leagueShort: String)

// ------------------------------------------------------------------ what a card says

/** A cricket score without its overs and target: the game's page has those. */
private val OVERS = Regex("""\s*\([^)]*\bov\b[^)]*\)""")
private fun shortScore(score: String?): String = score?.replace(OVERS, "")?.takeIf { it.isNotBlank() } ?: "–"

private val NAME_ENDINGS = setOf("jr", "sr", "ii", "iii", "iv")

/** "Kyle Larson" -> "Larson", "Martin Truex Jr." -> "Truex": a card has room for one name. */
internal fun surname(name: String): String =
    name.trim().split(' ').filter { it.isNotBlank() }.lastOrNull { it.trimEnd('.').lowercase() !in NAME_ENDINGS } ?: name

private val EMPTY_WORDS = setOf("main card", "boxing", "ufc", "mma", "live", "fight card")
private val VERSUS = Regex("""\s+(?:vs\.?|v\.?)\s+""", RegexOption.IGNORE_CASE)
private val BEAT = Regex("""\s+def\.\s+""")

/** A second line that says something about this event, or null. */
internal fun usefulLine(line: String?, title: String): String? =
    line?.trim()?.takeIf { it.isNotEmpty() && !it.equals(title.trim(), true) && it.lowercase() !in EMPTY_WORDS }

/** A fight card: who is fighting, then the event's name (the TV app's rule). */
internal fun fightWords(ev: SportsEvent, subtitle: String?, hideScores: Boolean): Pair<String, String?> {
    val title = ev.title.trim()
    val colon = title.indexOf(": ")
    if (colon > 0 && VERSUS.containsMatchIn(title.substring(colon))) return title.substring(colon + 2).trim() to title.substring(0, colon).trim()
    if (VERSUS.containsMatchIn(title)) return title to usefulLine(subtitle, title)
    val bout = ev.standings.firstOrNull { VERSUS.containsMatchIn(it.name) || BEAT.containsMatchIn(it.name) }?.name ?: return title to usefulLine(subtitle, title)
    // A finished bout has its winner first: with scores hidden the names go in alphabetical order.
    val words = if (hideScores) (if (BEAT.containsMatchIn(bout)) BEAT else VERSUS).split(bout).map { it.trim() }.sorted().joinToString(" vs ") else bout
    return words to title
}

internal fun sportIcon(sport: Sport): ImageVector = when (sport) {
    Sport.FOOTBALL -> Icons.Filled.SportsSoccer
    Sport.AMERICAN_FOOTBALL -> Icons.Filled.SportsFootball
    Sport.BASKETBALL -> Icons.Filled.SportsBasketball
    Sport.HOCKEY -> Icons.Filled.SportsHockey
    Sport.BASEBALL -> Icons.Filled.SportsBaseball
    Sport.RUGBY, Sport.AUSSIE_RULES -> Icons.Filled.SportsRugby
    Sport.FIGHTING, Sport.WRESTLING -> Icons.Filled.SportsMma
    Sport.RACING -> Icons.Filled.SportsMotorsports
    Sport.GOLF -> Icons.Filled.SportsGolf
    Sport.TENNIS -> Icons.Filled.SportsTennis
    Sport.CRICKET -> Icons.Filled.SportsCricket
    else -> Icons.Filled.EmojiEvents
}

/** The two colours of a game's card: the teams', or the league's. The same rule as everywhere else ([teamColor]). */
@Composable
internal fun rememberCardTones(sides: List<Side>, league: League?): CardTones {
    val official = officialLeagueColor(league)
    val a = if (sides.size == 2 && league?.sport != Sport.TENNIS) teamColor(sides[0].team) else official
    val b = when {
        sides.size != 2 -> official
        league?.sport == Sport.TENNIS -> companion(official)
        else -> teamColor(sides[1].team)
    }
    return remember(a, b) { cardTones(a, b) }
}

// ------------------------------------------------------------------ backgrounds

private val GOLD = Color(0xFFF2B705)
private val STRIP = Color(0xD2080E22)
private val BOX = Color(0x80000000)
private val SOFT = Color(0xFFDBE2EE)
private const val PALE = 0.6f

private fun DrawScope.half(colors: List<Color>, from: Offset, to: Offset, points: List<Offset>) {
    val path = Path().apply {
        moveTo(points[0].x, points[0].y)
        for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
        close()
    }
    drawPath(path, Brush.linearGradient(colors, from, to))
}

/** What is behind a card: both teams' colours (Split, Gradient), or the theme's card colour with the bands or tiles on it. */
internal fun Modifier.gameCardBack(style: SportsCardStyle, tones: CardTones, card: Color, event: Boolean, tall: Boolean = false): Modifier = drawBehind {
    val turned = layoutDirection == LayoutDirection.Rtl && !tall
    val w = size.width
    val h = size.height
    fun x(v: Float) = if (turned) w - v else v
    drawRect(card)
    when (style) {
        SportsCardStyle.SPLIT -> when {
            tall -> {
                half(tones.splitA, Offset(w, 0f), Offset(0f, h * 0.53f), listOf(Offset.Zero, Offset(w, 0f), Offset(w, h * 0.47f), Offset(0f, h * 0.53f)))
                if (!event) half(tones.splitB, Offset(w, h * 0.47f), Offset(0f, h), listOf(Offset(0f, h * 0.53f), Offset(w, h * 0.47f), Offset(w, h), Offset(0f, h)))
                drawLine(GOLD, Offset(0f, h * 0.53f), Offset(w, h * 0.47f), 2.dp.toPx())
            }
            else -> {
                val top = if (event) 0.40f else 0.54f
                val low = if (event) 0.33f else 0.46f
                half(tones.splitA, Offset(x(w * top), 0f), Offset(x(0f), h), listOf(Offset(x(0f), 0f), Offset(x(w * top), 0f), Offset(x(w * low), h), Offset(x(0f), h)))
                if (!event) half(tones.splitB, Offset(x(w * top), 0f), Offset(x(w), h), listOf(Offset(x(w * top), 0f), Offset(x(w), 0f), Offset(x(w), h), Offset(x(w * low), h)))
                drawLine(GOLD, Offset(x(w * top), 0f), Offset(x(w * low), h), 2.dp.toPx())
            }
        }
        SportsCardStyle.GRADIENT -> {
            val stops = if (event) arrayOf(0f to tones.a0, 0.26f to tones.a1, 0.6f to card, 1f to card)
            else arrayOf(0f to tones.a0, 0.2f to tones.a1, 0.46f to card, 0.54f to card, 0.8f to tones.b1, 1f to tones.b0)
            drawRect(if (tall) Brush.verticalGradient(*stops) else Brush.horizontalGradient(*stops, startX = x(0f), endX = x(w)))
        }
        else -> Unit
    }
}

// ------------------------------------------------------------------ the middle of a card

internal fun Modifier.plate(style: SportsCardStyle, from: Color, to: Color, corner: Dp): Modifier =
    clip(RoundedCornerShape(corner)).background(if (style == SportsCardStyle.STACKED) Brush.horizontalGradient(listOf(from, to)) else Brush.verticalGradient(listOf(from, to)))

@Composable
private fun Name(text: String, size: TextUnit, modifier: Modifier = Modifier, color: Color = Color.White, lines: Int = 1, align: TextAlign? = null, weight: FontWeight = FontWeight.Bold) =
    Text(text, modifier, color = color, fontSize = size, lineHeight = size * 1.2f, fontWeight = weight, maxLines = lines, overflow = TextOverflow.Ellipsis, textAlign = align)

/** A score in one line; a long one (cricket, a Test match) in smaller letters. */
@Composable
private fun Score(text: String, size: TextUnit, room: Int, modifier: Modifier = Modifier) =
    Text(text, modifier, color = Color.White, fontSize = if (text.length > room) size * (room.toFloat() / text.length).coerceAtLeast(0.42f) else size, fontWeight = FontWeight.Black, maxLines = 1, softWrap = false)

/** The two teams in the picked design. [scores]: null while there is none to show; [paler]: the side that lost, or -1. */
@Composable
internal fun GameFace(
    style: SportsCardStyle, tones: CardTones, teams: List<FaceTeam>, scores: Pair<String, String>?, paler: Int, size: FaceSize,
    modifier: Modifier = Modifier, logo: @Composable (index: Int, size: Dp) -> Unit,
) {
    val tall = size == FaceSize.TALL
    fun seen(i: Int) = if (i == paler) PALE else 1f
    fun score(i: Int) = scores?.let { if (i == 0) it.first else it.second }
    when (style) {
        SportsCardStyle.STACKED -> Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            teams.forEachIndexed { i, t ->
                Row(
                    Modifier.fillMaxWidth().height(size.band).alpha(seen(i)).plate(style, if (i == 0) tones.a0 else tones.b0, if (i == 0) tones.a1 else tones.b1, 11.dp).padding(start = 8.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    logo(i, size.bandLogo)
                    val box: @Composable () -> Unit = {
                        score(i)?.let {
                            Box(Modifier.heightIn(min = size.band * (if (tall) 0.44f else 0.76f)).widthIn(min = size.band).clip(RoundedCornerShape(8.dp)).background(BOX).padding(horizontal = 7.dp), contentAlignment = Alignment.Center) { Score(it, size.bandScore, 7) }
                        }
                    }
                    if (tall) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) { Name(t.name, size.nameSize, Modifier.weight(1f, fill = false)); t.extra() }
                        box()
                    } else {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Name(t.name, size.nameSize * 1.12f, Modifier.weight(1f, fill = false))
                            t.extra()
                        }
                        t.note?.let { Name(it, 11.sp, color = SOFT, weight = FontWeight.Medium) }
                        box()
                    }
                }
            }
        }
        SportsCardStyle.TILES -> Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            teams.forEachIndexed { i, t ->
                Column(
                    Modifier.weight(1f).height(size.tile).alpha(seen(i)).plate(style, if (i == 0) tones.a0 else tones.b0, if (i == 0) tones.a1 else tones.b1, 12.dp).padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                ) {
                    val n = score(i)
                    if (n == null) {
                        logo(i, size.bareLogo)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) { Name(t.short, size.nameSize); t.extra() }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) { logo(i, size.bandLogo * 0.85f); Name(t.short, size.nameSize); if (!tall) t.extra() }
                        if (tall) t.extra()
                        Score(n, size.tileScore, if (tall) 3 else 4)
                    }
                    if (size == FaceSize.BIG) t.note?.let { Name(it, 10.sp, color = SOFT, weight = FontWeight.Medium) }
                }
            }
        }
        else -> {
            val split = style == SportsCardStyle.SPLIT
            val side: @Composable (Int, Modifier) -> Unit = { i, m ->
                val t = teams[i]
                Column(m.alpha(seen(i)), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    logo(i, if (scores == null) size.bareLogo else size.logo)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Name(t.name, size.nameSize, Modifier.weight(1f, fill = false), align = TextAlign.Center)
                        t.extra()
                    }
                    t.note?.let { Name(it, 10.sp, color = SOFT, weight = FontWeight.Medium) }
                }
            }
            val middle: @Composable () -> Unit = {
                if (scores != null) {
                    // A long score gives its letters up before the names do.
                    val room = if (size == FaceSize.BIG) 4 else 3
                    Row(
                        Modifier.testTag("sports_score_box").let { if (split) it.clip(RoundedCornerShape(12.dp)).background(Color(0xE6080E22)).padding(horizontal = 11.dp, vertical = 4.dp) else it },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (split) 5.dp else 7.dp),
                    ) {
                        val letters = if (split) size.score * 0.85f else size.score
                        Score(scores.first, letters, room, Modifier.alpha(seen(0)))
                        Text("-", color = Color(0xFFAAB4C5), fontSize = letters * 0.7f)
                        Score(scores.second, letters, room, Modifier.alpha(seen(1)))
                    }
                } else if (!split) Text("vs", color = Color(0xFFC6CFDD), fontSize = size.score * 0.55f, fontWeight = FontWeight.Bold)
            }
            if (tall) Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                side(0, Modifier.fillMaxWidth()); Box(Modifier.heightIn(min = 14.dp), contentAlignment = Alignment.Center) { middle() }; side(1, Modifier.fillMaxWidth())
            } else Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                side(0, Modifier.weight(1f)); middle(); side(1, Modifier.weight(1f))
            }
        }
    }
}

/** A race, a golf tournament or a fight card in the picked design. */
@Composable
internal fun EventFace(style: SportsCardStyle, tones: CardTones, event: FaceEvent, size: FaceSize, modifier: Modifier = Modifier) {
    val tall = size == FaceSize.TALL
    val big = size == FaceSize.BIG
    val title = if (big) 17.sp else 14.sp
    val line = if (big) 14.sp else 12.sp
    val icon: @Composable (Dp) -> Unit = { Icon(event.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(it)) }
    val words: @Composable ColumnScope.(TextAlign) -> Unit = { align ->
        Name(event.title, title, lines = 2, align = align, weight = FontWeight.ExtraBold)
        event.detail?.let { Name(it, line, color = SOFT, align = align, weight = FontWeight.Medium) }
    }
    when (style) {
        SportsCardStyle.STACKED -> Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            val lead = event.rows.size >= 2
            for (i in 0..1) Row(
                Modifier.fillMaxWidth().heightIn(min = size.band).plate(style, if (i == 0) tones.a0 else tones.a1, tones.a1, 11.dp).padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                if (lead) {
                    val r = event.rows[i]
                    Name(r.pos, size.bandScore, weight = FontWeight.Black)
                    Name(r.name, size.nameSize * 1.12f, Modifier.weight(1f))
                    r.detail?.takeIf { it.isNotBlank() }?.let { Box(Modifier.clip(RoundedCornerShape(8.dp)).background(BOX).padding(horizontal = 8.dp, vertical = 4.dp)) { Name(it, line, weight = FontWeight.ExtraBold) } }
                } else if (i == 0) {
                    icon(size.bandLogo)
                    Name(if (tall) event.leagueShort else event.title, title, Modifier.weight(1f), lines = 2, weight = FontWeight.ExtraBold)
                } else if (tall) Column(Modifier.weight(1f)) { words(TextAlign.Start) }
                else Name(event.detail ?: event.league, line, Modifier.weight(1f).padding(start = size.bandLogo + 9.dp), color = SOFT, weight = FontWeight.Medium)
            }
        }
        SportsCardStyle.TILES -> Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val centred = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
            Column(Modifier.weight(if (tall) 1f else 0.7f).height(size.tile).plate(style, tones.a0, tones.a1, 12.dp).padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = centred) {
                icon(size.icon * 0.85f)
                Name(event.leagueShort, line, weight = FontWeight.ExtraBold)
            }
            Column(Modifier.weight(1f).height(size.tile).plate(style, tones.a1, tones.a1, 12.dp).padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = centred) {
                val first = event.rows.firstOrNull()
                if (first == null) words(TextAlign.Center) else {
                    Score(first.detail?.takeIf { it.isNotBlank() } ?: Standings.ordinal(1), size.tileScore * 0.8f, 5)
                    Name(first.name, size.nameSize)
                }
            }
        }
        else -> {
            val order: @Composable ColumnScope.() -> Unit = {
                event.rows.take(3).forEachIndexed { i, r ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val color = if (i == 0) Color.White else SOFT
                        val weight = if (i == 0) FontWeight.Bold else FontWeight.Medium
                        Name(r.pos, line, color = Color(0xFFAAB4C5), weight = FontWeight.Medium)
                        Name(r.name, line, Modifier.weight(1f), color = color, weight = weight)
                        r.detail?.takeIf { it.isNotBlank() }?.let { Name(it, line, color = color, weight = weight) }
                    }
                }
            }
            if (tall) Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(22.dp)) {
                icon(size.icon)
                Column(Modifier.fillMaxWidth().heightIn(min = 54.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) { if (event.rows.isNotEmpty()) order() else words(TextAlign.Center) }
            } else Row(modifier.fillMaxWidth().heightIn(min = size.icon + 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(0.36f), contentAlignment = Alignment.Center) { icon(size.icon) }
                Column(Modifier.weight(0.64f).padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) { if (event.rows.isNotEmpty()) order() else words(TextAlign.Start) }
            }
        }
    }
}

// ------------------------------------------------------------------ a whole card

/**
 * A card in the picked design: [header] and [footer] around the game (or race, or fight card). On Split they sit on dark
 * strips, because the teams' colours run the whole height of the card.
 */
@Composable
internal fun StyledGameCard(
    ev: SportsEvent, league: League?, sides: List<Side>, hideScores: Boolean, size: FaceSize, modifier: Modifier = Modifier,
    follows: SportsFollows? = null,
    /** Whether a team's record goes beside it. */
    records: Boolean = false,
    progress: Float? = null,
    /** The room given is taller than the card needs: the game goes in the middle of it. */
    fills: Boolean = false,
    header: @Composable RowScope.() -> Unit,
    footer: (@Composable RowScope.() -> Unit)?,
) {
    val style = sportsCardStyle()
    val tones = rememberCardTones(sides, league)
    val two = sides.size == 2
    val tall = size == FaceSize.TALL
    val strip = if (style == SportsCardStyle.SPLIT && two) STRIP else Color.Transparent
    val plates = style == SportsCardStyle.STACKED || style == SportsCardStyle.TILES
    val edge = if (size == FaceSize.BIG) 12.dp else 9.dp
    Column(modifier.gameCardBack(style, tones, MaterialTheme.nuvio.colors.surface, event = !two, tall = tall)) {
        Row(Modifier.fillMaxWidth().background(strip).padding(horizontal = edge, vertical = if (size == FaceSize.BIG) 8.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6), content = header)
        Box(
            Modifier.fillMaxWidth().let { if (fills) it.weight(1f) else it }.padding(horizontal = if (plates) edge * 0.7f else edge, vertical = if (plates) 1.dp else 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (two) SidesFace(style, tones, ev, league, sides, hideScores, size, follows, records)
            else EventFace(style, tones, faceEvent(ev, league, hideScores), size)
        }
        if (footer != null) Row(Modifier.fillMaxWidth().background(strip).padding(horizontal = edge, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8), content = footer)
        if (progress != null) Box(Modifier.fillMaxWidth().background(strip).padding(start = edge, end = edge, bottom = 8.dp)) { NuvioProgressBar(progress = progress, height = NuvioTokens.Space.s3) }
    }
}

/** The two teams of [ev] with what goes beside their names. */
@Composable
private fun SidesFace(
    style: SportsCardStyle, tones: CardTones, ev: SportsEvent, league: League?, sides: List<Side>, hideScores: Boolean, size: FaceSize, follows: SportsFollows?, records: Boolean,
) {
    val sport = league?.sport ?: Sport.OTHER
    val scores = if (ev.hasScore && !hideScores) shortScore(sides[0].score) to shortScore(sides[1].score) else null
    // Who lost is only shown together with the score.
    val paler = if (scores == null || ev.state != GameState.POST || sides[0].winner == sides[1].winner) -1 else if (sides[0].winner) 1 else 0
    val teams = sides.map { s ->
        val abbr = s.team.abbr.ifBlank { surname(s.team.name).take(3).uppercase() }
        FaceTeam(s.rankedName, s.rankedName.removeSuffix(s.team.name) + abbr, s.record?.takeIf { records && it.isNotBlank() }) {
            if (follows?.followsTeam(ev.leagueId, s.team.id) == true) Icon(Icons.Filled.Star, contentDescription = stringResource(Res.string.livetv_sports_you_follow_team), tint = Color(0xFFF5C400), modifier = Modifier.size(NuvioTokens.Icon.xs))
            OffenseMarker(s, sport, !hideScores && ev.state == GameState.LIVE)
        }
    }
    GameFace(style, tones, teams, scores, paler, size) { i, at -> FaceLogo(sides[i], sport, at) }
}

@Composable
private fun faceEvent(ev: SportsEvent, league: League?, hideScores: Boolean): FaceEvent {
    val sport = league?.sport ?: Sport.OTHER
    val ordered = sport != Sport.FIGHTING && sport != Sport.WRESTLING && sport != Sport.TENNIS
    val rows = if (hideScores || !ordered || ev.state == GameState.PRE) emptyList() else ev.standings.take(3).map { it.copy(name = surname(it.name)) }
    val subtitle = ev.displaySubtitle() ?: ev.displayNote()
    val headline = eventHeadline(ev, league)
    val (title, detail) = if (sport == Sport.FIGHTING) fightWords(ev, subtitle, hideScores) else headline to usefulLine(subtitle, headline)
    return FaceEvent(sportIcon(sport), title, detail, rows, league?.name.orEmpty(), league?.short.orEmpty())
}

/** A team's crest, or a tennis player's initials. */
@Composable
private fun FaceLogo(side: Side, sport: Sport, size: Dp) {
    if (sport != Sport.TENNIS) { TeamLogo(side.team, size); return }
    val words = side.team.name.split(' ', '-').filter { w -> w.firstOrNull()?.isLetter() == true }
    val initials = words.firstOrNull()?.take(1).orEmpty() + (if (words.size > 1) words.last().take(1) else "")
    Box(Modifier.size(size).clip(CircleShape).background(Color(0xFFF5F7FA)), contentAlignment = Alignment.Center) {
        Text(initials.uppercase(), color = Color(0xFF1B2230), fontSize = (size.value * 0.36f).sp, fontWeight = FontWeight.Black)
    }
}
