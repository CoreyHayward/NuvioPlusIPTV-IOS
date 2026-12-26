package com.nuvio.app.features.livetv.data

import com.nuvio.app.features.livetv.model.EpgAssignment
import com.nuvio.app.features.livetv.model.EpgProgram

/** What's on now and next on one channel. */
data class NowNext(val now: EpgProgram?, val next: EpgProgram?)

/** One guide update's listings, set aside by guide (its number in the update) and guide channel. */
internal interface GuideStage {
    fun add(guide: Int, channel: String, programs: List<EpgProgram>)

    /** Everything added for this guide channel, in the order it was added. */
    fun read(guide: Int, channel: String): List<EpgProgram>

    /** Throws the listings away. */
    fun close()
}

/** How many guide channels' listings are read back from a [GuideStage] and stored at a time. */
internal const val GUIDE_STORE_PART = 50

/**
 * The TV guide on the device, kept the TV app's way (its EpgDatabase): every listing is stored
 * after a guide update and only the hours needed are read back, so the guide opens straight away
 * however big it is.
 *
 * Tables (same columns and indices as the TV app's "livetv_guide.db"):
 *  - programs(ch, start, stop, title, descr, cat, ep, icon, year, people) with programs_ch_start,
 *    programs_stop and programs_start
 *  - auto(ch PRIMARY KEY, source, xmltv): the guide channel each playlist channel was matched to
 *  - meta(k PRIMARY KEY, v): the fingerprint of the guide stored
 */
internal expect object EpgStore {
    /** Replaces the whole guide (after a guide update), in one transaction. */
    fun replaceAll(fingerprint: String, programs: Map<String, List<EpgProgram>>, auto: Map<String, EpgAssignment>)

    /**
     * [replaceAll] for a guide too big to hold: [listings] is asked for a few of [channels] at a
     * time, with what's stored now for those of them in [keep] (between [keepFrom] and [keepTo]).
     * All in one transaction, so readers see the old guide until the new one is complete.
     */
    fun replaceInParts(
        fingerprint: String,
        channels: Collection<String>,
        auto: Map<String, EpgAssignment>,
        keep: Set<String>,
        keepFrom: Long,
        keepTo: Long,
        listings: (channels: List<String>, stored: Map<String, List<EpgProgram>>) -> Map<String, List<EpgProgram>>,
    )

    /** A scratch store on the device for one guide update's listings, so they aren't held in memory. */
    fun openStage(): GuideStage

    /** How many listings are on at any point in [fromMs, toMs). */
    fun countRange(fromMs: Long, toMs: Long): Long

    /** Replaces just these channels' listings and matches (Assign EPG). */
    fun replaceChannels(fingerprint: String, channels: Set<String>, programs: Map<String, List<EpgProgram>>, auto: Map<String, EpgAssignment>)

    /** What the stored guide was built from (null: nothing stored). */
    fun fingerprint(): String?

    /**
     * Listings on at any point in [fromMs, toMs): [light] leaves out descriptions and cast (several
     * times quicker to read); [channels] limits the read to those channels.
     */
    fun range(fromMs: Long, toMs: Long, light: Boolean = false, channels: Collection<String>? = null): Map<String, List<EpgProgram>>

    /** Full provider rows for a bounded coverage check; null means the stored guide could not be read. */
    fun rangeForGuideCoverage(fromMs: Long, toMs: Long, channels: Collection<String>): Map<String, List<EpgProgram>>?

    /** One channel's listings across [fromMs, toMs). */
    fun channelRange(ch: String, fromMs: Long, toMs: Long): List<EpgProgram>

    /** One show's full details (description, cast…). */
    fun program(ch: String, startMs: Long): EpgProgram?

    /**
     * Shows starting in [fromMs, toMs) and ending after [minStopMs] whose title (or, with
     * [inDescription], description) contains any of [words] (case-insensitive, 3+ letters). Up to
     * [limit] rows, with title, description and category only. For the Sports hub's channel search.
     */
    fun findByWords(fromMs: Long, toMs: Long, minStopMs: Long, words: Collection<String>, inDescription: Boolean = true, limit: Int = 4_000): List<Pair<String, EpgProgram>>

    /**
     * Sports: every listing starting in [fromMs, toMs) and still on after [minStopMs], one at a time,
     * read in a single pass (the caller picks out what it wants as the rows go by).
     */
    fun scanListings(fromMs: Long, toMs: Long, minStopMs: Long, requireComplete: Boolean = false, onRow: (ch: String, start: Long, stop: Long, title: String, descr: String?, cat: String?) -> Unit)

    /** Sports: the titles of the first and last listing of each of [channels] (which alphabets the guide uses). */
    fun forEachChannelTitle(channels: Collection<String>, onTitle: (String) -> Unit)

    /** What's on now and next for each of [channels] at [nowMs]. */
    fun nowNext(channels: Collection<String>, nowMs: Long): Map<String, NowNext>

    /** The guide channel each playlist channel was matched to. */
    fun autoMatches(): Map<String, EpgAssignment>

    /** Drops these channels' listings and matches. */
    fun deleteChannels(channels: Collection<String>)

    /** Drops listings that ended before [beforeMs]. Returns how many went. */
    fun purgeOlderThan(beforeMs: Long): Int

    /** Gives space left empty by deletions back to the system when there's a lot of it. */
    fun compact()

    /** Empties the guide. */
    fun clear()

    /** How many listings are stored. */
    fun count(): Long
}
