package com.nuvio.app.features.livetv.ondemand

import com.nuvio.app.features.livetv.data.IosSqliteDatabase
import com.nuvio.app.features.livetv.data.IosSqliteRow
import com.nuvio.app.features.livetv.data.IosSqliteSession
import com.nuvio.stalker.StalkerStreamRef
import platform.Foundation.NSRecursiveLock
import kotlin.concurrent.Volatile

private const val ON_DEMAND_DB_VERSION = 3
private const val FL_SURE = 1
private const val FL_GUESS = 2

internal actual object OnDemandStore {
    private val database by lazy { IosSqliteDatabase("livetv_on_demand.db") }
    private val schemaLock = NSRecursiveLock()
    private var schemaReady = false
    @Volatile private var hideForeign = false

    actual fun replace(
        playlistId: String,
        kind: VodKind,
        categories: List<Pair<String, String>>,
        items: Sequence<VodItem>,
        publication: ((() -> Unit) -> Unit)?,
    ): Int = database.access { db ->
        ensureSchema(db)
        val existing = HashMap<String, ImportedItem>()
        db.query(
            "SELECT id, h FROM items WHERE pl = ? AND kind = ?",
            listOf(playlistId, kind.key),
        ) { row ->
            row.string(0).orEmpty() to ImportedItem(if (row.isNull(1)) 0L else row.long(1))
        }.forEach { (id, item) -> existing[id] = item }

        val bulk = existing.isEmpty()
        var unseen = existing.size
        var count = 0
        runTransaction(db, publication) {
            if (bulk) {
                db.exec("DROP INDEX IF EXISTS items_cat")
                db.exec("DROP INDEX IF EXISTS items_norm")
                db.exec("DROP INDEX IF EXISTS items_tmdb")
                db.exec("DROP INDEX IF EXISTS items_added")
            }
            db.execute("DELETE FROM categories WHERE pl = ? AND kind = ?", listOf(playlistId, kind.key))
            db.withStatement(
                "INSERT OR REPLACE INTO categories (pl, kind, id, name, position) VALUES (?,?,?,?,?)",
            ) { statement ->
                categories.forEachIndexed { index, (id, name) ->
                    statement.bindAll(listOf(playlistId, kind.key, id, name, index))
                    statement.run()
                    statement.reset()
                }
            }

            db.withStatement(
                "INSERT OR REPLACE INTO items (pl, kind, id, name, norm, icon, cat, ext, tmdb, year, rating, added, genre, h, url, stalker, stalker_variant, plot, duration) " +
                    "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            ) { statement ->
                items.forEach { item ->
                    count++
                    val previous = existing[item.id]
                    if (previous != null && !previous.seen) {
                        previous.seen = true
                        unseen--
                    }
                    val fingerprint = fingerprint(item)
                    if (previous?.fingerprint == fingerprint) return@forEach
                    statement.bindAll(
                        listOf(
                            playlistId,
                            kind.key,
                            item.id,
                            item.name,
                            VodTitles.normalize(item.name),
                            item.icon,
                            item.categoryId,
                            item.ext,
                            item.tmdbId,
                            item.year,
                            item.rating,
                            item.addedSec,
                            item.genre,
                            fingerprint,
                            item.url,
                            item.stalker?.encode(),
                            item.stalkerSeriesVariant,
                            item.plot,
                            item.durationSecs,
                        ),
                    )
                    statement.run()
                    statement.reset()
                    if (previous == null) existing[item.id] = ImportedItem(fingerprint, seen = true)
                    else previous.fingerprint = fingerprint
                }
            }

            if (unseen > 0) {
                db.withStatement("DELETE FROM items WHERE pl = ? AND kind = ? AND id = ?") { statement ->
                    existing.forEach { (id, state) ->
                        if (!state.seen) {
                            statement.bindAll(listOf(playlistId, kind.key, id))
                            statement.run()
                            statement.reset()
                        }
                    }
                }
            }
            if (bulk) createIndices(db)
        }
        count
    }

    actual fun removeExcept(keepPlaylistIds: Set<String>): Set<String> = database.access { db ->
        ensureSchema(db)
        val existing = db.query(
            "SELECT DISTINCT pl FROM items UNION SELECT DISTINCT pl FROM categories",
        ) { it.string(0).orEmpty() }.toSet()
        val dropped = existing - keepPlaylistIds
        db.transaction {
            dropped.forEach { playlist ->
                db.execute("DELETE FROM items WHERE pl = ?", listOf(playlist))
                db.execute("DELETE FROM categories WHERE pl = ?", listOf(playlist))
                db.execute("DELETE FROM prefixes WHERE pl = ?", listOf(playlist))
            }
        }
        dropped
    }

    actual fun hasAny(): Boolean = database.access { db ->
        ensureSchema(db)
        db.query("SELECT 1 FROM items LIMIT 1") { it.int(0) }.isNotEmpty()
    }

    actual fun count(kind: VodKind): Int = database.access { db ->
        ensureSchema(db)
        db.query("SELECT COUNT(*) FROM items WHERE kind = ?", listOf(kind.key)) { it.int(0) }.firstOrNull() ?: 0
    }

    actual fun categories(kind: VodKind): List<VodCategory> = database.access { db ->
        ensureSchema(db)
        val hide = if (hideForeign) " AND i.fl IS NULL" else ""
        db.query(
            "SELECT c.pl, c.id, c.name, (SELECT COUNT(*) FROM items i WHERE i.pl = c.pl AND i.kind = c.kind AND i.cat = c.id$hide) " +
                "FROM categories c WHERE c.kind = ? ORDER BY c.pl, c.position",
            listOf(kind.key),
        ) { row ->
            val itemCount = row.int(3)
            if (itemCount <= 0) null else VodCategory(
                playlistId = row.string(0).orEmpty(),
                kind = kind,
                id = row.string(1).orEmpty(),
                name = row.string(2).orEmpty(),
                count = itemCount,
            )
        }.filterNotNull()
    }

    actual fun items(
        kind: VodKind,
        category: VodCategory?,
        excludeCategories: Set<String>,
        limit: Int,
        offset: Int,
        sort: VodSort,
        merge: Boolean,
    ): List<VodItem> = database.access { db ->
        ensureSchema(db)
        val where = StringBuilder("kind = ?")
        val args = arrayListOf<Any?>(kind.key)
        if (category != null) {
            where.append(" AND pl = ? AND cat = ?")
            args += category.playlistId
            args += category.id
        }
        excludeCategories.forEach { uid ->
            val parts = uid.split(':', limit = 3)
            if (parts.size == 3 && parts[0] == kind.key) {
                where.append(" AND NOT (pl = ? AND cat = ?)")
                args += parts[1]
                args += parts[2]
            }
        }
        if (hideForeign) where.append(" AND fl IS NULL")
        val group = if (merge) " GROUP BY $VOD_DUP_KEY" else ""
        val copies = if (merge) ", COUNT(*) AS copies" else ""
        val tieBreak = if (merge) "MIN(rowid)" else "rowid"
        query(
            db,
            "SELECT *$copies FROM items WHERE $where$group ORDER BY ${sort.orderBy("rowid")}, $tieBreak LIMIT $limit OFFSET $offset",
            args,
        )
    }

    actual fun search(
        kind: VodKind,
        text: String,
        excludeCategories: Set<String>,
        limit: Int,
        sort: VodSort,
        merge: Boolean,
    ): List<VodItem> = database.access { db ->
        ensureSchema(db)
        val words = VodTitles.normalizeWords(text)
        if (words.isEmpty() || limit <= 0) return@access emptyList()
        val group = if (merge) " GROUP BY $VOD_DUP_KEY" else ""
        val copies = if (merge) ", COUNT(*) AS copies" else ""
        val found = runCatching {
            val starts = rowids(
                db,
                "SELECT rowid FROM items WHERE kind = ? AND norm >= ? AND norm < ? LIMIT 1500",
                listOf(kind.key, words.joinToString(""), words.joinToString("") + "￿"),
            )
            val anywhere = rowids(
                db,
                "SELECT rowid FROM items WHERE kind = ? AND " + words.joinToString(" AND ") { "instr(norm, ?) > 0" } + " LIMIT 4000",
                listOf(kind.key) + words,
            )
            val ids = LinkedHashSet<Long>(starts).apply { addAll(anywhere) }
            if (ids.isEmpty()) return@runCatching emptyList()
            val first = if (sort == VodSort.DEFAULT && starts.isNotEmpty()) "(rowid IN (${starts.joinToString(",")})) DESC, " else ""
            val foreign = if (hideForeign) " AND fl IS NULL" else ""
            query(
                db,
                "SELECT *$copies FROM items WHERE rowid IN (${ids.joinToString(",")})$foreign$group " +
                    "ORDER BY $first${sort.orderBy("length(name)")} LIMIT $limit",
                emptyList(),
            )
        }.getOrElse {
            val where = StringBuilder("kind = ?")
            val args = arrayListOf<Any?>(kind.key)
            words.forEach { word ->
                where.append(" AND norm LIKE ?")
                args += "%$word%"
            }
            if (hideForeign) where.append(" AND fl IS NULL")
            query(
                db,
                "SELECT *$copies FROM items WHERE $where$group ORDER BY ${sort.orderBy("length(name)")} LIMIT $limit",
                args,
            )
        }
        found.filter { "${it.kind.key}:${it.playlistId}:${it.categoryId}" !in excludeCategories }
    }

    actual fun byTmdb(kind: VodKind, tmdbId: String): List<VodItem> = database.access { db ->
        ensureSchema(db)
        query(db, "SELECT * FROM items WHERE kind = ? AND tmdb = ?", listOf(kind.key, tmdbId))
    }

    actual fun byTitle(kind: VodKind, title: String): List<VodItem> = database.access { db ->
        ensureSchema(db)
        val normalized = VodTitles.normalize(title)
        if (normalized.isBlank()) emptyList()
        else query(db, "SELECT * FROM items WHERE kind = ? AND norm = ?", listOf(kind.key, normalized))
    }

    actual fun versions(item: VodItem): List<VodItem> = database.access { db ->
        ensureSchema(db)
        if (!item.tmdbId.isNullOrBlank()) {
            query(db, "SELECT * FROM items WHERE kind = ? AND tmdb = ?", listOf(item.kind.key, item.tmdbId))
        } else {
            query(
                db,
                "SELECT * FROM items WHERE kind = ? AND (tmdb IS NULL OR tmdb = '') AND norm = ? AND IFNULL(year, 0) = ?",
                listOf(item.kind.key, VodTitles.normalize(item.name), item.year ?: 0),
            )
        }
    }

    actual fun categoryNames(playlistId: String, kind: VodKind): Map<String, String> = database.access { db ->
        ensureSchema(db)
        db.query(
            "SELECT id, name FROM categories WHERE pl = ? AND kind = ?",
            listOf(playlistId, kind.key),
        ) { row -> row.string(0).orEmpty() to row.string(1).orEmpty() }.toMap()
    }

    actual fun item(playlistId: String, kind: VodKind, id: String): VodItem? = database.access { db ->
        ensureSchema(db)
        query(db, "SELECT * FROM items WHERE pl = ? AND kind = ? AND id = ?", listOf(playlistId, kind.key, id)).firstOrNull()
    }

    actual fun learnPrefixes(playlistId: String): Set<String> = database.access { db ->
        ensureSchema(db)
        val names = db.query("SELECT name FROM items WHERE pl = ?", listOf(playlistId)) { it.string(0).orEmpty() }
        val learned = VodTitles.learnPrefixes(names.asSequence())
        db.transaction {
            db.execute("DELETE FROM prefixes WHERE pl = ?", listOf(playlistId))
            db.withStatement("INSERT OR IGNORE INTO prefixes (pl, prefix) VALUES (?,?)") { statement ->
                learned.forEach { prefix ->
                    statement.bindAll(listOf(playlistId, prefix))
                    statement.run()
                    statement.reset()
                }
            }
        }
        loadPrefixes(db)
    }

    actual fun hasLearnedPrefixes(playlistId: String): Boolean = database.access { db ->
        ensureSchema(db)
        db.query("SELECT 1 FROM prefixes WHERE pl = ? LIMIT 1", listOf(playlistId)) { it.int(0) }.isNotEmpty()
    }

    actual fun loadPrefixes(): Set<String> = database.access { db ->
        ensureSchema(db)
        runCatching { loadPrefixes(db) }.getOrDefault(emptySet())
    }

    actual fun cachedMatch(uid: String): VodMatch? = database.access { db ->
        ensureSchema(db)
        db.query("SELECT poster, checked, title, tmdb FROM posters WHERE uid = ?", listOf(uid)) { row ->
            VodMatch(
                poster = row.string(0).orEmpty(),
                checkedMs = row.long(1),
                title = row.string(2),
                tmdbId = row.string(3),
            )
        }.firstOrNull()
    }

    actual fun cacheMatch(uid: String, match: VodMatch) = database.access { db ->
        ensureSchema(db)
        db.execute(
            "INSERT OR REPLACE INTO posters (uid, poster, checked, title, tmdb) VALUES (?,?,?,?,?)",
            listOf(uid, match.poster, match.checkedMs, match.title, match.tmdbId),
        )
        Unit
    }

    actual fun compact() = database.access { db ->
        ensureSchema(db)
        val pageSize = db.query("PRAGMA page_size") { it.long(0) }.firstOrNull() ?: 4096L
        val freePages = db.query("PRAGMA freelist_count") { it.long(0) }.firstOrNull() ?: 0L
        val pageCount = db.query("PRAGMA page_count") { it.long(0) }.firstOrNull() ?: 0L
        if (freePages * pageSize >= 8L * 1024 * 1024 && pageCount > 0 && freePages * 4 >= pageCount) {
            db.exec("VACUUM")
        }
    }

    actual fun setHideForeign(on: Boolean) {
        hideForeign = on
    }

    actual fun markForeign(playlistId: String) = database.access { db ->
        ensureSchema(db)
        db.transaction {
            db.execute(
                "UPDATE items SET fl = $FL_SURE WHERE pl = ? AND (fl IS NULL OR fl = $FL_GUESS) " +
                    "AND items.kind || $VOD_DUP_KEY IN (SELECT k FROM langs WHERE lang != '' AND lang != 'en')",
                listOf(playlistId),
            )
            val foreignGroups = db.query(
                "SELECT kind, id, name FROM categories WHERE pl = ?",
                listOf(playlistId),
            ) { row ->
                val kind = row.string(0).orEmpty()
                val id = row.string(1).orEmpty()
                val name = row.string(2).orEmpty()
                if (VodLanguageTags.groupIsForeign(name)) kind to id else null
            }.filterNotNull()
            foreignGroups.forEach { (kind, category) ->
                db.execute(
                    "UPDATE items SET fl = $FL_GUESS WHERE pl = ? AND kind = ? AND cat = ? AND fl IS NULL",
                    listOf(playlistId, kind, category),
                )
            }
            val rows = db.query(
                "SELECT rowid, name, fl FROM items WHERE pl = ? AND (fl IS NULL OR fl = $FL_GUESS)",
                listOf(playlistId),
            ) { row ->
                val current = if (row.isNull(2)) 0 else row.int(2)
                val signal = VodLanguageTags.titleSignal(row.string(1).orEmpty())
                if (signal == VodLanguageTags.SURE || (signal == VodLanguageTags.GUESS && current == 0)) row.long(0) to signal else null
            }.filterNotNull()
            db.withStatement("UPDATE items SET fl = ? WHERE rowid = ?") { statement ->
                rows.forEach { (rowId, signal) ->
                    statement.bindAll(listOf(signal, rowId))
                    statement.run()
                    statement.reset()
                }
            }
            db.execute(
                "UPDATE items SET fl = NULL WHERE pl = ? AND fl = $FL_GUESS " +
                    "AND items.kind || $VOD_DUP_KEY IN (SELECT k FROM langs WHERE lang = 'en')",
                listOf(playlistId),
            )
            Unit
        }
    }

    actual fun markForeignAll() = database.access { db ->
        ensureSchema(db)
        val playlists = db.query("SELECT DISTINCT pl FROM categories") { it.string(0).orEmpty() }
        playlists.forEach { playlist -> runCatching { markForeign(playlist) } }
    }

    actual fun needingLanguage(limit: Int, retryBefore: Long): List<VodItem> = database.access { db ->
        ensureSchema(db)
        if (limit <= 0) return@access emptyList()
        query(
            db,
            "SELECT * FROM items WHERE (fl IS NULL OR fl = $FL_GUESS) " +
                "AND NOT EXISTS (SELECT 1 FROM langs l WHERE l.k = items.kind || $VOD_DUP_KEY AND (l.lang != '' OR l.checked > ?)) " +
                "GROUP BY items.kind || $VOD_DUP_KEY ORDER BY MAX(IFNULL(fl, 0)) DESC, MAX(added) DESC LIMIT $limit",
            listOf(retryBefore),
        )
    }

    actual fun knownLanguages(keys: Collection<String>, retryBefore: Long): Set<String> = database.access { db ->
        ensureSchema(db)
        if (keys.isEmpty()) return@access emptySet()
        val known = HashSet<String>()
        keys.distinct().chunked(400).forEach { part ->
            val placeholders = part.joinToString(",") { "?" }
            db.query(
                "SELECT k FROM langs WHERE (lang != '' OR checked > ?) AND k IN ($placeholders)",
                listOf(retryBefore) + part,
            ) { it.string(0).orEmpty() }.forEach(known::add)
        }
        known
    }

    actual fun saveLanguages(found: Map<String, String>): Int = database.access { db ->
        ensureSchema(db)
        if (found.isEmpty()) return@access 0
        val now = kotlin.time.Clock.System.now().toEpochMilliseconds()
        var changed = 0
        db.transaction {
            db.withStatement("INSERT OR REPLACE INTO langs (k, lang, checked) VALUES (?,?,?)") { put ->
                db.withStatement("UPDATE items SET fl = $FL_SURE WHERE (fl IS NULL OR fl = $FL_GUESS) AND kind = ? AND tmdb = ?") { sureTmdb ->
                    db.withStatement("UPDATE items SET fl = $FL_SURE WHERE (fl IS NULL OR fl = $FL_GUESS) AND kind = ? AND norm = ? AND items.kind || $VOD_DUP_KEY = ?") { sureName ->
                        db.withStatement("UPDATE items SET fl = NULL WHERE fl = $FL_GUESS AND kind = ? AND tmdb = ?") { undoTmdb ->
                            db.withStatement("UPDATE items SET fl = NULL WHERE fl = $FL_GUESS AND kind = ? AND norm = ? AND items.kind || $VOD_DUP_KEY = ?") { undoName ->
                                found.forEach { (key, language) ->
                        put.bindAll(listOf(key, language, now))
                        put.run()
                        put.reset()
                        val foreign = VodTitles.isForeignLanguage(language)
                        if (!foreign && !language.equals("en", ignoreCase = true)) return@forEach
                        val kind = if (key.startsWith(VodKind.SERIES.key)) VodKind.SERIES.key else VodKind.MOVIE.key
                        val rest = key.removePrefix(kind)
                        if (rest.startsWith("t")) {
                            val statement = if (foreign) sureTmdb else undoTmdb
                            statement.bindAll(listOf(kind, rest.substring(1)))
                            statement.run()
                            changed += db.changes()
                            statement.reset()
                        } else if (rest.startsWith("n")) {
                            val statement = if (foreign) sureName else undoName
                            statement.bindAll(listOf(kind, rest.substring(1).substringBeforeLast('|'), key))
                            statement.run()
                            changed += db.changes()
                            statement.reset()
                        }
                    }
                            }
                        }
                    }
                }
            }
        }
        changed
    }

    private fun loadPrefixes(db: IosSqliteSession): Set<String> =
        db.query("SELECT prefix FROM prefixes") { it.string(0).orEmpty() }.toSet()

    private fun query(db: IosSqliteSession, sql: String, args: List<Any?>): List<VodItem> =
        db.query(sql, args) { it.toVodItem() }

    private fun rowids(db: IosSqliteSession, sql: String, args: List<Any?>): List<Long> =
        db.query(sql, args) { it.long(0) }

    private fun runTransaction(
        db: IosSqliteSession,
        publication: ((() -> Unit) -> Unit)?,
        block: () -> Unit,
    ) {
        db.exec("BEGIN IMMEDIATE")
        var ended = false
        try {
            block()
            val commit = {
                db.exec("COMMIT")
                ended = true
            }
            if (publication != null) publication(commit) else commit()
        } finally {
            if (!ended) runCatching { db.exec("ROLLBACK") }
        }
    }

    private fun fingerprint(item: VodItem): Long {
        var hash = 1125899906842597L
        listOf(
            item.name,
            item.icon,
            item.categoryId,
            item.ext,
            item.tmdbId,
            item.year?.toString(),
            item.rating,
            item.addedSec.toString(),
            item.genre,
            item.url,
            item.stalker?.encode(),
            item.stalkerSeriesVariant,
            item.plot,
            item.durationSecs?.toString(),
        ).forEach { value -> hash = 31 * hash + (value?.hashCode() ?: 7) }
        return if (hash == 0L) 1L else hash
    }

    private fun createIndices(db: IosSqliteSession) {
        db.exec("CREATE INDEX IF NOT EXISTS items_cat ON items(kind, pl, cat)")
        db.exec("CREATE INDEX IF NOT EXISTS items_norm ON items(kind, norm)")
        db.exec("CREATE INDEX IF NOT EXISTS items_tmdb ON items(kind, tmdb)")
        db.exec("CREATE INDEX IF NOT EXISTS items_added ON items(kind, added)")
    }

    private fun ensureSchema(db: IosSqliteSession) {
        schemaLock.lock()
        try {
            if (schemaReady) return
            val oldVersion = db.query("PRAGMA user_version") { it.int(0) }.firstOrNull() ?: 0
            db.exec(
                "CREATE TABLE IF NOT EXISTS items (" +
                    "pl TEXT NOT NULL, kind TEXT NOT NULL, id TEXT NOT NULL, name TEXT NOT NULL, norm TEXT NOT NULL, " +
                    "icon TEXT, cat TEXT NOT NULL, ext TEXT, tmdb TEXT, year INTEGER, rating TEXT, " +
                    "added INTEGER NOT NULL DEFAULT 0, genre TEXT, h INTEGER, url TEXT, stalker TEXT, " +
                    "stalker_variant TEXT, plot TEXT, duration INTEGER, fl INTEGER, PRIMARY KEY (pl, kind, id))",
            )
            val itemColumns = db.query("PRAGMA table_info(items)") { it.string(1).orEmpty() }.toSet()
            if ("stalker" !in itemColumns) db.exec("ALTER TABLE items ADD COLUMN stalker TEXT")
            if ("stalker_variant" !in itemColumns) db.exec("ALTER TABLE items ADD COLUMN stalker_variant TEXT")
            if ("plot" !in itemColumns) db.exec("ALTER TABLE items ADD COLUMN plot TEXT")
            if ("duration" !in itemColumns) db.exec("ALTER TABLE items ADD COLUMN duration INTEGER")
            if ("fl" !in itemColumns) db.exec("ALTER TABLE items ADD COLUMN fl INTEGER")
            db.exec(
                "CREATE TABLE IF NOT EXISTS categories (" +
                    "pl TEXT NOT NULL, kind TEXT NOT NULL, id TEXT NOT NULL, name TEXT NOT NULL, position INTEGER NOT NULL, " +
                    "PRIMARY KEY (pl, kind, id))",
            )
            db.exec("CREATE TABLE IF NOT EXISTS posters (uid TEXT PRIMARY KEY, poster TEXT, checked INTEGER NOT NULL, title TEXT, tmdb TEXT)")
            db.exec("CREATE TABLE IF NOT EXISTS prefixes (pl TEXT NOT NULL, prefix TEXT NOT NULL, PRIMARY KEY (pl, prefix))")
            db.exec("CREATE TABLE IF NOT EXISTS langs (k TEXT PRIMARY KEY, lang TEXT NOT NULL, checked INTEGER NOT NULL)")
            if (oldVersion < 3) {
                db.execute("DELETE FROM posters WHERE poster = '' AND (tmdb IS NULL OR tmdb = '')")
            }
            createIndices(db)
            db.exec("PRAGMA user_version=$ON_DEMAND_DB_VERSION")
            schemaReady = true
        } finally {
            schemaLock.unlock()
        }
    }
}

private class ImportedItem(var fingerprint: Long, var seen: Boolean = false)

private fun IosSqliteRow.toVodItem(): VodItem = VodItem(
    playlistId = string("pl").orEmpty(),
    kind = VodKind.of(string("kind").orEmpty()),
    id = string("id").orEmpty(),
    name = string("name").orEmpty(),
    icon = string("icon"),
    categoryId = string("cat").orEmpty(),
    ext = string("ext"),
    tmdbId = string("tmdb"),
    year = if (isNull(index("year"))) null else int("year"),
    rating = string("rating"),
    addedSec = long("added"),
    genre = string("genre"),
    url = string("url"),
    stalker = string("stalker")?.let(StalkerStreamRef::decode),
    stalkerSeriesVariant = string("stalker_variant"),
    plot = string("plot"),
    durationSecs = if (isNull(index("duration"))) null else long("duration"),
    copies = index("copies").takeIf { it >= 0 }?.let(::int) ?: 1,
)
