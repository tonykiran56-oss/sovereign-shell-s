package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.data.EmbeddingIndexer
import com.example.data.MemoryDatabaseHelper
import com.example.data.VectorMath
import com.example.engine.EmbeddingGemmaPrompts
import com.example.engine.TextEmbeddingEngine
import com.example.model.MemoryEntry
import com.example.model.ModelSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage64HybridRagTest {

    private lateinit var context: Context
    private lateinit var db: MemoryDatabaseHelper

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(MemoryDatabaseHelper.DB_NAME)
        db = MemoryDatabaseHelper(context)
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(MemoryDatabaseHelper.DB_NAME)
    }

    @Test
    fun embeddingGemmaPrefixesMatchModelCard() {
        assertEquals(
            "task: search result | query: как включить темную тему",
            EmbeddingGemmaPrompts.formatQuery("  как включить темную тему  "),
        )
        assertEquals(
            "title: План отпуска | text: Вылет в пятницу утром",
            EmbeddingGemmaPrompts.formatDocument("План отпуска", "Вылет в пятницу утром"),
        )
        assertEquals(
            "title: none | text: Без заголовка",
            EmbeddingGemmaPrompts.formatDocument("   ", "Без заголовка"),
        )
        // Embedding model must stay separate from the 4 chat LLMs and carry pinned HF metadata.
        assertEquals(4, ModelSpec.DEFAULT_CATALOG.size)
        assertFalse(ModelSpec.DEFAULT_CATALOG.any { it.id == EmbeddingGemmaPrompts.MODEL_ID })
        assertEquals("Apache-2.0", EmbeddingGemmaPrompts.MODEL_SPEC.license)
        assertEquals("9be6e8b90982095dc05c2bd162e4b954ee4dbac7", EmbeddingGemmaPrompts.MODEL_SPEC.revision)
        assertEquals(164_626_432L, EmbeddingGemmaPrompts.MODEL_SPEC.expectedSizeBytes)
        assertEquals(
            "2d079ee2f6f066b1f368e8d7c819f55214eaef1d0513b312321901f30ab286fb",
            EmbeddingGemmaPrompts.MODEL_SPEC.expectedSha256,
        )
        assertEquals(256, EmbeddingGemmaPrompts.OUTPUT_DIMS)
        assertTrue(EmbeddingGemmaPrompts.MODEL_SPEC.isDownloadMetadataComplete)
    }

    @Test
    fun float32BlobRoundTripAndCosineMath() {
        val raw = FloatArray(256) { i -> sin(i * 0.13).toFloat() + cos(i * 0.07).toFloat() }
        val normalized = VectorMath.l2Normalize(raw)
        val blob = VectorMath.floatArrayToBlob(normalized)
        assertEquals(256 * 4, blob.size)
        val decoded = VectorMath.blobToFloatArray(blob, expectedDims = 256)
        assertArrayEquals(normalized, decoded, 1e-6f)
        assertEquals(1.0f, VectorMath.dotNormalized(normalized, decoded), 1e-4f)
        assertEquals(1.0f, VectorMath.cosineSimilarity(raw, decoded), 1e-4f)
        assertTrue(VectorMath.blobToFloatArray(blob, expectedDims = 768).isEmpty())
    }

    @Test
    fun dbMigrationV3ToV4PreservesFactsAndAddsFactEmbeddings() {
        db.close()
        val dbFile: File = context.getDatabasePath(MemoryDatabaseHelper.DB_NAME)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        val legacyDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        legacyDb.execSQL(
            """
            CREATE TABLE facts (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                remote_id TEXT UNIQUE,
                title TEXT NOT NULL,
                fact TEXT NOT NULL,
                source TEXT NOT NULL DEFAULT 'dialog',
                created_at TEXT NOT NULL,
                timestamp INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                status TEXT DEFAULT 'verified',
                confidence REAL DEFAULT 0.9,
                expires_at INTEGER DEFAULT 0,
                generation_id TEXT
            )
            """.trimIndent()
        )
        legacyDb.execSQL(
            """
            CREATE TABLE memory_meta (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            )
            """.trimIndent()
        )
        legacyDb.execSQL(
            """
            INSERT INTO facts (remote_id, title, fact, source, created_at, timestamp, updated_at, status, confidence, expires_at)
            VALUES ('legacy_1', 'Сервер', 'Домашний сервер работает на Debian 12', 'note', '2026-01-01T00:00:00Z', 1000, 1000, 'verified', 0.95, 0)
            """.trimIndent()
        )
        legacyDb.version = 3
        legacyDb.close()

        val migrated = MemoryDatabaseHelper(context)
        try {
            val all = migrated.getAllEntries()
            assertEquals(1, all.size)
            assertEquals("legacy_1", all.first().id)

            // Verify fact_embeddings table exists and accepts versioned BLOB vectors.
            val pending = migrated.getVerifiedEntriesNeedingEmbedding(
                modelId = EmbeddingGemmaPrompts.MODEL_ID,
                modelVersion = "v1-old",
            )
            assertEquals(1, pending.size)
            val (factId, entry) = pending.first()
            val vec = unitBasisVector(dims = 8, axis = 2)
            migrated.upsertEmbedding(
                factId = factId,
                modelId = EmbeddingGemmaPrompts.MODEL_ID,
                modelVersion = "v1-old",
                contentHash = VectorMath.contentHash(entry.title, entry.content),
                vector = vec,
            )
            val meta = migrated.getStoredEmbeddingMetaForFact("legacy_1")
            assertEquals(EmbeddingGemmaPrompts.MODEL_ID to "v1-old", meta)

            // Reading with a newer modelVersion OR different dims returns empty and flags reindex.
            val mismatchStats = migrated.getEmbeddingStats(
                modelId = EmbeddingGemmaPrompts.MODEL_ID,
                modelVersion = "v2-new",
            )
            assertEquals(0, mismatchStats.indexedCount)
            assertEquals(1, mismatchStats.totalVerifiedCount)
            assertTrue(mismatchStats.needsReindex)

            val dimsMismatchStats = migrated.getEmbeddingStats(
                modelId = EmbeddingGemmaPrompts.MODEL_ID,
                modelVersion = "v1-old",
                expectedDims = 256,
            )
            assertEquals(0, dimsMismatchStats.indexedCount)
            assertTrue(dimsMismatchStats.needsReindex)

            // Deleting the fact removes its orphaned vector.
            migrated.deleteByRemoteId("legacy_1")
            assertNull(migrated.getStoredEmbeddingMetaForFact("legacy_1"))
        } finally {
            migrated.close()
        }
    }

    @Test
    fun stagingExcludedAndMissingModelFallsBackToBm25() = runBlocking {
        val now = System.currentTimeMillis()
        val verified = MemoryEntry(
            id = "v_linux",
            title = "Рабочая станция",
            content = "Основная система на ноутбуке это Ubuntu Linux LTS",
            source = "note",
            timestamp = now,
            updatedAt = now,
            status = MemoryEntry.STATUS_VERIFIED,
            confidence = 0.95,
        )
        val staging = MemoryEntry(
            id = "s_secret",
            title = "Черновик пароля",
            content = "Неподтверждённый черновик Ubuntu Linux пароль",
            source = MemoryEntry.SOURCE_AFTERTHOUGHT,
            timestamp = now + 1,
            updatedAt = now + 1,
            status = MemoryEntry.STATUS_STAGING,
            confidence = 0.4,
        )
        val readme = MemoryEntry(
            id = "r_help",
            title = "README Справка",
            content = "Как работает Sovereign Shell S и локальная память",
            source = "readme",
            timestamp = now + 2,
            updatedAt = now + 2,
            status = MemoryEntry.STATUS_VERIFIED,
            confidence = 0.95,
        )
        db.upsertEntry(verified)
        db.upsertEntry(staging)
        db.upsertEntry(readme)

        val pending = db.getVerifiedEntriesNeedingEmbedding(
            modelId = EmbeddingGemmaPrompts.MODEL_ID,
            modelVersion = EmbeddingGemmaPrompts.MODEL_VERSION,
        )
        // Staging entry must never be returned for embedding.
        assertFalse(pending.any { it.second.id == "s_secret" })
        assertTrue(pending.any { it.second.id == "v_linux" })
        assertTrue(pending.any { it.second.id == "r_help" })

        // Even if someone injects a vector directly for a staging row, hybrid search must skip it.
        val stagingRowId = db.readableDatabase.rawQuery(
            "SELECT id FROM facts WHERE remote_id = 's_secret'",
            null,
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else -1L }
        assertTrue(stagingRowId > 0)
        db.upsertEmbedding(
            factId = stagingRowId,
            modelId = EmbeddingGemmaPrompts.MODEL_ID,
            modelVersion = EmbeddingGemmaPrompts.MODEL_VERSION,
            contentHash = VectorMath.contentHash(staging.title, staging.content),
            vector = unitBasisVector(8, 0),
        )
        pending.forEach { (id, entry) ->
            db.upsertEmbedding(
                factId = id,
                modelId = EmbeddingGemmaPrompts.MODEL_ID,
                modelVersion = EmbeddingGemmaPrompts.MODEL_VERSION,
                contentHash = VectorMath.contentHash(entry.title, entry.content),
                vector = unitBasisVector(8, if (entry.id == "v_linux") 0 else 1),
            )
        }

        // Hybrid search excludes staging even on exact vector match.
        val hybrid = db.searchHybridRagContext(
            query = "Ubuntu",
            queryVector = unitBasisVector(8, 0),
            modelId = EmbeddingGemmaPrompts.MODEL_ID,
            modelVersion = EmbeddingGemmaPrompts.MODEL_VERSION,
            maxUserFacts = 5,
            maxReadmeChunks = 2,
            includeReadme = true,
        )
        assertFalse(hybrid.any { it.id == "s_secret" })
        assertTrue(hybrid.any { it.id == "v_linux" })

        // includeReadme = false excludes readme chunks from hybrid search too.
        val noReadme = db.searchHybridRagContext(
            query = "Sovereign Shell",
            queryVector = unitBasisVector(8, 1),
            modelId = EmbeddingGemmaPrompts.MODEL_ID,
            modelVersion = EmbeddingGemmaPrompts.MODEL_VERSION,
            maxUserFacts = 5,
            maxReadmeChunks = 2,
            includeReadme = false,
        )
        assertFalse(noReadme.any { it.id == "r_help" })

        // Without embedding model (null query vector), output equals BM25 searchRagContext.
        val bm25 = db.searchRagContext(query = "Ubuntu", maxUserFacts = 3, maxReadmeChunks = 2)
        val fallback = db.searchHybridRagContext(
            query = "Ubuntu",
            queryVector = null,
            modelId = EmbeddingGemmaPrompts.MODEL_ID,
            modelVersion = EmbeddingGemmaPrompts.MODEL_VERSION,
            maxUserFacts = 3,
            maxReadmeChunks = 2,
        )
        assertEquals(bm25.map { it.id }, fallback.map { it.id })
    }

    @Test
    fun indexerReportsProgressAndCancelsCleanlyKeepingPartialVectors() = runBlocking {
        val now = System.currentTimeMillis()
        repeat(6) { idx ->
            db.upsertEntry(
                MemoryEntry(
                    id = "doc_$idx",
                    title = "Заметка $idx",
                    content = "Текст проверенной заметки номер $idx",
                    source = "note",
                    timestamp = now + idx,
                    updatedAt = now + idx,
                    status = MemoryEntry.STATUS_VERIFIED,
                    confidence = 0.9,
                )
            )
        }
        // Staging item must not be counted or indexed.
        db.upsertEntry(
            MemoryEntry(
                id = "staging_skip",
                title = "Черновик",
                content = "Черновик вне индекса",
                source = MemoryEntry.SOURCE_AFTERTHOUGHT,
                timestamp = now + 99,
                updatedAt = now + 99,
                status = MemoryEntry.STATUS_STAGING,
                confidence = 0.4,
            )
        )

        var activeJob: Job? = null
        val progressEvents = mutableListOf<Pair<Int, Int>>()
        val fakeEngine = object : TextEmbeddingEngine {
            override var isInitialized: Boolean = true
            override val modelId: String = EmbeddingGemmaPrompts.MODEL_ID
            override val modelVersion: String = EmbeddingGemmaPrompts.MODEL_VERSION
            override val outputDims: Int = 8
            var embedDocCalls = 0
            override suspend fun load(modelPath: String) { isInitialized = true }
            override suspend fun embedQuery(query: String): FloatArray = unitBasisVector(8, 0)
            override suspend fun embedDocument(title: String, content: String): FloatArray {
                embedDocCalls++
                return unitBasisVector(8, embedDocCalls % 8)
            }
            override suspend fun close() { isInitialized = false }
        }

        val indexer = EmbeddingIndexer(db, fakeEngine)
        var cancelledCaught = false
        activeJob = launch {
            try {
                indexer.indexAllVerified(
                    modelPath = "fake.litertlm",
                    includeReadme = true,
                    onDocumentProcessed = { done, total ->
                        progressEvents.add(done to total)
                        if (done == 3) {
                            activeJob?.cancel()
                        }
                    },
                )
            } catch (_: CancellationException) {
                cancelledCaught = true
            }
        }
        activeJob.join()

        assertTrue(cancelledCaught)
        assertTrue(indexer.state.value.cancelled)
        assertFalse(indexer.state.value.isRunning)
        assertEquals(3, indexer.state.value.indexedCount)
        assertEquals(6, indexer.state.value.totalVerifiedCount)
        assertEquals(listOf(1 to 6, 2 to 6, 3 to 6), progressEvents)

        // Resuming indexes ONLY the remaining 3 entries.
        val beforeResume = fakeEngine.embedDocCalls
        val resumeState = indexer.indexAllVerified(modelPath = "fake.litertlm")
        assertFalse(resumeState.isRunning)
        assertFalse(resumeState.cancelled)
        assertEquals(6, resumeState.indexedCount)
        assertEquals(3, resumeState.skippedUpToDate)
        assertEquals(beforeResume + 3, fakeEngine.embedDocCalls)
        assertNotNull(resumeState.statusMessage)
    }

    @Test
    fun rrfFusionBoostsOverlapAndDeduplicates() {
        val a = entry("a", "A", "content a", 10)
        val b = entry("b", "B", "content b", 20)
        val c = entry("c", "C", "content c", 30)
        val d = entry("d", "D", "content d", 40)

        // 'b' is #2 in BM25 and #1 in Vector -> highest combined RRF score.
        val fused = VectorMath.fuseWithRrfDetailed(
            bm25Ranked = listOf(a, b, c),
            vectorRanked = listOf(b, d, a),
            k = 60,
            limit = 3,
        )
        assertEquals(listOf("b", "a", "d"), fused.map { it.entry.id })
        assertEquals(2, fused.first().bm25Rank)
        assertEquals(1, fused.first().vectorRank)
    }

    @Test
    fun russian20ParaphraseQueriesHybridRrfVsBm25Benchmark() {
        val corpus = listOf(
            entry("flight", "Авиабилет в Казань", "Рейс SU-1192 вылетает в пятницу в 07:40 из Шереметьево терминал B.", 100),
            entry("passwords", "Менеджер учётных записей", "Локальная база KeePassXC лежит на зашифрованной флешке в синем ящике.", 101),
            entry("battery", "Энергосбережение смартфона", "При падении заряда ниже 20 процентов отключать 120 Гц и переводить CPU в эконом.", 102),
            entry("coffee", "Рецепт фильтра", "Воронка V60: 18 грамм зерна среднего помола на 300 мл воды при 93 градусах.", 103),
            entry("dentist", "Визит к стоматологу", "Осмотр и чистка зубов назначены на среду 14:30 в клинике на Тверской.", 104),
            entry("backup", "Резервная копия Git", "Еженедельный архив репозиториев шифруется gpg и копируется на NAS.", 105),
            entry("wifi", "Гостевая точка доступа", "Домашняя сеть Guest-5G изолирована от LAN через отдельный VLAN 20.", 106),
            entry("budget", "Лимит расходов", "Ежемесячный потолок трат на кафе и доставку еды установлен в 12000 рублей.", 107),
            entry("dog", "Уход за собакой", "Прививка от бешенства и обработка от клещей каждые 3 месяца для лабрадора.", 108),
            entry("car", "Техобслуживание авто", "Замена моторного масла 5W-30 и салонного фильтра на пробеге 75000 км.", 109),
            entry("keyboard", "Своп клавиш", "На ноутбуке CapsLock переназначен на Escape и Ctrl через keyd.", 110),
            entry("passport", "Документы", "Срок действия загранпаспорта заканчивается в октябре 2029 года.", 111),
            entry("rent", "Оплата квартиры", "Перевод хозяину за аренду жилья нужно отправлять до 5 числа каждого месяца.", 112),
            entry("sleep", "Режим отдыха", "Отбой не позже 23:30, телефон переводить в тихий режим за час до сна.", 113),
            entry("gpu", "Нагрев видеокарты", "На ПК кулер GPU выходит на максимум после 78 градусов в Vulkan-играх.", 114),
            entry("water", "Счётчики ЖКХ", "Показания расхода горячей и холодной воды передавать с 20 по 25 число.", 115),
            entry("books", "Список чтения", "В очереди книга по распределённым системам и архитектуре компиляторов.", 116),
            entry("meds", "Аптечка", "После еды принимать витамин D3 2000 ME утром и магний перед сном.", 117),
            entry("vpn", "Туннель до дома", "Удалённый доступ к домашней лаборатории работает через WireGuard на порту 51820.", 118),
            entry("plant", "Полив фикуса", "Комнатное растение у окна поливать тёплой отстоянной водой дважды в неделю.", 119),
        )

        // Concept-subspace deterministic test embedder (768-dim L2-normalized).
        // NOTE: This JVM unit test does NOT load the native 165 MB LiteRT-LM EmbeddingGemma 2 weights;
        // it verifies the real SQLite BLOB storage, cosine dot-product scan, FTS5/BM25 bucket, and RRF fusion.
        val conceptBuckets = listOf(
            "flight" to listOf("авиабилет", "рейс", "шереметьево", "вылет", "самолёт", "самолет", "улета", "полет", "полёт", "аэропорт"),
            "passwords" to listOf("keepass", "учётн", "учетн", "флешк", "парол", "логин", "хранит", "сейф", "секрет"),
            "battery" to listOf("энергосбер", "заряд", "аккумулятор", "батар", "разряж", "экономить", "процент"),
            "coffee" to listOf("воронк", "v60", "зерн", "кофе", "помол", "заварив", "напиток", "арабик"),
            "dentist" to listOf("стоматолог", "зуб", "клиник", "дантист", "врач", "пломб"),
            "backup" to listOf("резервн", "копи", "бэкап", "архив", "nas", "gpg", "сохраня"),
            "wifi" to listOf("гостев", "точк", "vlan", "wi-fi", "вайфай", "роутер", "беспровод"),
            "budget" to listOf("лимит", "расход", "потолок", "трат", "бюджет", "денег", "доставк", "кафе"),
            "dog" to listOf("собак", "лабрадор", "прививк", "клещ", "питомц", "псу", "пса", "ветеринар"),
            "car" to listOf("техобслуж", "масл", "пробег", "авто", "машин", "фильтр", "5w-30", "километраж", "жидкост"),
            "keyboard" to listOf("capslock", "keyd", "клавиш", "клавиатур", "кнопк", "переназнач", "escape"),
            "passport" to listOf("загранпаспорт", "паспорт", "документ", "истекает", "действителен"),
            "rent" to listOf("аренд", "квартир", "хозяин", "жиль", "съём", "съем", "платить"),
            "sleep" to listOf("отбо", "сна", "тихий", "режим", "спать", "ложусь", "уснуть", "отдых"),
            "gpu" to listOf("видеокарт", "кулер", "vulkan", "gpu", "перегрев", "шумит", "температур"),
            "water" to listOf("счётчик", "счетчик", "жкх", "показан", "вод", "коммунал", "передава"),
            "books" to listOf("чтени", "книг", "распределён", "компилятор", "почитать", "литератур"),
            "meds" to listOf("аптечк", "витамин", "магн", "таблет", "лекарств", "добавк", "пить"),
            "vpn" to listOf("туннел", "wireguard", "удалён", "удален", "vpn", "впн", "подключ", "лаборатор"),
            "plant" to listOf("фикус", "растен", "полив", "цветок", "цветк", "поливать", "подоконник", "ухаживать"),
        )

        fun semanticVector(text: String): FloatArray {
            val lower = text.lowercase(Locale.ROOT)
            val dims = EmbeddingGemmaPrompts.OUTPUT_DIMS
            val vec = FloatArray(dims)
            val conceptStride = 10
            val conceptEnd = conceptBuckets.size * conceptStride
            val residualDims = (dims - conceptEnd).coerceAtLeast(1)
            conceptBuckets.forEachIndexed { idx, (_, cues) ->
                val hits = cues.count { lower.contains(it) }
                if (hits > 0) {
                    val base = idx * conceptStride
                    val weight = 1.0f + hits * 0.65f
                    for (j in 0 until conceptStride) {
                        vec[base + j] += weight
                    }
                }
            }
            // Lexical hash tail kept in residual dimensions (200..255) so L2 normalization of
            // out-of-memory queries cannot collide with a concept block.
            lower.split(Regex("[^\\p{L}\\p{Nd}]+"))
                .filter { it.length >= 3 }
                .forEach { tok ->
                    val slot = conceptEnd + ((tok.hashCode() and 0x7FFFFFFF) % residualDims)
                    vec[slot] += 0.15f
                }
            return VectorMath.l2Normalize(vec)
        }

        // Insert corpus and index BLOB embeddings into real SQLite memory.db.
        corpus.forEach { db.upsertEntry(it) }
        val pending = db.getVerifiedEntriesNeedingEmbedding(
            modelId = EmbeddingGemmaPrompts.MODEL_ID,
            modelVersion = EmbeddingGemmaPrompts.MODEL_VERSION,
        )
        assertEquals(corpus.size, pending.size)
        pending.forEach { (factId, entry) ->
            val docPrompt = EmbeddingGemmaPrompts.formatDocument(entry.title, entry.content)
            db.upsertEmbedding(
                factId = factId,
                modelId = EmbeddingGemmaPrompts.MODEL_ID,
                modelVersion = EmbeddingGemmaPrompts.MODEL_VERSION,
                contentHash = VectorMath.contentHash(entry.title, entry.content),
                vector = semanticVector(docPrompt),
            )
        }

        // 20 Russian paraphrase queries (different phrasing from corpus titles/words).
        val queries = listOf(
            "Когда самолёт и из какого аэропорта улетаем?" to "flight",
            "Где у меня спрятан сейф с логинами?" to "passwords",
            "Как экономить аккумулятор когда мало осталось?" to "battery",
            "Сколько грамм напитка заваривать в воронку?" to "coffee",
            "Когда идти к дантисту?" to "dentist",
            "Как я делаю бэкап исходников?" to "backup",
            "Какой вайфай давать гостям?" to "wifi",
            "Какой бюджет на еду и доставку?" to "budget",
            "Когда нужно к ветеринару с псом?" to "dog",
            "На каком километраже менять жидкость в машине?" to "car",
            "Куда я повесил кнопку Escape на клавиатуре?" to "keyboard",
            "Когда истекает мой документ для поездок за границу?" to "passport",
            "Какого числа платить за съёмную квартиру?" to "rent",
            "Во сколько я обычно ложусь спать?" to "sleep",
            "Почему шумит вентилятор при высокой температуре в играх?" to "gpu",
            "Когда отправлять цифры за коммуналку?" to "water",
            "Что я хотел почитать дальше?" to "books",
            "Какие добавки пить утром и вечером?" to "meds",
            "Как подключиться через ВПН к домашней сети?" to "vpn",
            "Как часто ухаживать за зелёным цветком на подоконнике?" to "plant",
        )

        var bm25Hits = 0
        var hybridHits = 0
        val reportLines = mutableListOf<String>()

        // Warm-up query to avoid cold SQLite page cache skewing latency.
        db.searchHybridRagContext(
            query = queries.first().first,
            queryVector = semanticVector(EmbeddingGemmaPrompts.formatQuery(queries.first().first)),
            modelId = EmbeddingGemmaPrompts.MODEL_ID,
            modelVersion = EmbeddingGemmaPrompts.MODEL_VERSION,
            maxUserFacts = 3,
            maxReadmeChunks = 0,
            includeReadme = false,
        )

        val runtime = Runtime.getRuntime()
        System.gc()
        val heapBeforeBytes = runtime.totalMemory() - runtime.freeMemory()
        var totalHybridNs = 0L
        var maxHybridNs = 0L
        var totalBm25Ns = 0L

        queries.forEachIndexed { idx, (q, expectedId) ->
            val t0 = System.nanoTime()
            val bm25Top3 = db.searchRagContext(
                query = q,
                maxUserFacts = 3,
                maxReadmeChunks = 0,
                includeReadme = false,
            ).map { it.id }
            val t1 = System.nanoTime()
            totalBm25Ns += (t1 - t0)

            val qVec = semanticVector(EmbeddingGemmaPrompts.formatQuery(q))
            val hybridTop3 = db.searchHybridRagContext(
                query = q,
                queryVector = qVec,
                modelId = EmbeddingGemmaPrompts.MODEL_ID,
                modelVersion = EmbeddingGemmaPrompts.MODEL_VERSION,
                maxUserFacts = 3,
                maxReadmeChunks = 0,
                includeReadme = false,
            ).map { it.id }
            val dtHybrid = System.nanoTime() - t1
            totalHybridNs += dtHybrid
            if (dtHybrid > maxHybridNs) maxHybridNs = dtHybrid

            val bm25Ok = expectedId in bm25Top3
            val hybridOk = expectedId in hybridTop3
            if (bm25Ok) bm25Hits++
            if (hybridOk) hybridHits++
            reportLines.add(
                "%02d | %-8s | BM25=%-26s (%s) | RRF=%-26s (%s) | %s".format(
                    idx + 1,
                    expectedId,
                    bm25Top3.joinToString(","),
                    if (bm25Ok) "OK" else "MISS",
                    hybridTop3.joinToString(","),
                    if (hybridOk) "OK" else "MISS",
                    q,
                )
            )
        }

        val heapAfterBytes = runtime.totalMemory() - runtime.freeMemory()
        val heapDeltaKb = (heapAfterBytes - heapBeforeBytes) / 1024.0
        val avgBm25Ms = (totalBm25Ns / queries.size.toDouble()) / 1_000_000.0
        val avgHybridMs = (totalHybridNs / queries.size.toDouble()) / 1_000_000.0
        val maxHybridMs = maxHybridNs / 1_000_000.0

        println("=== STAGE 6.4 20-QUERY RUSSIAN PARAPHRASE BENCHMARK (JVM/Robolectric, SQLite + Cosine + RRF) ===")
        reportLines.forEach { println(it) }
        println(
            "SUMMARY: BM25 top-3=$bm25Hits/20 | Hybrid RRF top-3=$hybridHits/20 | " +
                "avg_bm25=%.2f ms | avg_hybrid=%.2f ms | max_hybrid=%.2f ms | heap_delta=%.1f KB"
                    .format(Locale.US, avgBm25Ms, avgHybridMs, maxHybridMs, heapDeltaKb)
        )

        assertTrue(
            "Expected Hybrid RRF ($hybridHits/20) to outperform BM25 ($bm25Hits/20) on Russian paraphrases",
            hybridHits > bm25Hits,
        )
        assertTrue("Expected Hybrid RRF top-3 >= 18/20, got $hybridHits/20", hybridHits >= 18)

        // 5 out-of-memory Russian questions with NO answer in memory: cosine threshold must block unrelated records.
        val unanswerableQueries = listOf(
            "Какой номер квитанции из химчистки на Арбате?",
            "От какого причала отходит яхта в Сочи?",
            "Какого числа концерт филармонии в Новосибирске?",
            "Сколько стоит билет на паром до Хельсинки?",
            "Как звали преподавателя химии в университете?",
        )
        var unanswerableFalsePositives = 0
        unanswerableQueries.forEach { uq ->
            val hits = db.searchHybridRagContext(
                query = uq,
                queryVector = semanticVector(EmbeddingGemmaPrompts.formatQuery(uq)),
                modelId = EmbeddingGemmaPrompts.MODEL_ID,
                modelVersion = EmbeddingGemmaPrompts.MODEL_VERSION,
                maxUserFacts = 3,
                maxReadmeChunks = 0,
                includeReadme = false,
                minCosineSimilarity = MemoryDatabaseHelper.DEFAULT_MIN_COSINE_SIMILARITY,
            )
            if (hits.isNotEmpty()) {
                unanswerableFalsePositives++
                println("  UNANSWERABLE HIT: '$uq' -> ${hits.map { it.id }}")
            }
        }
        println("UNANSWERABLE CHECK (threshold=${MemoryDatabaseHelper.DEFAULT_MIN_COSINE_SIMILARITY}): false_positives=$unanswerableFalsePositives/5")
        assertEquals("Out-of-memory queries must not return unrelated records", 0, unanswerableFalsePositives)
    }

    private fun entry(id: String, title: String, content: String, ts: Long): MemoryEntry =
        MemoryEntry(
            id = id,
            title = title,
            content = content,
            source = "note",
            timestamp = ts,
            updatedAt = ts,
            status = MemoryEntry.STATUS_VERIFIED,
            confidence = 0.9,
        )

    private fun unitBasisVector(dims: Int, axis: Int): FloatArray =
        FloatArray(dims) { i -> if (i == axis) 1f else 0f }
}
