package com.nuvio.app.features.livetv.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.livetv.sports.SportsDates

/**
 * For a guide block that starts [blockStart] along the scrolled row: keeps its text at the left edge
 * of what's on screen while the block's start is scrolled away, leaving at least [keep] for it.
 */
internal fun Modifier.stayInView(scroll: ScrollState, blockStart: Dp, keep: Dp = 80.dp): Modifier = composed {
    val startPx = with(LocalDensity.current) { blockStart.roundToPx() }
    // Only blocks cut off on the left are laid out again as the row scrolls.
    val hidden by remember(scroll, startPx) { derivedStateOf { (scroll.value - startPx).coerceAtLeast(0) } }
    layout { measurable, constraints ->
        val shift = if (constraints.hasBoundedWidth) hidden.coerceAtMost((constraints.maxWidth - keep.roundToPx()).coerceAtLeast(0)) else 0
        val placeable = measurable.measure(
            if (shift == 0) constraints
            else constraints.copy(minWidth = 0, maxWidth = constraints.maxWidth - shift)
        )
        layout(placeable.width + shift, placeable.height) { placeable.placeRelative(shift, 0) }
    }
}

private const val DAY_LONG_MS = 24L * 60 * 60 * 1000

/** "4:30 AM – 5:00 AM"; a show of a day or more names its days, or both ends would read the same. */
internal fun timeSpanText(startMs: Long, stopMs: Long, clock: (Long) -> String, day: (Long) -> String): String =
    if (stopMs - startMs < DAY_LONG_MS) clock(startMs) + " – " + clock(stopMs)
    else day(startMs) + " " + clock(startMs) + " – " + day(stopMs) + " " + clock(stopMs)

@Composable
internal fun programTimeSpan(startMs: Long, stopMs: Long): String {
    val start = formatClock(startMs)
    val stop = formatClock(stopMs)
    return timeSpanText(startMs, stopMs, clock = { if (it == startMs) start else stop }, day = SportsDates::dayLabel)
}

/** Ways to write a day-long show's times in its guide block, longest first. */
internal fun dayLongTimeChoices(
    startMs: Long, stopMs: Long, clock: (Long) -> String, day: (Long) -> String, weekday: (Long) -> String,
): List<String> = listOf(
    timeSpanText(startMs, stopMs, clock, day),
    weekday(startMs) + " " + clock(startMs) + " – " + weekday(stopMs) + " " + clock(stopMs),
    // The start alone, as other narrow blocks show: a part of the end would read as cut off.
    clock(startMs),
)

/** The first of [choices] that [fits]; the last, shortest one when none does. */
internal fun longestThatFits(choices: List<String>, fits: (String) -> Boolean): String =
    choices.firstOrNull(fits) ?: choices.last()

/** A day-long show's times in its block, written as fully as the room left on screen allows. */
@Composable
internal fun DayLongBlockTimes(startMs: Long, stopMs: Long, style: TextStyle, color: Color) {
    val start = formatClock(startMs)
    val stop = formatClock(stopMs)
    val choices = dayLongTimeChoices(
        startMs, stopMs, clock = { if (it == startMs) start else stop },
        day = SportsDates::dayLabel, weekday = SportsDates::weekdayLabel,
    )
    val measurer = rememberTextMeasurer()
    BoxWithConstraints {
        val room = constraints.maxWidth
        val text = longestThatFits(choices) { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width <= room }
        Text(text, style = style, color = color, maxLines = 1)
    }
}

/** Whether a show is long enough that its two clock times alone don't tell them apart. */
internal fun isDayLong(startMs: Long, stopMs: Long): Boolean = stopMs - startMs >= DAY_LONG_MS
