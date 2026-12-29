package com.nuvio.app.features.livetv.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.nuvio.app.features.livetv.model.EpgAssignment
import com.nuvio.app.features.livetv.model.EpgProgram

internal actual object EpgStore {
    private const val DB_NAME = "livetv_guide.db"
    private const val DB_VERSION = 4

    /**
     * The longest a single show is taken to run, for reading a stretch of the guide by start time.
     * Past a whole day: guides use day-long blocks.
     */
    private const val MAX_SHOW_MS = 26L * 60 * 60 * 1000

    private var helper: Helper? = null
    private var context: Context? = null
    private val autoMatchCommitLock = Any()
    private var autoMatchRevision = 0L

    fun initialize(context: Context) {
        this.context = context.applicationContext
        if (helper == null) helper = Helper(context.applicationContext)
    }

    private class Helper(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {
        init {
            // Readers don't wait for writers: the guide stays readable while an update is stored.
            setWriteAheadLoggingEnabled(true)
        }

        override fun onCreate(db: SQLiteDatabase) {
            createPrograms(db)
            createIndices(db)
            db.execSQL("CREATE TABLE auto (ch TEXT PRIMARY KEY, source TEXT NOT NULL, xmltv TEXT NOT NULL)")
            db.execSQL("CREATE TABLE meta (k TEXT PRIMARY KEY, v TEXT)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) {
                runCatching { db.execSQL("CREATE INDEX IF NOT EXISTS programs_start ON programs(start)") }
                    .onFailure {
                        db.execSQL("DROP TABLE IF EXISTS programs")
                        db.execSQL("DROP TABLE IF EXISTS auto")
                        db.execSQL("DROP TABLE IF EXISTS meta")
                        onCreate(db)
                    }
            }
            if (oldVersion < 4) {
                val columns = db.rawQuery("PRAGMA table_info(programs)", null).use { c ->
                    buildSet { while (c.moveToNext()) add(c.getString(1)) }
                }
                if ("stalker_program" !in columns) db.execSQL("ALTER TABLE programs ADD COLUMN stalker_program TEXT")
                if ("stalker_archive" !in columns) db.execSQL("ALTER TABLE programs ADD COLUMN stalker_archive INTEGER NOT NULL DEFAULT 0")
                if ("stalker_source" !in columns) db.execSQL("ALTER TABLE programs ADD COLUMN stalker_source TEXT")
            }
        }
    }

    private fun createPrograms(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE programs (
                ch TEXT NOT NULL, start INTEGER NOT NULL, stop INTEGER NOT NULL, title TEXT NOT NULL,
                descr TEXT, cat TEXT, ep TEXT, icon TEXT, year INTEGER, people TEXT, stalker_program TEXT, stalker_archive INTEGER NOT NULL DEFAULT 0, stalker_source TEXT)"""
        )
    }

    private fun createIndices(db: SQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS programs_ch_start ON programs(ch, start)")
        db.execSQL("CREATE INDEX IF NOT EXISTS programs_stop ON programs(stop)")
        db.execSQL("CREATE INDEX IF NOT EXISTS programs_start ON programs(start)")
    }

    private val writable: SQLiteDatabase get() = (helper ?: error("EpgStore not initialized")).writableDatabase
    private val readable: SQLiteDatabase? get() = helper?.readableDatabase

    /**
     * Runs a read again when it fails part way: a big read comes back in pieces, and a guide update
     * landing between pieces made the next piece fail ("Couldn't read row … from CursorWindow"),
     * closing the app. After a few tries it gives [empty] for now rather than closing.
     */
    private inline fun <T> reread(empty: T, block: () -> T): T {
        repeat(READ_TRIES) { attempt ->
            try {
                return block()
            } catch (e: IllegalStateException) {
            } catch (e: android.database.sqlite.SQLiteException) {
            }
            if (attempt < READ_TRIES - 1) Thread.sleep(READ_RETRY_MS)
        }
        return empty
    }

    private const val STAGE_DB = "livetv_guide_stage.db"
    private const val STAGE_COLUMNS = "ch TEXT NOT NULL, start INTEGER NOT NULL, stop INTEGER NOT NULL, title TEXT NOT NULL, " +
        "descr TEXT, cat TEXT, ep TEXT, icon TEXT, year INTEGER, people TEXT, stalker_program TEXT, stalker_archive INTEGER NOT NULL, stalker_source TEXT"
    private const val READ_TRIES = 3
    private const val READ_RETRY_MS = 150L
    /** Guide rows read per page when going through the whole guide. */
    private const val SCAN_PAGE = 500

    private inline fun <T> tx(db: SQLiteDatabase, changesAutoMatches: Boolean = false, block: () -> T): T {
        db.beginTransaction()
        try {
            return block().also { db.setTransactionSuccessful() }
        } finally {
            if (changesAutoMatches) {
                synchronized(autoMatchCommitLock) {
                    try {
                        db.endTransaction()
                    } finally {
                        autoMatchRevision++
                    }
                }
            } else db.endTransaction()
        }
    }

    private fun insertAll(db: SQLiteDatabase, programs: Map<String, List<EpgProgram>>) {
        val stmt = db.compileStatement(
            "INSERT INTO programs (ch, start, stop, title, descr, cat, ep, icon, year, people, stalker_program, stalker_archive, stalker_source) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)"
        )
        programs.forEach { (ch, list) ->
            list.forEach { p ->
                stmt.clearBindings()
                bindProgram(stmt, 1, ch, p)
                stmt.executeInsert()
            }
        }
    }

    /** Binds a listing's thirteen columns, the first at [at]. */
    private fun bindProgram(stmt: android.database.sqlite.SQLiteStatement, at: Int, ch: String, p: EpgProgram) {
        fun text(column: Int, value: String?) = if (value == null) stmt.bindNull(at + column) else stmt.bindString(at + column, value)
        text(0, ch)
        stmt.bindLong(at + 1, p.startMs)
        stmt.bindLong(at + 2, p.stopMs)
        text(3, p.title)
        text(4, p.description)
        text(5, p.category)
        text(6, p.episode)
        text(7, p.icon)
        p.year?.let { stmt.bindLong(at + 8, it.toLong()) } ?: stmt.bindNull(at + 8)
        text(9, p.people.takeIf { it.isNotEmpty() }?.joinToString("\u001F"))
        text(10, p.stalkerProgramId)
        stmt.bindLong(at + 11, if (p.stalkerArchiveAvailable) 1L else 0L)
        text(12, p.stalkerSourceIdentity)
    }

    /** A listing from a query of all thirteen columns, in table order. */
    private fun fullRow(c: android.database.Cursor, sourceIdentities: HashMap<String, String>) = EpgProgram(
        startMs = c.getLong(1),
        stopMs = c.getLong(2),
        title = c.getString(3),
        description = if (c.isNull(4)) null else c.getString(4),
        category = if (c.isNull(5)) null else c.getString(5),
        episode = if (c.isNull(6)) null else c.getString(6),
        icon = if (c.isNull(7)) null else c.getString(7),
        year = if (c.isNull(8)) null else c.getInt(8),
        people = if (c.isNull(9)) emptyList() else c.getString(9).split('\u001F'),
        stalkerProgramId = if (c.isNull(10)) null else c.getString(10),
        stalkerArchiveAvailable = c.getInt(11) != 0,
        stalkerSourceIdentity = if (c.isNull(12)) null else c.getString(12).let { sourceIdentities.getOrPut(it) { it } }
    )

    private fun putAuto(db: SQLiteDatabase, auto: Map<String, EpgAssignment>) {
        auto.forEach { (ch, a) ->
            db.insertWithOnConflict("auto", null, ContentValues().apply {
                put("ch", ch); put("source", a.sourceId); put("xmltv", a.xmltvId)
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    private fun putFingerprint(db: SQLiteDatabase, fingerprint: String) {
        db.insertWithOnConflict("meta", null, ContentValues().apply { put("k", "fingerprint"); put("v", fingerprint) }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    actual fun replaceAll(fingerprint: String, programs: Map<String, List<EpgProgram>>, auto: Map<String, EpgAssignment>) {
        val db = writable
        tx(db, changesAutoMatches = true) {
            db.execSQL("DROP INDEX IF EXISTS programs_ch_start")
            db.execSQL("DROP INDEX IF EXISTS programs_stop")
            db.execSQL("DROP INDEX IF EXISTS programs_start")
            db.delete("programs", null, null)
            db.delete("auto", null, null)
            insertAll(db, programs)
            putAuto(db, auto)
            createIndices(db)
            putFingerprint(db, fingerprint)
        }
    }

    actual fun replaceInParts(
        fingerprint: String,
        channels: Collection<String>,
        auto: Map<String, EpgAssignment>,
        keep: Set<String>,
        keepFrom: Long,
        keepTo: Long,
        listings: (channels: List<String>, stored: Map<String, List<EpgProgram>>) -> Map<String, List<EpgProgram>>,
    ) {
        val db = writable
        tx(db, changesAutoMatches = true) {
            // The old listings stay in their own table (with its channel index) to be read from.
            db.execSQL("DROP INDEX IF EXISTS programs_stop")
            db.execSQL("DROP INDEX IF EXISTS programs_start")
            db.execSQL("ALTER TABLE programs RENAME TO programs_old")
            createPrograms(db)
            channels.chunked(GUIDE_STORE_PART).forEach { part ->
                val kept = part.filter { it in keep }
                val stored = if (kept.isEmpty()) emptyMap()
                    else rangeOnce(keepFrom, keepTo, light = false, channels = kept, table = "programs_old", db = db)
                insertAll(db, listings(part, stored))
            }
            db.execSQL("DROP TABLE programs_old")
            db.delete("auto", null, null)
            putAuto(db, auto)
            createIndices(db)
            putFingerprint(db, fingerprint)
        }
    }

    actual fun openStage(): GuideStage {
        val app = context ?: error("EpgStore not initialized")
        // One update runs at a time: anything left by one that was cut off goes first.
        app.deleteDatabase(STAGE_DB)
        return Stage(app, app.openOrCreateDatabase(STAGE_DB, Context.MODE_PRIVATE, null))
    }

    private class Stage(private val app: Context, private val db: SQLiteDatabase) : GuideStage {
        init {
            // Scratch data: no need to survive the app closing.
            db.rawQuery("PRAGMA synchronous = OFF", null).use { it.moveToFirst() }
            db.execSQL("CREATE TABLE staged (guide INTEGER NOT NULL, $STAGE_COLUMNS)")
            db.execSQL("CREATE INDEX staged_channel ON staged(guide, ch)")
        }

        override fun add(guide: Int, channel: String, programs: List<EpgProgram>) {
            db.beginTransaction()
            try {
                db.compileStatement("INSERT INTO staged VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)").use { stmt ->
                    programs.forEach { p ->
                        stmt.clearBindings()
                        stmt.bindLong(1, guide.toLong())
                        bindProgram(stmt, 2, channel, p)
                        stmt.executeInsert()
                    }
                }
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        }

        override fun read(guide: Int, channel: String): List<EpgProgram> {
            val identities = HashMap<String, String>()
            return db.rawQuery(
                "SELECT ch, start, stop, title, descr, cat, ep, icon, year, people, stalker_program, stalker_archive, stalker_source FROM staged WHERE guide = ? AND ch = ? ORDER BY rowid",
                arrayOf(guide.toString(), channel)
            ).use { c ->
                val out = ArrayList<EpgProgram>(c.count)
                while (c.moveToNext()) out += fullRow(c, identities)
                out
            }
        }

        override fun close() {
            db.close()
            app.deleteDatabase(STAGE_DB)
        }
    }

    actual fun countRange(fromMs: Long, toMs: Long): Long {
        val db = readable ?: return 0L
        return db.rawQuery(
            "SELECT COUNT(*) FROM programs WHERE start >= ? AND start < ? AND stop > ?",
            arrayOf((fromMs - MAX_SHOW_MS).toString(), toMs.toString(), fromMs.toString())
        ).use { if (it.moveToFirst()) it.getLong(0) else 0L }
    }

    actual fun replaceChannels(fingerprint: String, channels: Set<String>, programs: Map<String, List<EpgProgram>>, auto: Map<String, EpgAssignment>) {
        val db = writable
        tx(db, changesAutoMatches = true) {
            channels.forEach { ch ->
                db.delete("programs", "ch = ?", arrayOf(ch))
                db.delete("auto", "ch = ?", arrayOf(ch))
            }
            insertAll(db, programs.filterKeys { it in channels })
            putAuto(db, auto.filterKeys { it in channels })
            putFingerprint(db, fingerprint)
        }
    }

    actual fun fingerprint(): String? {
        val db = readable ?: return null
        return db.rawQuery("SELECT v FROM meta WHERE k = 'fingerprint'", null).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
        }
    }

    actual fun range(fromMs: Long, toMs: Long, light: Boolean, channels: Collection<String>?): Map<String, List<EpgProgram>> =
        reread(emptyMap()) { rangeOnce(fromMs, toMs, light, channels) }

    actual fun rangeForGuideCoverage(fromMs: Long, toMs: Long, channels: Collection<String>): Map<String, List<EpgProgram>>? {
        if (helper == null) return null
        return reread<Map<String, List<EpgProgram>>?>(null) {
            rangeOnce(fromMs, toMs, light = false, channels = channels, includeLongBlocks = true)
        }
    }

    private fun rangeOnce(
        fromMs: Long,
        toMs: Long,
        light: Boolean,
        channels: Collection<String>?,
        includeLongBlocks: Boolean = false,
        table: String = "programs",
        db: SQLiteDatabase? = readable,
    ): Map<String, List<EpgProgram>> {
        if (db == null) return emptyMap()
        val out = HashMap<String, ArrayList<EpgProgram>>()
        // The startup light range reads every channel and is kept in memory by the repository.
        // Viewport reads already limit the channels, so don't allocate a cache for each scroll.
        val strings = if (light && channels == null) GuideStrings() else null
        // A guide import normally has just one identity per provider, shared by all its rows.
        val sourceIdentities = HashMap<String, String>()
        val columns = if (light) "ch, start, stop, title, ep, icon, stalker_program, stalker_archive, stalker_source" else "ch, start, stop, title, descr, cat, ep, icon, year, people, stalker_program, stalker_archive, stalker_source"
        // Coverage must also see all-day provider blocks that started before the grid's usual
        // lookback. It only takes this path on a bounded list of guide channel keys.
        val timeArgs = if (includeLongBlocks) listOf(toMs.toString(), fromMs.toString())
            else listOf((fromMs - MAX_SHOW_MS).toString(), toMs.toString(), fromMs.toString())
        val earliestStart = if (includeLongBlocks) "" else "start >= ? AND "
        fun read(chFilter: String, chArgs: List<String>) {
            val sql = "SELECT $columns FROM $table WHERE $chFilter ${earliestStart}start < ? AND stop > ?"
            db.rawQuery(sql, (chArgs + timeArgs).toTypedArray()).use { c ->
                while (c.moveToNext()) {
                    val p = if (light) EpgProgram(
                        startMs = c.getLong(1),
                        stopMs = c.getLong(2),
                        title = c.getString(3).let { strings?.reuse(it) ?: it },
                        episode = if (c.isNull(4)) null else c.getString(4).let { strings?.reuse(it) ?: it },
                        icon = if (c.isNull(5)) null else c.getString(5).let { strings?.reuse(it) ?: it },
                        stalkerProgramId = if (c.isNull(6)) null else c.getString(6),
                        stalkerArchiveAvailable = c.getInt(7) != 0,
                        stalkerSourceIdentity = if (c.isNull(8)) null else c.getString(8).let { sourceIdentities.getOrPut(it) { it } }
                    ) else fullRow(c, sourceIdentities)
                    out.getOrPut(c.getString(0)) { ArrayList() } += p
                }
            }
        }
        if (channels != null) {
            channels.distinct().chunked(400).forEach { part ->
                read("ch IN (" + part.joinToString(",") { "?" } + ") AND", part)
            }
        } else {
            read("", emptyList())
        }
        out.values.forEach { l -> l.sortBy { it.startMs } }
        return out
    }

    actual fun channelRange(ch: String, fromMs: Long, toMs: Long): List<EpgProgram> =
        range(fromMs, toMs, light = false, channels = listOf(ch))[ch].orEmpty()

    actual fun program(ch: String, startMs: Long): EpgProgram? =
        range(startMs, startMs + 1, light = false, channels = listOf(ch))[ch]?.firstOrNull { it.startMs == startMs }

    actual fun findByWords(fromMs: Long, toMs: Long, minStopMs: Long, words: Collection<String>, inDescription: Boolean, limit: Int): List<Pair<String, EpgProgram>> =
        reread(emptyList()) { findByWordsOnce(fromMs, toMs, minStopMs, words, inDescription, limit) }

    private fun findByWordsOnce(fromMs: Long, toMs: Long, minStopMs: Long, words: Collection<String>, inDescription: Boolean, limit: Int): List<Pair<String, EpgProgram>> {
        val db = readable ?: return emptyList()
        val clean = words.map { it.trim() }.filter { it.length >= 3 }.distinct()
        if (clean.isEmpty()) return emptyList()
        val out = ArrayList<Pair<String, EpgProgram>>()
        val sourceIdentities = HashMap<String, String>()
        val seen = HashSet<String>()
        clean.chunked(if (inDescription) 180 else 360).forEach { part ->
            if (out.size >= limit) return@forEach
            val conds = part.flatMap {
                if (inDescription) listOf("title LIKE ? ESCAPE '\\'", "descr LIKE ? ESCAPE '\\'") else listOf("title LIKE ? ESCAPE '\\'")
            }.joinToString(" OR ")
            val args = listOf(fromMs.toString(), toMs.toString(), minStopMs.toString()) +
                part.flatMap { w -> if (inDescription) listOf(likePattern(w), likePattern(w)) else listOf(likePattern(w)) }
            // LIKE alone settles plain words; the others are looked at again below.
            val check = part.any { w -> w.any { it.code >= 128 } }
            val sql = "SELECT ch, start, stop, title, descr, cat, stalker_program, stalker_archive, stalker_source FROM programs WHERE start >= ? AND start < ? AND stop > ? AND ($conds)" +
                // Rows looked at again below may drop out, so those aren't limited here.
                (if (check) "" else " LIMIT ${limit - out.size}")
            db.rawQuery(sql, args.toTypedArray()).use { c ->
                while (out.size < limit && c.moveToNext()) {
                    if (check && part.none { w ->
                            c.getString(3).contains(w, ignoreCase = true) ||
                                (inDescription && !c.isNull(4) && c.getString(4).contains(w, ignoreCase = true))
                        }) continue
                    val ch = c.getString(0)
                    val start = c.getLong(1)
                    if (!seen.add("$ch|$start")) continue
                    out += ch to EpgProgram(
                        startMs = start,
                        stopMs = c.getLong(2),
                        title = c.getString(3),
                        description = if (c.isNull(4)) null else c.getString(4),
                        category = if (c.isNull(5)) null else c.getString(5),
                        stalkerProgramId = if (c.isNull(6)) null else c.getString(6),
                        stalkerArchiveAvailable = c.getInt(7) != 0,
                        stalkerSourceIdentity = if (c.isNull(8)) null else c.getString(8).let { sourceIdentities.getOrPut(it) { it } }
                    )
                }
            }
        }
        return out
    }

    /**
     * [text] anywhere in a value, as a LIKE pattern. SQLite only ignores case for A-Z ("é" doesn't find "É"), so every
     * other character matches anything here and the caller checks the value.
     */
    private fun likePattern(text: String): String = buildString {
        append('%')
        var i = 0
        while (i < text.length) {
            val c = text.codePointAt(i)
            when {
                c >= 128 -> append('_')
                c == '\\'.code || c == '%'.code || c == '_'.code -> append('\\').append(c.toChar())
                else -> append(c.toChar())
            }
            i += Character.charCount(c)
        }
        append('%')
    }

    actual fun scanListings(fromMs: Long, toMs: Long, minStopMs: Long, requireComplete: Boolean, onRow: (ch: String, start: Long, stop: Long, title: String, descr: String?, cat: String?) -> Unit) {
        val db = readable ?: return
        // A page at a time, each small enough to come back in one go, so a guide update landing
        // part way through can't make the rest of the read fail (and close the app).
        // Pages follow the start-time index (start, then row), so no page has to sort the guide.
        var lastStart = fromMs - 1
        var lastRow = 0L
        while (true) {
            var read = 0
            try {
                db.rawQuery(
                    "SELECT rowid, ch, start, stop, title, descr, cat FROM programs WHERE start >= ? AND start < ? AND stop > ?" +
                        " AND (start > $lastStart OR (start = $lastStart AND rowid > $lastRow)) ORDER BY start, rowid LIMIT $SCAN_PAGE",
                    arrayOf(fromMs.toString(), toMs.toString(), minStopMs.toString())
                ).use { c ->
                    while (c.moveToNext()) {
                        lastRow = c.getLong(0)
                        lastStart = c.getLong(2)
                        read++
                        onRow(
                            c.getString(1), c.getLong(2), c.getLong(3), c.getString(4),
                            if (c.isNull(5)) null else c.getString(5),
                            if (c.isNull(6)) null else c.getString(6)
                        )
                    }
                }
            } catch (e: IllegalStateException) {
                if (requireComplete) throw e
                return
            } catch (e: android.database.sqlite.SQLiteException) {
                if (requireComplete) throw e
                return
            }
            if (read < SCAN_PAGE) return
        }
    }

    actual fun forEachChannelTitle(channels: Collection<String>, onTitle: (String) -> Unit) {
        val db = readable ?: return
        // A few hundred at a time, within SQLite's limit on bound values.
        for (part in channels.distinct().chunked(400)) reread(Unit) {
            val these = "WHERE ch IN (${part.joinToString(",") { "?" }}) GROUP BY ch"
            db.rawQuery(
                "SELECT title FROM programs WHERE rowid IN (SELECT min(rowid) FROM programs $these " +
                    "UNION SELECT max(rowid) FROM programs $these)",
                (part + part).toTypedArray()
            ).use { c -> while (c.moveToNext()) onTitle(c.getString(0)) }
        }
    }

    actual fun nowNext(channels: Collection<String>, nowMs: Long): Map<String, NowNext> {
        if (channels.isEmpty()) return emptyMap()
        return reread(emptyMap()) { nowNextOnce(channels, nowMs) }
    }

    /**
     * Two rows a channel straight from the (ch, start) index: the last show starting by [nowMs]
     * (kept only while it's still on) and the first one after it, however far ahead. Reading a
     * window of hours for every channel was the slow part of the Sports page's guide lines.
     */
    private fun nowNextOnce(channels: Collection<String>, nowMs: Long): Map<String, NowNext> {
        val db = readable ?: return emptyMap()
        val columns = "start, stop, title, ep, icon, stalker_program, stalker_archive, stalker_source"
        fun row(c: android.database.Cursor) = EpgProgram(
            startMs = c.getLong(0),
            stopMs = c.getLong(1),
            title = c.getString(2),
            episode = if (c.isNull(3)) null else c.getString(3),
            icon = if (c.isNull(4)) null else c.getString(4),
            stalkerProgramId = if (c.isNull(5)) null else c.getString(5),
            stalkerArchiveAvailable = c.getInt(6) != 0,
            stalkerSourceIdentity = if (c.isNull(7)) null else c.getString(7),
        )
        val out = HashMap<String, NowNext>(channels.size)
        val now = nowMs.toString()
        for (ch in channels.distinct()) {
            val current = db.rawQuery("SELECT $columns FROM programs WHERE ch = ? AND start <= ? ORDER BY start DESC LIMIT 1", arrayOf(ch, now)).use { c ->
                if (c.moveToFirst()) row(c).takeIf { it.stopMs > nowMs } else null
            }
            val after = (current?.stopMs ?: nowMs).let { if (current == null) it else it - 1 }.toString()
            val next = db.rawQuery("SELECT $columns FROM programs WHERE ch = ? AND start > ? ORDER BY start LIMIT 1", arrayOf(ch, after)).use { c ->
                if (c.moveToFirst()) row(c) else null
            }
            if (current != null || next != null) out[ch] = NowNext(current, next)
        }
        return out
    }

    actual fun autoMatches(): Map<String, EpgAssignment> = reread(emptyMap()) { autoMatchesOnce() }

    private fun autoMatchesOnce(): Map<String, EpgAssignment> {
        val db = readable ?: return emptyMap()
        // WAL readers can keep using the committed assignments during a guide import. If a
        // commit lands between pages, retry the complete read on the newly committed version.
        val revision = synchronized(autoMatchCommitLock) { autoMatchRevision }
        val out = HashMap<String, EpgAssignment>()
        var after: String? = null
        do {
            val last = after
            val where = if (last == null) "" else " WHERE ch > ?"
            var rows = 0
            db.rawQuery(
                "SELECT ch, source, xmltv FROM auto$where ORDER BY ch LIMIT $SCAN_PAGE",
                last?.let { arrayOf(it) }
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val channel = cursor.getString(0)
                    out[channel] = EpgAssignment(cursor.getString(1), cursor.getString(2))
                    after = channel
                    rows++
                }
            }
            check(synchronized(autoMatchCommitLock) { autoMatchRevision == revision }) {
                "Guide assignments changed during read"
            }
        } while (rows == SCAN_PAGE)
        return out
    }

    actual fun deleteChannels(channels: Collection<String>) {
        if (channels.isEmpty()) return
        val db = writable
        tx(db, changesAutoMatches = true) {
            channels.forEach { ch ->
                db.delete("programs", "ch = ?", arrayOf(ch))
                db.delete("auto", "ch = ?", arrayOf(ch))
            }
        }
    }

    actual fun purgeOlderThan(beforeMs: Long): Int {
        val db = writable
        return tx(db) { db.delete("programs", "stop < ?", arrayOf(beforeMs.toString())) }
    }

    actual fun compact() {
        val db = writable
        runCatching {
            val pageSize = db.rawQuery("PRAGMA page_size", null).use { if (it.moveToFirst()) it.getLong(0) else 4096L }
            val freePages = db.rawQuery("PRAGMA freelist_count", null).use { if (it.moveToFirst()) it.getLong(0) else 0L }
            val pageCount = db.rawQuery("PRAGMA page_count", null).use { if (it.moveToFirst()) it.getLong(0) else 0L }
            // Worth it once a quarter of the file (and at least 8 MB) is empty space.
            val wasted = freePages * pageSize
            if (wasted >= 8L * 1024 * 1024 && pageCount > 0 && freePages * 4 >= pageCount) {
                db.execSQL("VACUUM")
            }
        }
    }

    actual fun clear() {
        val db = writable
        tx(db, changesAutoMatches = true) {
            db.delete("programs", null, null)
            db.delete("auto", null, null)
            db.delete("meta", null, null)
        }
    }

    actual fun count(): Long {
        val db = readable ?: return 0L
        return db.rawQuery("SELECT COUNT(*) FROM programs", null).use { if (it.moveToFirst()) it.getLong(0) else 0L }
    }
}
