package com.example.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.example.model.DeviceRamHelper
import com.example.model.MemoryEntry
import com.example.model.RagDocumentSummary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * Local SQLite database ("memory.db") with FTS5 + BM25 offline RAG retrieval and STAGING quarantine.
 */
class MemoryDatabaseHelper(context: Context) :
    SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    private val appContext = context.applicationContext

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        if (!db.isReadOnly) {
            runCatching { db.enableWriteAheadLogging() }
            runCatching {
                db.rawQuery("PRAGMA synchronous = NORMAL;", null).use { it.moveToFirst() }
            }
            val totalRamGb = DeviceRamHelper.getTotalRamGb(appContext)
            val cacheSizeKb = sqliteCacheSizeKbForRamGb(totalRamGb)
            runCatching {
                db.rawQuery("PRAGMA cache_size = $cacheSizeKb;", null).use { it.moveToFirst() }
            }
        }
    }

    @Volatile
    private var fts5Available: Boolean = true

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_FACTS (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                remote_id TEXT UNIQUE,
                title TEXT NOT NULL,
                fact TEXT NOT NULL,
                source TEXT NOT NULL DEFAULT 'dialog',
                created_at TEXT NOT NULL,
                timestamp INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                status TEXT DEFAULT 'staging',
                confidence REAL DEFAULT 0.4,
                expires_at INTEGER DEFAULT 0,
                generation_id TEXT
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_META (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_facts_updated_at ON $TABLE_FACTS(updated_at DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_facts_status_exp ON $TABLE_FACTS(status, expires_at)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_facts_gen_id ON $TABLE_FACTS(generation_id)")
        ensureEmbeddingsTable(db)
        ensureFts5Index(db, rebuild = false)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS $TABLE_FACTS (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    remote_id TEXT UNIQUE,
                    title TEXT NOT NULL,
                    fact TEXT NOT NULL,
                    source TEXT NOT NULL DEFAULT 'dialog',
                    created_at TEXT NOT NULL,
                    timestamp INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL,
                    status TEXT DEFAULT 'staging',
                    confidence REAL DEFAULT 0.4,
                    expires_at INTEGER DEFAULT 0,
                    generation_id TEXT
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_facts_updated_at ON $TABLE_FACTS(updated_at DESC)")
        }
        if (oldVersion < 3) {
            val cols = existingColumns(db, TABLE_FACTS)
            if ("status" !in cols) {
                db.execSQL("ALTER TABLE $TABLE_FACTS ADD COLUMN status TEXT DEFAULT 'staging'")
                db.execSQL("UPDATE $TABLE_FACTS SET status = 'verified' WHERE status IS NULL OR status = 'staging'")
            }
            if ("confidence" !in cols) {
                db.execSQL("ALTER TABLE $TABLE_FACTS ADD COLUMN confidence REAL DEFAULT 0.4")
                db.execSQL("UPDATE $TABLE_FACTS SET confidence = 0.9 WHERE status = 'verified'")
            }
            if ("expires_at" !in cols) {
                db.execSQL("ALTER TABLE $TABLE_FACTS ADD COLUMN expires_at INTEGER DEFAULT 0")
            }
            if ("generation_id" !in cols) {
                db.execSQL("ALTER TABLE $TABLE_FACTS ADD COLUMN generation_id TEXT")
            }
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS $TABLE_META (
                    key TEXT PRIMARY KEY,
                    value TEXT NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_facts_status_exp ON $TABLE_FACTS(status, expires_at)")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_facts_gen_id ON $TABLE_FACTS(generation_id)")
        }
        if (oldVersion < 4) {
            ensureEmbeddingsTable(db)
        }
        ensureFts5Index(db, rebuild = true)
    }

    private fun ensureEmbeddingsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_FACT_EMBEDDINGS (
                fact_id INTEGER PRIMARY KEY,
                model_id TEXT NOT NULL,
                model_version TEXT NOT NULL,
                dims INTEGER NOT NULL,
                content_hash TEXT NOT NULL,
                vector BLOB NOT NULL,
                updated_at INTEGER NOT NULL,
                FOREIGN KEY(fact_id) REFERENCES $TABLE_FACTS(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_fact_emb_model ON $TABLE_FACT_EMBEDDINGS(model_id, model_version)"
        )
    }

    private fun existingColumns(db: SQLiteDatabase, table: String): Set<String> {
        val names = mutableSetOf<String>()
        db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (nameIdx >= 0) names.add(cursor.getString(nameIdx))
            }
        }
        return names
    }

    private fun ensureFts5Index(db: SQLiteDatabase, rebuild: Boolean) {
        val ok = runCatching {
            db.execSQL(
                """
                CREATE VIRTUAL TABLE IF NOT EXISTS $TABLE_FACTS_FTS USING fts5(
                    title,
                    fact,
                    source,
                    content='$TABLE_FACTS',
                    content_rowid='id',
                    tokenize='unicode61'
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS facts_ai AFTER INSERT ON $TABLE_FACTS BEGIN
                    INSERT INTO $TABLE_FACTS_FTS(rowid, title, fact, source)
                    VALUES (new.id, new.title, new.fact, new.source);
                END
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS facts_ad AFTER DELETE ON $TABLE_FACTS BEGIN
                    INSERT INTO $TABLE_FACTS_FTS($TABLE_FACTS_FTS, rowid, title, fact, source)
                    VALUES ('delete', old.id, old.title, old.fact, old.source);
                END
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS facts_au AFTER UPDATE ON $TABLE_FACTS BEGIN
                    INSERT INTO $TABLE_FACTS_FTS($TABLE_FACTS_FTS, rowid, title, fact, source)
                    VALUES ('delete', old.id, old.title, old.fact, old.source);
                    INSERT INTO $TABLE_FACTS_FTS(rowid, title, fact, source)
                    VALUES (new.id, new.title, new.fact, new.source);
                END
                """.trimIndent()
            )
            if (rebuild) {
                db.execSQL("INSERT INTO $TABLE_FACTS_FTS($TABLE_FACTS_FTS) VALUES('rebuild')")
            }
        }.isSuccess
        fts5Available = ok
    }

    fun isFts5Ready(): Boolean {
        if (!fts5Available) return false
        return runCatching {
            readableDatabase.rawQuery(
                "SELECT 1 FROM sqlite_master WHERE type='table' AND name=?",
                arrayOf(TABLE_FACTS_FTS)
            ).use { it.moveToFirst() }
        }.getOrDefault(false)
    }

    fun verifyFtsIntegrity(): Boolean {
        if (!isFts5Ready()) return false
        return runCatching {
            writableDatabase.execSQL("INSERT INTO $TABLE_FACTS_FTS($TABLE_FACTS_FTS) VALUES('integrity-check')")
        }.isSuccess
    }

    fun getAllEntries(): List<MemoryEntry> {
        val db = readableDatabase
        val now = System.currentTimeMillis()
        val result = mutableListOf<MemoryEntry>()
        db.rawQuery(
            """
            SELECT remote_id, title, fact, source, timestamp, updated_at, id,
                   COALESCE(status, 'verified'), COALESCE(confidence, 0.9),
                   COALESCE(expires_at, 0), generation_id
            FROM $TABLE_FACTS
            WHERE expires_at = 0 OR expires_at IS NULL OR expires_at >= ?
            ORDER BY updated_at DESC
            """.trimIndent(),
            arrayOf(now.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val entry = readEntryFromCursor(cursor)
                if (entry != null) result.add(entry)
            }
        }
        return result
    }

    private fun readEntryFromCursor(cursor: android.database.Cursor): MemoryEntry? {
        val rowId = cursor.getLong(6)
        val remoteId = cursor.getString(0)?.takeIf { it.isNotBlank() } ?: "local_$rowId"
        val title = cursor.getString(1).orEmpty().ifBlank { "Факт" }
        val content = cursor.getString(2).orEmpty()
        if (content.isBlank()) return null
        val source = cursor.getString(3).orEmpty().ifBlank { MemoryEntry.SOURCE_DIALOG }
        val ts = cursor.getLong(4)
        val updated = cursor.getLong(5)
        val status = cursor.getString(7)?.takeIf { it.isNotBlank() } ?: MemoryEntry.STATUS_VERIFIED
        val confidence = cursor.getDouble(8)
        val expiresAt = cursor.getLong(9)
        val generationId = if (cursor.isNull(10)) null else cursor.getString(10)?.takeIf { it.isNotBlank() }
        return MemoryEntry(
            id = remoteId,
            title = title,
            content = content,
            source = source,
            timestamp = ts,
            updatedAt = updated,
            status = status,
            confidence = confidence,
            expiresAt = expiresAt,
            generationId = generationId
        )
    }

    fun getUserEntries(includeStaging: Boolean = false): List<MemoryEntry> {
        return getAllEntries().filter { entry ->
            !ReadmeRagIndexer.isRagSource(entry.source) &&
                (includeStaging || entry.status.equals(MemoryEntry.STATUS_VERIFIED, ignoreCase = true))
        }
    }

    /**
     * Strict export subset for future PC sync:
     * excludes all RAG document sources AND all quarantine (`staging`) / non-verified entries.
     */
    fun getEntriesForPcSync(): List<MemoryEntry> {
        return getAllEntries().filter { entry ->
            !ReadmeRagIndexer.isRagSource(entry.source) &&
                entry.status.equals(MemoryEntry.STATUS_VERIFIED, ignoreCase = true)
        }
    }

    fun countFacts(): Int {
        val db = readableDatabase
        db.rawQuery("SELECT COUNT(*) FROM $TABLE_FACTS", null).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    fun countRagChunks(): Int {
        val db = readableDatabase
        db.rawQuery(
            "SELECT COUNT(*) FROM $TABLE_FACTS WHERE $RAG_SOURCE_SQL_PREDICATE",
            null
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    fun countReadmeChunks(): Int = countRagChunks()

    fun getRagDocumentSummaries(): List<RagDocumentSummary> {
        val db = readableDatabase
        val result = mutableListOf<RagDocumentSummary>()
        db.rawQuery(
            """
            SELECT source, COUNT(*), MAX(updated_at)
            FROM $TABLE_FACTS
            WHERE $RAG_SOURCE_SQL_PREDICATE
            GROUP BY source
            """.trimIndent(),
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val source = cursor.getString(0).orEmpty().trim()
                val count = cursor.getInt(1)
                val updatedAt = cursor.getLong(2)
                if (source.isNotBlank() && count > 0) {
                    result.add(
                        RagDocumentSummary(
                            source = source,
                            displayName = ReadmeRagIndexer.sourceDisplayName(source),
                            chunkCount = count,
                            updatedAt = updatedAt
                        )
                    )
                }
            }
        }
        return result.sortedWith(
            compareBy<RagDocumentSummary> { ReadmeRagIndexer.sourceSortOrder(it.source) }
                .thenBy { it.displayName.lowercase(Locale.ROOT) }
        )
    }

    /**
     * Atomically updates an existing row by `remote_id` (firing `facts_au` and preserving `rowid`)
     * or inserts a new row (firing `facts_ai`). Avoids `CONFLICT_REPLACE`, which skips
     * `facts_ad` in SQLite when `recursive_triggers` is off and leaves orphan FTS5 entries.
     */
    private fun upsertEntryLocked(
        db: SQLiteDatabase,
        entry: MemoryEntry,
        skipIfExistingStaging: Boolean = false
    ) {
        val values = entryToContentValues(entry)
        val remoteId = values.getAsString("remote_id")
        if (skipIfExistingStaging) {
            val isExistingStaging = db.rawQuery(
                "SELECT 1 FROM $TABLE_FACTS WHERE remote_id = ? AND LOWER(COALESCE(status, 'verified')) = ? LIMIT 1",
                arrayOf(remoteId, MemoryEntry.STATUS_STAGING)
            ).use { it.moveToFirst() }
            if (isExistingStaging) return
        }
        val updated = db.update(TABLE_FACTS, values, "remote_id = ?", arrayOf(remoteId))
        if (updated == 0) {
            db.insert(TABLE_FACTS, null, values)
        }
    }

    fun upsertEntry(entry: MemoryEntry) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            upsertEntryLocked(db, entry)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun replaceAllEntries(entries: List<MemoryEntry>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete(TABLE_FACTS, null, null)
            entries.forEach { entry ->
                upsertEntryLocked(db, entry)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Replaces only verified user facts/notes so both indexed RAG chunks (`readme`, `commands`,
     * `notes`, `code`, `file:*`) and local unconfirmed `staging` drafts survive replacement.
     */
    fun replaceUserEntries(entries: List<MemoryEntry>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete(
                TABLE_FACTS,
                "NOT ($RAG_SOURCE_SQL_PREDICATE) AND LOWER(COALESCE(status, 'verified')) != ?",
                arrayOf(MemoryEntry.STATUS_STAGING)
            )
            entries
                .filterNot { ReadmeRagIndexer.isRagSource(it.source) }
                .filterNot { it.isStaging }
                .forEach { entry ->
                    upsertEntryLocked(db, entry, skipIfExistingStaging = true)
                }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Replaces chunks for a specific document [source] (and any `${idPrefix}_code_*` code blocks
     * produced from that same document) while keeping all other RAG documents and user facts intact.
     */
    fun replaceChunksForSource(
        source: String,
        chunks: List<MemoryEntry>,
        idPrefix: String = ReadmeRagIndexer.chunkIdPrefixForSource(source)
    ) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete(
                TABLE_FACTS,
                "LOWER(source) = LOWER(?) OR remote_id LIKE ?",
                arrayOf(source.trim(), "${idPrefix}_code_%")
            )
            chunks.forEach { entry ->
                upsertEntryLocked(db, entry)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun replaceReadmeChunks(chunks: List<MemoryEntry>) {
        replaceChunksForSource(
            source = ReadmeRagIndexer.README_SOURCE,
            chunks = chunks,
            idPrefix = ReadmeRagIndexer.chunkIdPrefixForSource(ReadmeRagIndexer.README_SOURCE)
        )
    }

    fun deleteBySource(source: String): Int {
        val db = writableDatabase
        val deleted = db.delete(
            TABLE_FACTS,
            "LOWER(source) = LOWER(?)",
            arrayOf(source.trim())
        )
        if (deleted > 0) pruneOrphanedEmbeddingsLocked(db)
        return deleted
    }

    fun deleteByRemoteId(id: String) {
        val db = writableDatabase
        val deleted = db.delete(TABLE_FACTS, "remote_id = ?", arrayOf(id))
        if (deleted > 0) pruneOrphanedEmbeddingsLocked(db)
    }

    fun rollbackByGenerationId(genId: String): Int {
        if (genId.isBlank()) return 0
        val db = writableDatabase
        val deleted = db.delete(
            TABLE_FACTS,
            "generation_id = ? AND status = ?",
            arrayOf(genId, MemoryEntry.STATUS_STAGING)
        )
        if (deleted > 0) pruneOrphanedEmbeddingsLocked(db)
        return deleted
    }

    fun runGarbageCollection(now: Long = System.currentTimeMillis()): Int {
        val db = writableDatabase
        val deleted = db.delete(
            TABLE_FACTS,
            "expires_at > 0 AND expires_at < ?",
            arrayOf(now.toString())
        )
        if (deleted > 0) pruneOrphanedEmbeddingsLocked(db)
        return deleted
    }

    fun getStagingEntriesSince(sinceMs: Long, nowMs: Long = System.currentTimeMillis()): List<MemoryEntry> {
        val result = mutableListOf<MemoryEntry>()
        readableDatabase.rawQuery(
            """
            SELECT remote_id, title, fact, source, timestamp, updated_at, id,
                   COALESCE(status, 'staging'), COALESCE(confidence, 0.4),
                   COALESCE(expires_at, 0), generation_id
            FROM $TABLE_FACTS
            WHERE status = ? AND timestamp >= ?
              AND (expires_at = 0 OR expires_at IS NULL OR expires_at >= ?)
            ORDER BY timestamp ASC
            """.trimIndent(),
            arrayOf(MemoryEntry.STATUS_STAGING, sinceMs.toString(), nowMs.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val entry = readEntryFromCursor(cursor)
                if (entry != null) result.add(entry)
            }
        }
        return result
    }

    fun confirmStagingEntry(id: String, nowMs: Long = System.currentTimeMillis()): Int {
        if (id.isBlank()) return 0
        val values = ContentValues().apply {
            put("status", MemoryEntry.STATUS_VERIFIED)
            put("confidence", MemoryEntry.DEFAULT_VERIFIED_CONFIDENCE)
            put("expires_at", 0L)
            put("updated_at", nowMs)
        }
        val updated = writableDatabase.update(TABLE_FACTS, values, "remote_id = ?", arrayOf(id))
        if (updated > 0) {
            setMemoryDirty(true)
        }
        return updated
    }

    fun deleteStagingEntry(id: String): Int {
        if (id.isBlank()) return 0
        return writableDatabase.delete(
            TABLE_FACTS,
            "remote_id = ? AND status = ?",
            arrayOf(id, MemoryEntry.STATUS_STAGING)
        )
    }

    fun extendStagingExpiry(ids: List<String>, newExpiresAt: Long): Int {
        if (ids.isEmpty()) return 0
        val db = writableDatabase
        var updated = 0
        db.beginTransaction()
        try {
            val values = ContentValues().apply {
                put("expires_at", newExpiresAt)
            }
            ids.forEach { remoteId ->
                updated += db.update(
                    TABLE_FACTS,
                    values,
                    "remote_id = ? AND status = ?",
                    arrayOf(remoteId, MemoryEntry.STATUS_STAGING)
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return updated
    }

    fun promoteStagingToVerified(ids: List<String>, nowMs: Long = System.currentTimeMillis()): Int {
        if (ids.isEmpty()) return 0
        val db = writableDatabase
        var updated = 0
        db.beginTransaction()
        try {
            val values = ContentValues().apply {
                put("status", MemoryEntry.STATUS_VERIFIED)
                put("confidence", MemoryEntry.DEFAULT_VERIFIED_CONFIDENCE)
                put("expires_at", 0L)
                put("updated_at", nowMs)
            }
            ids.forEach { remoteId ->
                updated += db.update(TABLE_FACTS, values, "remote_id = ?", arrayOf(remoteId))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return updated
    }

    fun isMemoryDirty(): Boolean {
        return runCatching {
            readableDatabase.rawQuery(
                "SELECT value FROM $TABLE_META WHERE key = ?",
                arrayOf(META_KEY_DIRTY)
            ).use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) == "1" else false
            }
        }.getOrDefault(false)
    }

    fun setMemoryDirty(dirty: Boolean) {
        val values = ContentValues().apply {
            put("key", META_KEY_DIRTY)
            put("value", if (dirty) "1" else "0")
        }
        writableDatabase.insertWithOnConflict(TABLE_META, null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun migrateIfEmpty(legacyEntries: List<MemoryEntry>) {
        if (legacyEntries.isNotEmpty() && getUserEntries().isEmpty()) {
            legacyEntries.forEach { upsertEntry(it) }
        }
    }

    /**
     * Seeds the short Sovereign Shell S built-in help chunks once when no RAG chunks exist.
     */
    fun seedDefaultHelpIfEmpty(nowMs: Long = System.currentTimeMillis()): Int {
        if (countRagChunks() > 0) return 0
        val chunks = ReadmeRagIndexer.buildDefaultHelpChunks(nowMs)
        replaceReadmeChunks(chunks)
        setMetaValue(META_KEY_README_VERSION, ReadmeRagIndexer.README_VERSION)
        return chunks.size
    }

    /**
     * Ensures built-in README chunks match [ReadmeRagIndexer.README_VERSION] when README indexing
     * is enabled. Leaves all user facts, notes, and other RAG sources completely untouched.
     */
    fun ensureReadmeUpToDate(nowMs: Long = System.currentTimeMillis()): Int {
        val currentVersion = getMetaValue(META_KEY_README_VERSION)
        val hasReadme = countChunksForSource(ReadmeRagIndexer.README_SOURCE) > 0
        if (currentVersion == ReadmeRagIndexer.README_VERSION && hasReadme) return 0
        val chunks = ReadmeRagIndexer.buildDefaultHelpChunks(nowMs)
        replaceReadmeChunks(chunks)
        setMetaValue(META_KEY_README_VERSION, ReadmeRagIndexer.README_VERSION)
        return chunks.size
    }

    private fun countChunksForSource(source: String): Int {
        return readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM $TABLE_FACTS WHERE LOWER(source) = LOWER(?)",
            arrayOf(source.trim())
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    private fun getMetaValue(key: String): String? {
        return runCatching {
            readableDatabase.rawQuery(
                "SELECT value FROM $TABLE_META WHERE key = ?",
                arrayOf(key)
            ).use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    private fun setMetaValue(key: String, value: String) {
        val values = ContentValues().apply {
            put("key", key)
            put("value", value)
        }
        writableDatabase.insertWithOnConflict(TABLE_META, null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /**
     * Combined offline RAG retrieval powered by SQLite FTS5 + BM25 (with Kotlin fallback
     * if FTS5 is unavailable). Strictly excludes `staging` entries.
     * When [includeReadme] is false, `source = "readme"` chunks are excluded from search
     * while all user memory and other sources remain untouched.
     */
    fun searchRagContext(
        query: String,
        maxUserFacts: Int = 5,
        maxReadmeChunks: Int = 3,
        includeReadme: Boolean = true
    ): List<MemoryEntry> {
        val ftsMatch = buildFts5MatchQuery(query)
        val lowerQuery = query.lowercase(Locale.ROOT)
        val broadRecall = BROAD_RECALL_HINTS.any { lowerQuery.contains(it) }

        if (fts5Available && ftsMatch.isNotBlank() && !broadRecall) {
            val ftsResult = runCatching {
                val topRag = queryFts5(
                    matchQuery = ftsMatch,
                    ragOnly = true,
                    limit = maxReadmeChunks,
                    includeReadme = includeReadme,
                )
                val topUser = queryFts5(
                    matchQuery = ftsMatch,
                    ragOnly = false,
                    limit = maxUserFacts,
                    includeReadme = includeReadme,
                )
                val userWithFallback = if (topUser.size < maxUserFacts) {
                    val recent = getUserEntries(includeStaging = false).take(3)
                    (topUser + recent).distinctBy { it.id }.take(maxUserFacts)
                } else {
                    topUser
                }
                (topRag + userWithFallback).distinctBy { it.id }
            }
            if (ftsResult.isSuccess) {
                val rows = ftsResult.getOrThrow()
                if (rows.isNotEmpty()) return rows
            } else {
                fts5Available = false
            }
        }

        val verifiedOnly = getAllEntries().filter { it.status.equals(MemoryEntry.STATUS_VERIFIED, ignoreCase = true) }
        if (verifiedOnly.isEmpty()) return emptyList()

        val ragRows = verifiedOnly.filter { entry ->
            ReadmeRagIndexer.isRagSource(entry.source) &&
                (includeReadme || !entry.source.equals(ReadmeRagIndexer.README_SOURCE, ignoreCase = true))
        }
        val userRows = verifiedOnly.filterNot { ReadmeRagIndexer.isRagSource(it.source) }

        val topRag = scoreEntries(ragRows, query, limit = maxReadmeChunks, fallbackRecentCount = 0)
        val topUser = scoreEntries(userRows, query, limit = maxUserFacts, fallbackRecentCount = 3)
        return (topRag + topUser).distinctBy { it.id }
    }

    private fun queryFts5(
        matchQuery: String,
        ragOnly: Boolean,
        limit: Int,
        includeReadme: Boolean = true
    ): List<MemoryEntry> {
        if (limit <= 0) return emptyList()
        val filterSql = if (ragOnly) {
            if (includeReadme) RAG_SOURCE_SQL_PREDICATE_F else RAG_SOURCE_SQL_NO_README_F
        } else {
            "NOT ($RAG_SOURCE_SQL_PREDICATE_F)"
        }
        val now = System.currentTimeMillis()
        val sql = """
            SELECT f.remote_id, f.title, f.fact, f.source, f.timestamp, f.updated_at, f.id,
                   COALESCE(f.status, 'verified'), COALESCE(f.confidence, 0.9),
                   COALESCE(f.expires_at, 0), f.generation_id,
                   (bm25($TABLE_FACTS_FTS, 2.0, 1.0, 0.2) * (0.5 + COALESCE(f.confidence, 0.4))) AS weighted_rank
            FROM $TABLE_FACTS_FTS
            JOIN $TABLE_FACTS f ON f.id = $TABLE_FACTS_FTS.rowid
            WHERE $TABLE_FACTS_FTS MATCH ? AND $filterSql
              AND COALESCE(f.status, 'verified') = 'verified'
              AND (f.expires_at = 0 OR f.expires_at IS NULL OR f.expires_at >= ?)
            ORDER BY weighted_rank ASC, f.updated_at DESC
            LIMIT ?
        """.trimIndent()
        val results = mutableListOf<MemoryEntry>()
        readableDatabase.rawQuery(sql, arrayOf(matchQuery, now.toString(), limit.toString())).use { cursor ->
            while (cursor.moveToNext()) {
                val entry = readEntryFromCursor(cursor)
                if (entry != null) results.add(entry)
            }
        }
        return results
    }

    /**
     * Hybrid RAG retrieval combining BM25 lexical ranking and cosine vector similarity via
     * Reciprocal Rank Fusion (RRF).
     *
     * - Strictly excludes `staging` and expired entries.
     * - Respects [includeReadme].
     * - When [queryVector] is null/empty or no embeddings exist for `(modelId, modelVersion)`,
     *   falls back identically to [searchRagContext] (BM25 / FTS5).
     */
    fun searchHybridRagContext(
        query: String,
        queryVector: FloatArray?,
        modelId: String,
        modelVersion: String,
        maxUserFacts: Int = 5,
        maxReadmeChunks: Int = 3,
        includeReadme: Boolean = true,
        rrfK: Int = VectorMath.DEFAULT_RRF_K,
        minCosineSimilarity: Float = DEFAULT_MIN_COSINE_SIMILARITY,
    ): List<MemoryEntry> {
        if (queryVector == null || queryVector.isEmpty() || modelId.isBlank() || modelVersion.isBlank()) {
            return searchRagContext(
                query = query,
                maxUserFacts = maxUserFacts,
                maxReadmeChunks = maxReadmeChunks,
                includeReadme = includeReadme,
            )
        }

        val normalizedQuery = VectorMath.l2Normalize(queryVector)
        val storedVectors = getVerifiedEmbeddings(
            modelId = modelId,
            modelVersion = modelVersion,
            includeReadme = includeReadme,
            expectedDims = normalizedQuery.size,
        )
        if (storedVectors.isEmpty()) {
            return searchRagContext(
                query = query,
                maxUserFacts = maxUserFacts,
                maxReadmeChunks = maxReadmeChunks,
                includeReadme = includeReadme,
            )
        }

        val poolLimit = 20
        val bm25RagPool = searchBm25Bucket(
            query = query,
            ragOnly = true,
            limit = if (maxReadmeChunks > 0) poolLimit else 0,
            includeReadme = includeReadme,
        )
        val bm25UserPool = searchBm25Bucket(
            query = query,
            ragOnly = false,
            limit = if (maxUserFacts > 0) poolLimit else 0,
            includeReadme = includeReadme,
        )

        val vectorRagPool = if (maxReadmeChunks > 0) {
            storedVectors
                .filter { ReadmeRagIndexer.isRagSource(it.entry.source) }
                .map { it.entry to VectorMath.dotNormalized(normalizedQuery, it.vector) }
                .filter { it.second >= minCosineSimilarity }
                .sortedWith(
                    compareByDescending<Pair<MemoryEntry, Float>> { it.second }
                        .thenByDescending { it.first.updatedAt }
                )
                .take(poolLimit)
                .map { it.first }
        } else {
            emptyList()
        }

        val vectorUserPool = if (maxUserFacts > 0) {
            storedVectors
                .filterNot { ReadmeRagIndexer.isRagSource(it.entry.source) }
                .map { it.entry to VectorMath.dotNormalized(normalizedQuery, it.vector) }
                .filter { it.second >= minCosineSimilarity }
                .sortedWith(
                    compareByDescending<Pair<MemoryEntry, Float>> { it.second }
                        .thenByDescending { it.first.updatedAt }
                )
                .take(poolLimit)
                .map { it.first }
        } else {
            emptyList()
        }

        val topRag = VectorMath.fuseWithRrf(
            bm25Ranked = bm25RagPool,
            vectorRanked = vectorRagPool,
            k = rrfK,
            limit = maxReadmeChunks,
        )
        val topUser = VectorMath.fuseWithRrf(
            bm25Ranked = bm25UserPool,
            vectorRanked = vectorUserPool,
            k = rrfK,
            limit = maxUserFacts,
        )
        return (topRag + topUser).distinctBy { it.id }
    }

    /**
     * Pure BM25/FTS5 candidate ranking without recent-fact padding (used inside RRF fusion so
     * unrelated recent facts do not pollute reciprocal ranks).
     */
    fun searchBm25Bucket(
        query: String,
        ragOnly: Boolean,
        limit: Int,
        includeReadme: Boolean = true,
    ): List<MemoryEntry> {
        if (limit <= 0) return emptyList()
        val ftsMatch = buildFts5MatchQuery(query)
        val lowerQuery = query.lowercase(Locale.ROOT)
        val broadRecall = BROAD_RECALL_HINTS.any { lowerQuery.contains(it) }

        if (fts5Available && ftsMatch.isNotBlank() && !broadRecall) {
            val ftsResult = runCatching {
                queryFts5(
                    matchQuery = ftsMatch,
                    ragOnly = ragOnly,
                    limit = limit,
                    includeReadme = includeReadme,
                )
            }
            if (ftsResult.isSuccess) {
                return ftsResult.getOrThrow()
            } else {
                fts5Available = false
            }
        }

        val verified = getAllEntries().filter {
            it.status.equals(MemoryEntry.STATUS_VERIFIED, ignoreCase = true)
        }
        val bucket = if (ragOnly) {
            verified.filter { entry ->
                ReadmeRagIndexer.isRagSource(entry.source) &&
                    (includeReadme || !entry.source.equals(ReadmeRagIndexer.README_SOURCE, ignoreCase = true))
            }
        } else {
            verified.filterNot { ReadmeRagIndexer.isRagSource(it.source) }
        }
        return scoreEntries(bucket, query, limit = limit, fallbackRecentCount = 0)
    }

    data class StoredEmbedding(
        val factId: Long,
        val entry: MemoryEntry,
        val modelId: String,
        val modelVersion: String,
        val vector: FloatArray,
    )

    data class EmbeddingStats(
        val indexedCount: Int,
        val totalVerifiedCount: Int,
        val modelVersion: String,
    ) {
        val needsReindex: Boolean
            get() = indexedCount < totalVerifiedCount
    }

    fun upsertEmbedding(
        factId: Long,
        modelId: String,
        modelVersion: String,
        contentHash: String,
        vector: FloatArray,
        updatedAt: Long = System.currentTimeMillis(),
    ) {
        if (factId <= 0L || vector.isEmpty()) return
        val normalized = VectorMath.l2Normalize(vector)
        val blob = VectorMath.floatArrayToBlob(normalized)
        val values = ContentValues().apply {
            put("fact_id", factId)
            put("model_id", modelId)
            put("model_version", modelVersion)
            put("dims", normalized.size)
            put("content_hash", contentHash)
            put("vector", blob)
            put("updated_at", updatedAt)
        }
        writableDatabase.insertWithOnConflict(
            TABLE_FACT_EMBEDDINGS,
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    fun getVerifiedEmbeddings(
        modelId: String,
        modelVersion: String,
        includeReadme: Boolean = true,
        expectedDims: Int = 0,
    ): List<StoredEmbedding> {
        val now = System.currentTimeMillis()
        val readmeClause = if (includeReadme) {
            ""
        } else {
            "AND LOWER(f.source) != '${ReadmeRagIndexer.README_SOURCE}'"
        }
        val sql = """
            SELECT f.remote_id, f.title, f.fact, f.source, f.timestamp, f.updated_at, f.id,
                   COALESCE(f.status, 'verified'), COALESCE(f.confidence, 0.9),
                   COALESCE(f.expires_at, 0), f.generation_id,
                   e.model_id, e.model_version, e.dims, e.content_hash, e.vector
            FROM $TABLE_FACT_EMBEDDINGS e
            JOIN $TABLE_FACTS f ON f.id = e.fact_id
            WHERE e.model_id = ? AND e.model_version = ?
              AND LOWER(COALESCE(f.status, 'verified')) = 'verified'
              AND (f.expires_at = 0 OR f.expires_at IS NULL OR f.expires_at >= ?)
              $readmeClause
        """.trimIndent()
        val results = mutableListOf<StoredEmbedding>()
        readableDatabase.rawQuery(sql, arrayOf(modelId, modelVersion, now.toString())).use { cursor ->
            while (cursor.moveToNext()) {
                val entry = readEntryFromCursor(cursor) ?: continue
                val factId = cursor.getLong(6)
                val storedHash = cursor.getString(14).orEmpty()
                // Skip stale embeddings if the fact text changed since indexing.
                if (storedHash != VectorMath.contentHash(entry.title, entry.content)) continue
                val dims = cursor.getInt(13)
                if (expectedDims > 0 && dims != expectedDims) continue
                val blob = cursor.getBlob(15) ?: continue
                val vec = VectorMath.blobToFloatArray(blob, expectedDims = dims)
                if (vec.isEmpty()) continue
                results.add(
                    StoredEmbedding(
                        factId = factId,
                        entry = entry,
                        modelId = cursor.getString(11).orEmpty(),
                        modelVersion = cursor.getString(12).orEmpty(),
                        vector = vec,
                    )
                )
            }
        }
        return results
    }

    fun getVerifiedEntriesNeedingEmbedding(
        modelId: String,
        modelVersion: String,
        includeReadme: Boolean = true,
        expectedDims: Int = 0,
    ): List<Pair<Long, MemoryEntry>> {
        val now = System.currentTimeMillis()
        val readmeClause = if (includeReadme) {
            ""
        } else {
            "AND LOWER(f.source) != '${ReadmeRagIndexer.README_SOURCE}'"
        }
        val sql = """
            SELECT f.remote_id, f.title, f.fact, f.source, f.timestamp, f.updated_at, f.id,
                   COALESCE(f.status, 'verified'), COALESCE(f.confidence, 0.9),
                   COALESCE(f.expires_at, 0), f.generation_id,
                   e.model_id, e.model_version, e.content_hash, e.dims
            FROM $TABLE_FACTS f
            LEFT JOIN $TABLE_FACT_EMBEDDINGS e ON e.fact_id = f.id
            WHERE LOWER(COALESCE(f.status, 'verified')) = 'verified'
              AND (f.expires_at = 0 OR f.expires_at IS NULL OR f.expires_at >= ?)
              $readmeClause
            ORDER BY f.updated_at DESC
        """.trimIndent()
        val pending = mutableListOf<Pair<Long, MemoryEntry>>()
        readableDatabase.rawQuery(sql, arrayOf(now.toString())).use { cursor ->
            while (cursor.moveToNext()) {
                val entry = readEntryFromCursor(cursor) ?: continue
                val factId = cursor.getLong(6)
                val storedModelId = if (cursor.isNull(11)) null else cursor.getString(11)
                val storedVersion = if (cursor.isNull(12)) null else cursor.getString(12)
                val storedHash = if (cursor.isNull(13)) null else cursor.getString(13)
                val storedDims = if (cursor.isNull(14)) 0 else cursor.getInt(14)
                val currentHash = VectorMath.contentHash(entry.title, entry.content)
                val dimsMatch = expectedDims <= 0 || storedDims == expectedDims
                val upToDate = storedModelId == modelId &&
                    storedVersion == modelVersion &&
                    storedHash == currentHash &&
                    dimsMatch
                if (!upToDate) {
                    pending.add(factId to entry)
                }
            }
        }
        return pending
    }

    fun getEmbeddingStats(
        modelId: String,
        modelVersion: String,
        expectedDims: Int = 0,
    ): EmbeddingStats {
        val now = System.currentTimeMillis()
        val totalVerified = readableDatabase.rawQuery(
            """
            SELECT COUNT(*) FROM $TABLE_FACTS
            WHERE LOWER(COALESCE(status, 'verified')) = 'verified'
              AND (expires_at = 0 OR expires_at IS NULL OR expires_at >= ?)
            """.trimIndent(),
            arrayOf(now.toString()),
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

        var freshIndexed = 0
        readableDatabase.rawQuery(
            """
            SELECT f.title, f.fact, e.content_hash, e.dims
            FROM $TABLE_FACT_EMBEDDINGS e
            JOIN $TABLE_FACTS f ON f.id = e.fact_id
            WHERE e.model_id = ? AND e.model_version = ?
              AND LOWER(COALESCE(f.status, 'verified')) = 'verified'
              AND (f.expires_at = 0 OR f.expires_at IS NULL OR f.expires_at >= ?)
            """.trimIndent(),
            arrayOf(modelId, modelVersion, now.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                val title = c.getString(0).orEmpty()
                val fact = c.getString(1).orEmpty()
                val storedHash = c.getString(2).orEmpty()
                val storedDims = c.getInt(3)
                val dimsMatch = expectedDims <= 0 || storedDims == expectedDims
                if (dimsMatch && storedHash == VectorMath.contentHash(title, fact)) {
                    freshIndexed++
                }
            }
        }
        return EmbeddingStats(
            indexedCount = freshIndexed,
            totalVerifiedCount = totalVerified,
            modelVersion = modelVersion,
        )
    }

    fun getStoredEmbeddingMetaForFact(remoteId: String): Pair<String, String>? {
        readableDatabase.rawQuery(
            """
            SELECT e.model_id, e.model_version
            FROM $TABLE_FACT_EMBEDDINGS e
            JOIN $TABLE_FACTS f ON f.id = e.fact_id
            WHERE f.remote_id = ?
            LIMIT 1
            """.trimIndent(),
            arrayOf(remoteId),
        ).use { c ->
            return if (c.moveToFirst()) c.getString(0) to c.getString(1) else null
        }
    }

    fun clearEmbeddingsForModel(modelId: String): Int {
        return writableDatabase.delete(
            TABLE_FACT_EMBEDDINGS,
            "model_id = ?",
            arrayOf(modelId),
        )
    }

    fun pruneOrphanedEmbeddings(
        modelId: String,
        modelVersion: String,
        expectedDims: Int = 0,
    ): Int {
        val db = writableDatabase
        val orphans = pruneOrphanedEmbeddingsLocked(db)
        val wrongVersion = db.delete(
            TABLE_FACT_EMBEDDINGS,
            "model_id = ? AND model_version != ?",
            arrayOf(modelId, modelVersion),
        )
        val wrongDims = if (expectedDims > 0) {
            db.delete(
                TABLE_FACT_EMBEDDINGS,
                "model_id = ? AND dims != ?",
                arrayOf(modelId, expectedDims.toString()),
            )
        } else {
            0
        }
        return orphans + wrongVersion + wrongDims
    }

    private fun pruneOrphanedEmbeddingsLocked(db: SQLiteDatabase): Int {
        return runCatching {
            db.delete(
                TABLE_FACT_EMBEDDINGS,
                "fact_id NOT IN (SELECT id FROM $TABLE_FACTS WHERE LOWER(COALESCE(status, 'verified')) = 'verified')",
                null,
            )
        }.getOrDefault(0)
    }

    fun searchRelevantFacts(query: String, limit: Int = 8, includeReadme: Boolean = true): List<MemoryEntry> {
        return searchRagContext(
            query = query,
            maxUserFacts = (limit - 3).coerceAtLeast(2),
            maxReadmeChunks = 3,
            includeReadme = includeReadme,
        ).take(limit)
    }

    data class MemorySearchResult(
        val entries: List<MemoryEntry>,
        val usedFts5: Boolean
    )

    /**
     * Searches all memory entries for the Memory screen UI via FTS5 + BM25 (with Kotlin fallback
     * if FTS5 is unavailable or the query has no FTS5 tokens). Unlike [searchRagContext], this
     * includes `staging` drafts when [includeStaging] is true.
     */
    fun searchEntries(
        query: String,
        includeStaging: Boolean = true,
        limit: Int = 100
    ): MemorySearchResult {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            val all = getAllEntries().filter {
                includeStaging || it.status.equals(MemoryEntry.STATUS_VERIFIED, ignoreCase = true)
            }
            return MemorySearchResult(entries = all, usedFts5 = false)
        }

        val ftsMatch = buildFts5MatchQuery(trimmed)
        if (fts5Available && ftsMatch.isNotBlank()) {
            val ftsResult = runCatching {
                queryEntriesFts5(ftsMatch, includeStaging = includeStaging, limit = limit)
            }
            if (ftsResult.isSuccess) {
                return MemorySearchResult(entries = ftsResult.getOrThrow(), usedFts5 = true)
            } else {
                fts5Available = false
            }
        }

        val pool = getAllEntries().filter {
            includeStaging || it.status.equals(MemoryEntry.STATUS_VERIFIED, ignoreCase = true)
        }
        val scored = scoreEntries(pool, trimmed, limit = limit, fallbackRecentCount = 0)
        if (scored.isNotEmpty() || tokenize(trimmed.lowercase(Locale.ROOT)).isNotEmpty()) {
            return MemorySearchResult(entries = scored, usedFts5 = false)
        }

        val lower = trimmed.lowercase(Locale.ROOT)
        val substringMatches = pool.filter { entry ->
            entry.title.lowercase(Locale.ROOT).contains(lower) ||
                entry.content.lowercase(Locale.ROOT).contains(lower) ||
                entry.source.lowercase(Locale.ROOT).contains(lower)
        }.take(limit)
        return MemorySearchResult(entries = substringMatches, usedFts5 = false)
    }

    private fun queryEntriesFts5(
        matchQuery: String,
        includeStaging: Boolean,
        limit: Int
    ): List<MemoryEntry> {
        if (limit <= 0) return emptyList()
        val now = System.currentTimeMillis()
        val statusClause = if (includeStaging) {
            ""
        } else {
            "AND LOWER(COALESCE(f.status, 'verified')) = 'verified'"
        }
        val sql = """
            SELECT f.remote_id, f.title, f.fact, f.source, f.timestamp, f.updated_at, f.id,
                   COALESCE(f.status, 'verified'), COALESCE(f.confidence, 0.9),
                   COALESCE(f.expires_at, 0), f.generation_id,
                   (bm25($TABLE_FACTS_FTS, 2.0, 1.0, 0.2) * (0.5 + COALESCE(f.confidence, 0.4))) AS weighted_rank
            FROM $TABLE_FACTS_FTS
            JOIN $TABLE_FACTS f ON f.id = $TABLE_FACTS_FTS.rowid
            WHERE $TABLE_FACTS_FTS MATCH ?
              $statusClause
              AND (f.expires_at = 0 OR f.expires_at IS NULL OR f.expires_at >= ?)
            ORDER BY weighted_rank ASC, f.updated_at DESC
            LIMIT ?
        """.trimIndent()
        val results = mutableListOf<MemoryEntry>()
        readableDatabase.rawQuery(sql, arrayOf(matchQuery, now.toString(), limit.toString())).use { cursor ->
            while (cursor.moveToNext()) {
                val entry = readEntryFromCursor(cursor)
                if (entry != null) results.add(entry)
            }
        }
        return results
    }

    /**
     * True Kotlin Okapi BM25 fallback (`k1 = 1.2`, `b = 0.75`, smooth IDF, title boost 2.0x)
     * used automatically when SQLite FTS5 is not compiled into the device/JVM SQLite runtime.
     */
    private fun scoreEntries(
        pool: List<MemoryEntry>,
        query: String,
        limit: Int,
        fallbackRecentCount: Int
    ): List<MemoryEntry> {
        if (pool.isEmpty() || limit <= 0) return emptyList()

        val lowerQuery = query.lowercase(Locale.ROOT)
        val broadRecall = BROAD_RECALL_HINTS.any { lowerQuery.contains(it) }
        val queryTerms = tokenizeList(lowerQuery).distinct()
        if (queryTerms.isEmpty() || (broadRecall && fallbackRecentCount > 0)) {
            return if (fallbackRecentCount > 0) pool.take(limit) else emptyList()
        }

        val k1 = BM25_K1
        val b = BM25_B
        val titleBoost = BM25_TITLE_BOOST

        data class DocStats(
            val entry: MemoryEntry,
            val termFreqs: Map<String, Double>,
            val length: Double,
        )

        val docs = pool.map { entry ->
            val titleTokens = tokenizeList(entry.title.lowercase(Locale.ROOT))
            val bodyTokens = tokenizeList(entry.content.lowercase(Locale.ROOT))
            val freqs = HashMap<String, Double>(titleTokens.size + bodyTokens.size)
            for (t in titleTokens) {
                val stem = stemForPrefix(t)
                freqs[stem] = (freqs[stem] ?: 0.0) + titleBoost
            }
            for (t in bodyTokens) {
                val stem = stemForPrefix(t)
                freqs[stem] = (freqs[stem] ?: 0.0) + 1.0
            }
            val length = (titleTokens.size * titleBoost + bodyTokens.size).coerceAtLeast(1.0)
            DocStats(entry = entry, termFreqs = freqs, length = length)
        }

        val nDocs = docs.size.toDouble()
        val avgDl = docs.sumOf { it.length } / nDocs.coerceAtLeast(1.0)
        val queryStems = queryTerms.map { stemForPrefix(it) }.distinct()

        // Document frequency across corpus for each query stem.
        val dfMap = HashMap<String, Int>(queryStems.size)
        for (qStem in queryStems) {
            var df = 0
            for (doc in docs) {
                if ((doc.termFreqs[qStem] ?: 0.0) > 0.0) df++
            }
            dfMap[qStem] = df
        }

        val scored = docs.map { doc ->
            var bm25 = 0.0
            for (qStem in queryStems) {
                val tf = doc.termFreqs[qStem] ?: 0.0
                if (tf <= 0.0) continue
                val df = (dfMap[qStem] ?: 0).toDouble()
                val idf = kotlin.math.ln(((nDocs - df + 0.5) / (df + 0.5)) + 1.0)
                val denom = tf + k1 * (1.0 - b + b * (doc.length / avgDl))
                bm25 += idf * ((tf * (k1 + 1.0)) / denom)
            }
            val confidenceWeight = 0.5 + doc.entry.confidence.coerceIn(0.0, 1.0)
            doc.entry to (if (bm25 > 0.0) bm25 * confidenceWeight else 0.0)
        }

        val matched = scored
            .filter { it.second > 0.0 }
            .sortedWith(
                compareByDescending<Pair<MemoryEntry, Double>> { it.second }
                    .thenByDescending { it.first.updatedAt }
            )
            .map { it.first }
            .take(limit)

        return if (matched.size >= limit || fallbackRecentCount <= 0) {
            matched
        } else {
            (matched + pool.take(fallbackRecentCount)).distinctBy { it.id }.take(limit)
        }
    }

    private fun entryToContentValues(entry: MemoryEntry): ContentValues = ContentValues().apply {
        put("remote_id", entry.id.ifBlank { UUID.randomUUID().toString() })
        put("title", entry.title.trim().ifBlank { entry.content.trim().take(48) })
        put("fact", entry.content.trim())
        put("source", entry.source.trim().ifBlank { MemoryEntry.SOURCE_DIALOG })
        put("created_at", formatIso(entry.timestamp))
        put("timestamp", entry.timestamp)
        put("updated_at", entry.updatedAt)
        put("status", entry.status.ifBlank { MemoryEntry.STATUS_VERIFIED })
        put("confidence", entry.confidence)
        put("expires_at", entry.expiresAt)
        if (entry.generationId.isNullOrBlank()) {
            putNull("generation_id")
        } else {
            put("generation_id", entry.generationId)
        }
    }

    private fun formatIso(timeMs: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(timeMs))
    }

    private fun tokenize(text: String): Set<String> = tokenizeList(text).toSet()

    private fun tokenizeList(text: String): List<String> {
        return text
            .split(Regex("[^\\p{L}\\p{Nd}_]+"))
            .map { it.trim() }
            .filter { it.length >= 3 && it !in STOP_WORDS }
    }

    companion object {
        const val DB_NAME = "memory.db"
        const val DB_VERSION = 4
        const val DEFAULT_MIN_COSINE_SIMILARITY = 0.30f
        const val BM25_K1 = 1.2
        const val BM25_B = 0.75
        const val BM25_TITLE_BOOST = 2.0
        private const val TABLE_FACTS = "facts"
        private const val TABLE_FACTS_FTS = "facts_fts"
        private const val TABLE_FACT_EMBEDDINGS = "fact_embeddings"
        private const val TABLE_META = "memory_meta"
        private const val META_KEY_DIRTY = "dirty"
        private const val META_KEY_README_VERSION = "readme_version"
        private const val RAG_SOURCE_SQL_PREDICATE =
            "(LOWER(source) IN ('readme','commands','notes','code') OR LOWER(source) LIKE 'file:%')"
        private const val RAG_SOURCE_SQL_PREDICATE_F =
            "(LOWER(f.source) IN ('readme','commands','notes','code') OR LOWER(f.source) LIKE 'file:%')"
        private const val RAG_SOURCE_SQL_NO_README_F =
            "(LOWER(f.source) IN ('commands','notes','code') OR LOWER(f.source) LIKE 'file:%')"

        fun buildFts5MatchQuery(rawQuery: String): String {
            val cleaned = rawQuery.lowercase(Locale.ROOT)
                .split(Regex("[^\\p{L}\\p{Nd}_]+"))
                .map { it.trim() }
                .filter { it.length >= 3 && it !in STOP_WORDS }
                .distinct()
                .take(10)
            if (cleaned.isEmpty()) return ""
            return cleaned.joinToString(" OR ") { token ->
                if (token.length > 4) {
                    val stem = stemForPrefix(token)
                    "$stem*"
                } else {
                    token
                }
            }
        }

        private fun stemForPrefix(token: String): String {
            val isCyrillic = token.any { it in '\u0400'..'\u04FF' || it == 'ё' }
            if (!isCyrillic) return token
            return when {
                token.length >= 9 -> token.dropLast(3)
                token.length >= 7 -> token.dropLast(2)
                token.length >= 5 -> token.dropLast(1)
                else -> token
            }.takeIf { it.length >= 4 } ?: token
        }

        fun sqliteCacheSizeKbForRamGb(totalRamGb: Int): Int =
            if (totalRamGb <= 4) -2000 else -8000

        private val BROAD_RECALL_HINTS = listOf(
            "помнишь", "память", "кто я", "над чем", "что знаешь", "мои проекты", "о себе",
            "remember", "memory", "who am i", "what do you know"
        )

        private val STOP_WORDS = setOf(
            "что", "как", "где", "когда", "это", "или", "для", "при", "про", "без", "над", "под",
            "мне", "меня", "мой", "моя", "мои", "ты", "вы", "они", "она", "оно",
            "какой", "какая", "какое", "какие", "какого", "сколько", "куда", "откуда", "почему",
            "зачем", "чей", "кто", "можно", "нужно", "надо", "очень", "этот", "этой", "этого",
            "свой", "своя", "свои", "тебя", "есть", "быть", "был", "была", "были", "через", "после",
            "перед", "числа", "стоит", "уже", "еще", "ещё", "так", "там", "тут", "здесь",
            "the", "and", "for", "with", "that", "this", "from", "are", "was", "have"
        )
    }
}
