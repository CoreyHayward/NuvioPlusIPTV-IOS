package com.nuvio.app.features.livetv.calendar

/**
 * Airing today without the shows you took off the Calendar. Applied as the list is shown, so
 * taking one off (or unhiding it) counts at once, without looking the day up again.
 */
internal fun airingNotHidden(entries: List<CalendarEntry>, hidden: List<CalendarHidden>): List<CalendarEntry> {
    if (hidden.isEmpty()) return entries
    val ids = hidden.mapTo(HashSet()) { it.id }
    return entries.filter { it.contentId !in ids && it.airingFollowId !in ids }
}
