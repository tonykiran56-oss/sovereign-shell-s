package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.data.MemoryDatabaseHelper
import com.example.data.ReadmeRagIndexer
import com.example.model.MemoryEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Fts5RagSearchTest {

    @Test
    fun `buildFts5MatchQuery removes stop words and applies russian prefix wildcards`() {
        val query = MemoryDatabaseHelper.buildFts5MatchQuery("как мне настроить синхронизация памяти для ПК")
        assertFalse(query.contains("как"))
        assertFalse(query.contains("мне"))
        assertFalse(query.contains("для"))
        assertTrue("Expected prefix wildcard for Russian wordform", query.contains("*"))
        assertTrue(query.contains(" OR "))
    }

    @Test
    fun `searchRagContext finds russian wordforms and preserves user facts on v1 to v2 migration`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath(MemoryDatabaseHelper.DB_NAME)
        if (dbFile.exists()) dbFile.delete()
        dbFile.parentFile?.mkdirs()

        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { v1 ->
            v1.execSQL(
                """
                CREATE TABLE facts (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    remote_id TEXT UNIQUE,
                    title TEXT NOT NULL,
                    fact TEXT NOT NULL,
                    source TEXT NOT NULL,
                    created_at TEXT NOT NULL,
                    timestamp INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL
                )
                """.trimIndent()
            )
            val now = System.currentTimeMillis()
            v1.execSQL(
                "INSERT INTO facts (remote_id, title, fact, source, created_at, timestamp, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                arrayOf<Any>("n1", "Моя заметка", "Купить кабель USB-C", "note", "2026-01-01T00:00:00Z", now, now)
            )
            v1.execSQL(
                "INSERT INTO facts (remote_id, title, fact, source, created_at, timestamp, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                arrayOf<Any>("t1", "TODO", "{\"items\":[{\"task\":\"Обновить агент\"}]}", "todo_json", "2026-01-01T00:00:00Z", now, now)
            )
            v1.execSQL(
                "INSERT INTO facts (remote_id, title, fact, source, created_at, timestamp, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                arrayOf<Any>("s1", "Доставка", "{\"track\":\"RU123456\"}", "sms_json", "2026-01-01T00:00:00Z", now, now)
            )
            v1.version = 1
        }

        val helper = MemoryDatabaseHelper(context)
        try {
            val migratedUsers = helper.getUserEntries()
            val ids = migratedUsers.map { it.id }.toSet()
            assertTrue("note must survive v1->v2 upgrade", "n1" in ids)
            assertTrue("todo_json must survive v1->v2 upgrade", "t1" in ids)
            assertTrue("sms_json must survive v1->v2 upgrade", "s1" in ids)

            helper.upsertEntry(
                MemoryEntry(
                    id = "r1",
                    title = "Настройка синхронизации",
                    content = "Для настройки синхронизации укажите IP и Bearer Token на порту 8765.",
                    source = "readme"
                )
            )
            helper.upsertEntry(
                MemoryEntry(
                    id = "r2",
                    title = "Фонарик",
                    content = "Фонарик включается через CameraManager.setTorchMode.",
                    source = "readme"
                )
            )

            val hits = helper.searchRagContext("как настроить синхронизацию", maxUserFacts = 5, maxReadmeChunks = 3)
            assertTrue("Expected RAG match for Russian wordform", hits.any { it.id == "r1" })
            assertEquals("r1", hits.first { it.source == "readme" }.id)
        } finally {
            helper.close()
        }
    }

    @Test
    fun `quarantine supports rollback gc and confidence weighted ranking`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath(MemoryDatabaseHelper.DB_NAME)
        if (dbFile.exists()) dbFile.delete()
        val helper = MemoryDatabaseHelper(context)
        try {
            val now = System.currentTimeMillis()
            helper.upsertEntry(
                MemoryEntry(
                    id = "verified_1",
                    title = "Протокол связи",
                    content = "Локальный протокол связи работает через Tailscale без облака.",
                    source = MemoryEntry.SOURCE_DIALOG,
                    timestamp = now - 5_000,
                    updatedAt = now - 5_000,
                    status = MemoryEntry.STATUS_VERIFIED,
                    confidence = MemoryEntry.DEFAULT_VERIFIED_CONFIDENCE,
                    expiresAt = 0L
                )
            )
            helper.upsertEntry(
                MemoryEntry(
                    id = "staging_1",
                    title = "Протокол связи",
                    content = "Локальный протокол связи работает через Tailscale без облака.",
                    source = MemoryEntry.SOURCE_DIALOG,
                    timestamp = now,
                    updatedAt = now,
                    status = MemoryEntry.STATUS_STAGING,
                    confidence = MemoryEntry.DEFAULT_STAGING_CONFIDENCE,
                    expiresAt = now + 3_600_000L,
                    generationId = "gen-abc"
                )
            )
            helper.upsertEntry(
                MemoryEntry(
                    id = "expired_1",
                    title = "Устаревший факт",
                    content = "Временная заметка уже истекла.",
                    source = MemoryEntry.SOURCE_DIALOG,
                    timestamp = now - 10_000,
                    updatedAt = now - 10_000,
                    status = MemoryEntry.STATUS_STAGING,
                    confidence = MemoryEntry.DEFAULT_STAGING_CONFIDENCE,
                    expiresAt = now - 1_000L,
                    generationId = "gen-old"
                )
            )

            val ranked = helper.searchRagContext("протокол связи Tailscale", maxUserFacts = 2, maxReadmeChunks = 0)
            assertEquals("verified_1", ranked.first().id)

            val removedExpired = helper.runGarbageCollection(now)
            assertEquals(1, removedExpired)
            assertTrue(helper.getUserEntries().none { it.id == "expired_1" })

            val rolledBack = helper.rollbackByGenerationId("gen-abc")
            assertEquals(1, rolledBack)
            val remainingIds = helper.getUserEntries().map { it.id }.toSet()
            assertTrue("verified_1" in remainingIds)
            assertFalse("staging_1" in remainingIds)
        } finally {
            helper.close()
        }
    }

    @Test
    fun `regression replaceUserEntries preserves staging entries and RAG chunks`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath(MemoryDatabaseHelper.DB_NAME)
        if (dbFile.exists()) dbFile.delete()
        val helper = MemoryDatabaseHelper(context)
        try {
            val now = System.currentTimeMillis()
            helper.upsertEntry(
                MemoryEntry(
                    id = "old_verified",
                    title = "Старый факт",
                    content = "Будет заменён при обновлении пользовательских записей.",
                    source = "note",
                    timestamp = now,
                    updatedAt = now,
                    status = MemoryEntry.STATUS_VERIFIED
                )
            )
            helper.upsertEntry(
                MemoryEntry(
                    id = "staging_keep",
                    title = "Черновик пользователя",
                    content = "Не должен удаляться при replaceUserEntries.",
                    source = MemoryEntry.SOURCE_AFTERTHOUGHT,
                    timestamp = now,
                    updatedAt = now,
                    status = MemoryEntry.STATUS_STAGING,
                    confidence = MemoryEntry.DEFAULT_STAGING_CONFIDENCE,
                    expiresAt = now + MemoryEntry.STAGING_TTL_MS
                )
            )
            helper.upsertEntry(
                MemoryEntry(
                    id = "rag_keep",
                    title = "Справка S",
                    content = "Блок справки Sovereign Shell S.",
                    source = ReadmeRagIndexer.README_SOURCE,
                    timestamp = now,
                    updatedAt = now,
                    status = MemoryEntry.STATUS_VERIFIED
                )
            )

            // Replace verified user entries, also attempting to collide with staging_keep remote_id
            helper.replaceUserEntries(
                listOf(
                    MemoryEntry(
                        id = "new_verified",
                        title = "Новый факт",
                        content = "Актуальная запись после замены.",
                        source = "note",
                        timestamp = now + 1000,
                        updatedAt = now + 1000,
                        status = MemoryEntry.STATUS_VERIFIED
                    ),
                    MemoryEntry(
                        id = "staging_keep",
                        title = "Попытка перезаписать черновик",
                        content = "Не должна затереть локальный staging.",
                        source = "note",
                        timestamp = now + 1000,
                        updatedAt = now + 1000,
                        status = MemoryEntry.STATUS_VERIFIED
                    )
                )
            )

            val all = helper.getAllEntries()
            val allIds = all.map { it.id }.toSet()
            assertFalse("old_verified should be replaced", "old_verified" in allIds)
            assertTrue("new_verified should be inserted", "new_verified" in allIds)
            assertTrue("rag_keep must survive replaceUserEntries", "rag_keep" in allIds)
            assertTrue("staging_keep must survive replaceUserEntries", "staging_keep" in allIds)

            val survivingStaging = all.first { it.id == "staging_keep" }
            assertEquals(MemoryEntry.STATUS_STAGING, survivingStaging.status)
            assertEquals("Черновик пользователя", survivingStaging.title)
            if (helper.isFts5Ready()) {
                assertTrue("FTS5 integrity must remain valid", helper.verifyFtsIntegrity())
            }
        } finally {
            helper.close()
        }
    }

    @Test
    fun `regression upsertEntry updates in place via UPDATE trigger without DELETE`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath(MemoryDatabaseHelper.DB_NAME)
        if (dbFile.exists()) dbFile.delete()
        val helper = MemoryDatabaseHelper(context)
        try {
            // Track SQLite trigger invocations directly (works even when Robolectric SQLite lacks FTS5).
            val db = helper.writableDatabase
            db.execSQL("CREATE TABLE trigger_log (event TEXT NOT NULL, row_id INTEGER NOT NULL)")
            db.execSQL(
                """
                CREATE TRIGGER test_facts_au AFTER UPDATE ON facts BEGIN
                    INSERT INTO trigger_log(event, row_id) VALUES ('UPDATE', new.id);
                END
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TRIGGER test_facts_ad AFTER DELETE ON facts BEGIN
                    INSERT INTO trigger_log(event, row_id) VALUES ('DELETE', old.id);
                END
                """.trimIndent()
            )

            val now = System.currentTimeMillis()
            helper.upsertEntry(
                MemoryEntry(
                    id = "doc_1",
                    title = "Старый заголовок альфа",
                    content = "Уникальное староесловоодин для проверки индекса.",
                    source = "note",
                    timestamp = now,
                    updatedAt = now,
                    status = MemoryEntry.STATUS_VERIFIED
                )
            )

            val rowIdBefore = helper.readableDatabase.rawQuery(
                "SELECT id FROM facts WHERE remote_id = ?",
                arrayOf("doc_1")
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                cursor.getLong(0)
            }

            // Update the same remote_id — previously CONFLICT_REPLACE bypassed facts_au / facts_ad.
            helper.upsertEntry(
                MemoryEntry(
                    id = "doc_1",
                    title = "Новый заголовок бета",
                    content = "Уникальное новоесловодва после обновления.",
                    source = "note",
                    timestamp = now,
                    updatedAt = now + 5_000,
                    status = MemoryEntry.STATUS_VERIFIED
                )
            )

            assertEquals("Row count must remain 1 after upsert", 1, helper.countFacts())

            val rowIdAfter = helper.readableDatabase.rawQuery(
                "SELECT id FROM facts WHERE remote_id = ?",
                arrayOf("doc_1")
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                cursor.getLong(0)
            }
            assertEquals("rowid must stay unchanged on upsert", rowIdBefore, rowIdAfter)

            val events = mutableListOf<String>()
            helper.readableDatabase.rawQuery("SELECT event FROM trigger_log ORDER BY rowid ASC", null).use { c ->
                while (c.moveToNext()) events.add(c.getString(0))
            }
            assertEquals("upsertEntry must fire AFTER UPDATE, never DELETE", listOf("UPDATE"), events)

            val oldRagHits = helper.searchRagContext("староесловоодин", maxUserFacts = 3, maxReadmeChunks = 0)
            assertFalse("Old text must not match", oldRagHits.any { it.content.contains("староесловоодин") })

            val ragHits = helper.searchRagContext("новоесловодва", maxUserFacts = 3, maxReadmeChunks = 0)
            assertTrue(ragHits.any { it.id == "doc_1" && it.title.contains("бета") })

            if (helper.isFts5Ready()) {
                val oldFtsHits = helper.readableDatabase.rawQuery(
                    "SELECT rowid FROM facts_fts WHERE facts_fts MATCH ?",
                    arrayOf("староесловоодин")
                ).use { it.count }
                assertEquals("Old token must be removed from FTS5 index", 0, oldFtsHits)

                val newFtsHits = helper.readableDatabase.rawQuery(
                    "SELECT rowid FROM facts_fts WHERE facts_fts MATCH ?",
                    arrayOf("новоесловодва")
                ).use { it.count }
                assertEquals("New token must be present in FTS5 index", 1, newFtsHits)
                assertTrue("FTS5 integrity-check must pass", helper.verifyFtsIntegrity())
            }
        } finally {
            helper.close()
        }
    }

    @Test
    fun `default help chunks describe only Sovereign Shell S without llama cpp`() {
        val chunks = ReadmeRagIndexer.buildDefaultHelpChunks()
        assertTrue("Expected non-empty default help chunks", chunks.isNotEmpty())
        val combined = chunks.joinToString("\n") { "${it.title} ${it.content}" }.lowercase()
        assertTrue(combined.contains("litert-lm"))
        assertTrue(combined.contains("staging"))
        assertFalse("Default help must not mention llama.cpp", combined.contains("llama.cpp"))
        assertFalse("Default help must not mention GGUF", combined.contains("gguf"))
    }

    @Test
    fun `searchEntries includes staging for UI while ranking verified higher and keeping RAG isolated`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath(MemoryDatabaseHelper.DB_NAME)
        if (dbFile.exists()) dbFile.delete()
        val helper = MemoryDatabaseHelper(context)
        try {
            val now = System.currentTimeMillis()
            helper.upsertEntry(
                MemoryEntry(
                    id = "v_solar",
                    title = "Заметка о батарее",
                    content = "Аккумулятор калибруется перед замером производительности.",
                    source = "note",
                    timestamp = now - 5_000,
                    updatedAt = now - 5_000,
                    status = MemoryEntry.STATUS_VERIFIED,
                    confidence = MemoryEntry.DEFAULT_VERIFIED_CONFIDENCE
                )
            )
            helper.upsertEntry(
                MemoryEntry(
                    id = "s_solar",
                    title = "Заметка о батарее",
                    content = "Аккумулятор калибруется перед замером производительности.",
                    source = MemoryEntry.SOURCE_AFTERTHOUGHT,
                    timestamp = now,
                    updatedAt = now,
                    status = MemoryEntry.STATUS_STAGING,
                    confidence = MemoryEntry.DEFAULT_STAGING_CONFIDENCE,
                    expiresAt = now + MemoryEntry.STAGING_TTL_MS
                )
            )
            helper.upsertEntry(
                MemoryEntry(
                    id = "s_unique",
                    title = "Уникальный черновик",
                    content = "Редкоесловочерновик для проверки поиска по карантину.",
                    source = MemoryEntry.SOURCE_AFTERTHOUGHT,
                    timestamp = now,
                    updatedAt = now,
                    status = MemoryEntry.STATUS_STAGING,
                    confidence = MemoryEntry.DEFAULT_STAGING_CONFIDENCE,
                    expiresAt = now + MemoryEntry.STAGING_TTL_MS
                )
            )

            val uiSearch = helper.searchEntries("батарее аккумулятор", includeStaging = true)
            assertEquals("v_solar", uiSearch.entries.first().id)
            assertTrue("UI search with includeStaging=true must include STAGING", uiSearch.entries.any { it.id == "s_solar" })
            if (helper.isFts5Ready()) {
                assertTrue("Expected FTS5 path when available", uiSearch.usedFts5)
            }

            val stagingOnlyHit = helper.searchEntries("редкоесловочерновик", includeStaging = true)
            assertTrue("UI search must find unique STAGING entry", stagingOnlyHit.entries.any { it.id == "s_unique" })

            val verifiedOnlySearch = helper.searchEntries("редкоесловочерновик", includeStaging = false)
            assertTrue("Search with includeStaging=false must exclude STAGING", verifiedOnlySearch.entries.isEmpty())

            val ragSearch = helper.searchRagContext("редкоесловочерновик", maxUserFacts = 5, maxReadmeChunks = 0)
            assertFalse("RAG context must continue to exclude STAGING", ragSearch.any { it.id == "s_unique" })
        } finally {
            helper.close()
        }
    }

    @Test
    fun `searchEntries handles short substring queries cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath(MemoryDatabaseHelper.DB_NAME)
        if (dbFile.exists()) dbFile.delete()
        val helper = MemoryDatabaseHelper(context)
        try {
            helper.upsertEntry(
                MemoryEntry(
                    id = "id_short",
                    title = "AI",
                    content = "Проверка короткого запроса",
                    source = "note",
                    status = MemoryEntry.STATUS_VERIFIED
                )
            )
            val result = helper.searchEntries("ai", includeStaging = true)
            assertTrue(result.entries.any { it.id == "id_short" })
        } finally {
            helper.close()
        }
    }
}
