package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.data.MemoryDatabaseHelper
import com.example.data.MemorySyncEngine
import com.example.data.MemorySyncOutcome
import com.example.data.PcMemorySyncClient
import com.example.data.ReadmeRagIndexer
import com.example.model.ConflictResolutionMode
import com.example.model.MemoryEntry
import com.example.network.LlmNetworkClient
import com.example.viewmodel.ConflictChoice
import com.example.viewmodel.MemoryViewModel
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MemorySyncTest {

  private lateinit var app: Application
  private lateinit var db: MemoryDatabaseHelper

  @Before
  fun setUp() {
    app = ApplicationProvider.getApplicationContext()
    app.deleteDatabase(MemoryDatabaseHelper.DB_NAME)
    db = MemoryDatabaseHelper(app)
  }

  @After
  fun tearDown() {
    db.close()
    app.deleteDatabase(MemoryDatabaseHelper.DB_NAME)
  }

  @Test
  fun sync_neverSendsOrDeletesStagingEntries_andIgnoresCollidingRemoteStaging() {
    runBlocking {
      val now = System.currentTimeMillis()
      val verified = MemoryEntry(
        id = "fact_1",
        title = "Проект",
        content = "Локальный проверенный факт",
        source = "note",
        timestamp = now,
        updatedAt = now,
        status = MemoryEntry.STATUS_VERIFIED,
      )
      val staging = MemoryEntry(
        id = "stg_1",
        title = "Черновик",
        content = "Секретный черновик STAGING",
        source = MemoryEntry.SOURCE_AFTERTHOUGHT,
        timestamp = now,
        updatedAt = now,
        status = MemoryEntry.STATUS_STAGING,
        confidence = MemoryEntry.DEFAULT_STAGING_CONFIDENCE,
        expiresAt = now + MemoryEntry.STAGING_TTL_MS,
      )
      db.upsertEntry(verified)
      db.upsertEntry(staging)

      val fakeClient = RecordingSyncClient(
        pullResponse = Result.success(
          listOf(
            // Remote tries to overwrite local staging id
            staging.copy(content = "Перезапись с ПК", status = MemoryEntry.STATUS_VERIFIED),
            // Remote sends its own staging entry
            MemoryEntry(
              id = "remote_stg",
              title = "ПК черновик",
              content = "Черновик с ПК",
              source = "PC",
              timestamp = now,
              updatedAt = now,
              status = MemoryEntry.STATUS_STAGING,
            ),
            // Legitimate verified entry from PC
            MemoryEntry(
              id = "pc_2",
              title = "С ПК",
              content = "Подтверждённый факт с ПК",
              source = "PC",
              timestamp = now + 1000,
              updatedAt = now + 1000,
              status = MemoryEntry.STATUS_VERIFIED,
            ),
          ),
        ),
      )

      val engine = MemorySyncEngine(db, fakeClient)
      val outcome = engine.performSync("http://192.168.1.100:8765", "", ConflictResolutionMode.LAST_WRITE_WINS)
      assertTrue(outcome is MemorySyncOutcome.Completed)
      val completed = outcome as MemorySyncOutcome.Completed

      // Outgoing payloads (both pull and commit) must exclude STAGING completely.
      assertFalse(fakeClient.lastPullSent.any { it.id == "stg_1" || it.isStaging })
      assertFalse(fakeClient.lastCommitSent.any { it.id == "stg_1" || it.id == "remote_stg" || it.isStaging })
      assertEquals(1, completed.summary.received) // only pc_2
      assertEquals(2, completed.summary.sent) // fact_1 + pc_2
      assertEquals(0, completed.summary.conflicts)

      // Local STAGING must survive untouched; remote staging must not be imported.
      val allAfter = db.getAllEntries().associateBy { it.id }
      assertEquals("Секретный черновик STAGING", allAfter["stg_1"]?.content)
      assertEquals(MemoryEntry.STATUS_STAGING, allAfter["stg_1"]?.status)
      assertFalse(allAfter.containsKey("remote_stg"))
      assertTrue(allAfter.containsKey("pc_2"))
    }
  }

  @Test
  fun sync_neverSendsOrDeletesLocalRagEntries_andIgnoresRemoteRagSources() {
    runBlocking {
      val now = System.currentTimeMillis()
      val ragReadme = MemoryEntry(
        id = "readme_001",
        title = "Справка",
        content = "Локальный справочный блок README",
        source = ReadmeRagIndexer.README_SOURCE,
        timestamp = now,
        updatedAt = now,
        status = MemoryEntry.STATUS_VERIFIED,
      )
      val ragFile = MemoryEntry(
        id = "file_001",
        title = "Документ",
        content = "Локальный кусок из файла notes.md",
        source = "${ReadmeRagIndexer.FILE_SOURCE_PREFIX}notes.md",
        timestamp = now,
        updatedAt = now,
        status = MemoryEntry.STATUS_VERIFIED,
      )
      val ragCode = MemoryEntry(
        id = "code_001",
        title = "Код",
        content = "fun hello() = Unit",
        source = ReadmeRagIndexer.CODE_SOURCE,
        timestamp = now,
        updatedAt = now,
        status = MemoryEntry.STATUS_VERIFIED,
      )
      val userNote = MemoryEntry(
        id = "note_1",
        title = "Заметка",
        content = "Обычная заметка пользователя",
        source = "note",
        timestamp = now,
        updatedAt = now,
        status = MemoryEntry.STATUS_VERIFIED,
      )
      db.upsertEntry(ragReadme)
      db.upsertEntry(ragFile)
      db.upsertEntry(ragCode)
      db.upsertEntry(userNote)

      val fakeClient = RecordingSyncClient(
        pullResponse = Result.success(
          listOf(
            MemoryEntry(
              id = "remote_rag",
              title = "ПК readme",
              content = "Чужой блок справки",
              source = ReadmeRagIndexer.README_SOURCE,
              timestamp = now,
              updatedAt = now,
            ),
            MemoryEntry(
              id = "remote_file_rag",
              title = "ПК file",
              content = "Чужой файл",
              source = "file:pc.txt",
              timestamp = now,
              updatedAt = now,
            ),
          ),
        ),
      )

      val engine = MemorySyncEngine(db, fakeClient)
      val outcome = engine.performSync("http://192.168.1.100:8765", "", ConflictResolutionMode.LAST_WRITE_WINS)
      assertTrue(outcome is MemorySyncOutcome.Completed)

      // Outgoing payloads must exclude ALL RAG sources.
      assertEquals(listOf("note_1"), fakeClient.lastPullSent.map { it.id })
      assertEquals(listOf("note_1"), fakeClient.lastCommitSent.map { it.id })

      // Defense-in-depth inside LlmNetworkClient serializer as well.
      val serialized = LlmNetworkClient.serializeEntriesForPcSync(
        listOf(ragReadme, ragFile, ragCode, userNote),
      )
      assertEquals(1, serialized.length())
      assertEquals("note_1", serialized.getJSONObject(0).getString("id"))

      // All local RAG chunks must remain intact; remote RAG entries ignored.
      val afterIds = db.getAllEntries().map { it.id }.toSet()
      assertTrue(afterIds.contains("readme_001"))
      assertTrue(afterIds.contains("file_001"))
      assertTrue(afterIds.contains("code_001"))
      assertTrue(afterIds.contains("note_1"))
      assertFalse(afterIds.contains("remote_rag"))
      assertFalse(afterIds.contains("remote_file_rag"))
    }
  }

  @Test
  fun sync_onPullOrCommitNetworkError_leavesPhoneMemoryCompletelyUnchanged() {
    runBlocking {
      val now = System.currentTimeMillis()
      val v1 = MemoryEntry("v_1", "Факт", "Исходный проверенный текст", "note", now, now, MemoryEntry.STATUS_VERIFIED)
      val stg = MemoryEntry("s_1", "Черновик", "Исходный черновик", MemoryEntry.SOURCE_AFTERTHOUGHT, now, now, MemoryEntry.STATUS_STAGING)
      val rag = MemoryEntry("r_1", "RAG", "Исходный RAG блок", ReadmeRagIndexer.README_SOURCE, now, now, MemoryEntry.STATUS_VERIFIED)
      db.upsertEntry(v1)
      db.upsertEntry(stg)
      db.upsertEntry(rag)
      val beforeSnapshot = db.getAllEntries().associateBy { it.id }

      // 1) Failure during pull_and_merge
      val failPull = RecordingSyncClient(
        pullResponse = Result.failure(IOException("Сеть недоступна")),
      )
      val pullOutcome = MemorySyncEngine(db, failPull)
        .performSync("http://192.168.1.100:8765", "", ConflictResolutionMode.LAST_WRITE_WINS)
      assertTrue(pullOutcome is MemorySyncOutcome.Failed)
      assertEquals(beforeSnapshot, db.getAllEntries().associateBy { it.id })

      // 2) Pull succeeds with replacement data, but commit fails
      val failCommit = RecordingSyncClient(
        pullResponse = Result.success(
          listOf(
            v1.copy(content = "Новый текст с ПК", updatedAt = now + 5000),
            MemoryEntry("v_new", "Новый", "Добавлен с ПК", "PC", now + 5000, now + 5000),
          ),
        ),
        commitResponse = Result.failure(IOException("Таймаут commit")),
      )
      val commitOutcome = MemorySyncEngine(db, failCommit)
        .performSync("http://192.168.1.100:8765", "", ConflictResolutionMode.LAST_WRITE_WINS)
      assertTrue(commitOutcome is MemorySyncOutcome.Failed)
      assertEquals(beforeSnapshot, db.getAllEntries().associateBy { it.id })
    }
  }

  @Test
  fun sync_updatesFtsIndex_findsNewTextAndDoesNotFindOldText() {
    runBlocking {
      val now = System.currentTimeMillis()
      val oldEntry = MemoryEntry(
        id = "f_update",
        title = "Сервер",
        content = "Адрес сервера старыйальфа",
        source = "note",
        timestamp = now,
        updatedAt = now,
      )
      db.upsertEntry(oldEntry)
      assertTrue(db.searchEntries("старыйальфа").entries.any { it.id == "f_update" })

      val triggerLogEvents = mutableListOf<String>()
      db.writableDatabase.execSQL("CREATE TABLE sync_trigger_log (event TEXT NOT NULL)")
      db.writableDatabase.execSQL(
        """
        CREATE TRIGGER test_sync_facts_ad AFTER DELETE ON facts BEGIN
          INSERT INTO sync_trigger_log(event) VALUES ('DELETE');
        END
        """.trimIndent(),
      )
      db.writableDatabase.execSQL(
        """
        CREATE TRIGGER test_sync_facts_ai AFTER INSERT ON facts BEGIN
          INSERT INTO sync_trigger_log(event) VALUES ('INSERT');
        END
        """.trimIndent(),
      )

      val fakeClient = RecordingSyncClient(
        pullResponse = Result.success(
          listOf(
            oldEntry.copy(
              content = "Адрес сервера новыйбета",
              updatedAt = now + 10_000,
            ),
          ),
        ),
      )
      val outcome = MemorySyncEngine(db, fakeClient)
        .performSync("http://192.168.1.100:8765", "", ConflictResolutionMode.LAST_WRITE_WINS)
      assertTrue(outcome is MemorySyncOutcome.Completed)

      db.readableDatabase.rawQuery("SELECT event FROM sync_trigger_log ORDER BY rowid ASC", null).use { c ->
        while (c.moveToNext()) triggerLogEvents.add(c.getString(0))
      }
      assertEquals(listOf("DELETE", "INSERT"), triggerLogEvents)

      val newSearch = db.searchEntries("новыйбета")
      val oldSearch = db.searchEntries("старыйальфа")
      assertTrue(newSearch.entries.any { it.id == "f_update" })
      assertTrue("Old replaced text must not be found after sync", oldSearch.entries.isEmpty())
      if (db.isFts5Ready()) {
        assertTrue("FTS5 integrity check must pass after sync", db.verifyFtsIntegrity())
      }
    }
  }

  @Test
  fun sync_manualConflicts_supportKeepPhoneTakePcAndKeepBoth() {
    runBlocking {
      val now = System.currentTimeMillis()
      val local = MemoryEntry("c_1", "План", "Локальныйплан на понедельник", "note", now, now)
      val remote = MemoryEntry("c_1", "План", "Серверныйплан на вторник", "PC", now, now + 500)

      // KEEP_PHONE
      db.upsertEntry(local)
      val client1 = RecordingSyncClient(Result.success(listOf(remote)))
      val engine1 = MemorySyncEngine(db, client1)
      val needs1 = engine1.performSync("http://192.168.1.100:8765", "", ConflictResolutionMode.MANUAL) as MemorySyncOutcome.NeedsResolution
      val done1 = engine1.resolveConflict(needs1.pending, "c_1", ConflictChoice.KEEP_PHONE, "http://192.168.1.100:8765", "") as MemorySyncOutcome.Completed
      assertEquals("Локальныйплан на понедельник", db.getAllEntries().first { it.id == "c_1" }.content)
      assertEquals(1, done1.summary.conflicts)
      assertEquals(1, done1.summary.received)
      assertEquals(1, done1.summary.sent)
      assertTrue(done1.summary.formatStatus().contains("получено 1"))
      assertTrue(done1.summary.formatStatus().contains("отправлено 1"))
      assertTrue(done1.summary.formatStatus().contains("конфликтов 1"))

      // TAKE_PC (also verify FTS index updates)
      db.replaceAllEntries(listOf(local))
      val client2 = RecordingSyncClient(Result.success(listOf(remote)))
      val engine2 = MemorySyncEngine(db, client2)
      val needs2 = engine2.performSync("http://192.168.1.100:8765", "", ConflictResolutionMode.MANUAL) as MemorySyncOutcome.NeedsResolution
      engine2.resolveConflict(needs2.pending, "c_1", ConflictChoice.TAKE_PC, "http://192.168.1.100:8765", "")
      assertEquals("Серверныйплан на вторник", db.getAllEntries().first { it.id == "c_1" }.content)
      assertTrue(db.searchEntries("Серверныйплан").entries.isNotEmpty())
      assertTrue(db.searchEntries("Локальныйплан").entries.isEmpty())

      // KEEP_BOTH
      db.replaceAllEntries(listOf(local))
      val client3 = RecordingSyncClient(Result.success(listOf(remote)))
      val engine3 = MemorySyncEngine(db, client3)
      val needs3 = engine3.performSync("http://192.168.1.100:8765", "", ConflictResolutionMode.MANUAL) as MemorySyncOutcome.NeedsResolution
      val done3 = engine3.resolveConflict(needs3.pending, "c_1", ConflictChoice.KEEP_BOTH, "http://192.168.1.100:8765", "") as MemorySyncOutcome.Completed
      val entries3 = db.getAllEntries()
      assertEquals(2, entries3.size)
      assertTrue(entries3.any { it.content == local.content })
      assertTrue(entries3.any { it.content == remote.content && it.title.endsWith("(ПК)") })
      assertEquals(2, done3.summary.sent)
    }
  }

  @Test
  fun viewModel_doesNotAutoSyncOnCreation() {
    val vm = MemoryViewModel(app)
    val fake = RecordingSyncClient(Result.success(emptyList()))
    vm.setSyncClientForTest(fake)
    assertEquals(0, fake.pullCalls)
    assertEquals(0, fake.commitCalls)
    assertFalse(vm.uiState.value.isSyncingMemory)
  }

  @Test
  fun networkClient_syncAndCommitRejectPublicHttp_andParseApi24SafeTimestamps() {
    runBlocking {
      val client = LlmNetworkClient()
      assertTrue(client.syncMemoryWithPc("http://8.8.8.8:8765", "tok", emptyList()).isFailure)
      assertTrue(client.commitMemoryToPc("http://100.128.0.1:8765", "tok", emptyList()).isFailure)

      val parsed = LlmNetworkClient.parseRemoteMemoryEntries(
        """
        {
          "entries": [
            {"id":"e1","title":"T1","content":"Hello","created_at":"2026-12-28T10:00:00Z","status":"verified"},
            {"id":"e2","title":"T2","fact":"Draft","timestamp":1700000000000,"status":"staging"},
            ["Legacy fact", 1700000001000]
          ]
        }
        """.trimIndent(),
      )
      assertEquals(3, parsed.size)
      assertEquals("e1", parsed[0].id)
      assertTrue(parsed[0].timestamp > 0L)
      assertEquals(MemoryEntry.STATUS_STAGING, parsed[1].status)
      assertEquals("Legacy fact", parsed[2].content)
    }
  }

  private class RecordingSyncClient(
    private val pullResponse: Result<List<MemoryEntry>>,
    private val commitResponse: Result<Unit> = Result.success(Unit),
  ) : PcMemorySyncClient {
    var pullCalls = 0
    var commitCalls = 0
    var lastPullSent: List<MemoryEntry> = emptyList()
    var lastCommitSent: List<MemoryEntry> = emptyList()

    override suspend fun pullAndMerge(
      pcHost: String,
      authToken: String,
      localEntries: List<MemoryEntry>,
    ): Result<List<MemoryEntry>> {
      pullCalls++
      lastPullSent = localEntries
      return pullResponse
    }

    override suspend fun commit(
      pcHost: String,
      authToken: String,
      mergedEntries: List<MemoryEntry>,
    ): Result<Unit> {
      commitCalls++
      lastCommitSent = mergedEntries
      return commitResponse
    }
  }
}
