package com.example.data

import com.example.engine.TextEmbeddingEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

data class EmbeddingIndexState(
    val isRunning: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val skippedUpToDate: Int = 0,
    val indexedCount: Int = 0,
    val totalVerifiedCount: Int = 0,
    val modelVersion: String = "",
    val cancelled: Boolean = false,
    val lastError: String? = null,
    val statusMessage: String? = null,
    val lastElapsedMs: Long = 0L,
) {
    val progress: Float
        get() = if (total <= 0) 0f else (done.toFloat() / total.toFloat()).coerceIn(0f, 1f)
}

/**
 * Incremental, cancellable batch indexer that embeds verified entries from `memory.db`
 * using [TextEmbeddingEngine] and stores L2-normalized float32 BLOBs in `fact_embeddings`.
 *
 * - Strictly excludes `staging` entries (only `status = 'verified'` are embedded).
 * - Skips entries whose `(model_id, model_version, content_hash)` already match.
 * - Checks coroutine cancellation between documents so stopping keeps already-written vectors.
 */
class EmbeddingIndexer(
    private val db: MemoryDatabaseHelper,
    private val engine: TextEmbeddingEngine,
) {
    private val _state = MutableStateFlow(
        EmbeddingIndexState(modelVersion = engine.modelVersion)
    )
    val state: StateFlow<EmbeddingIndexState> = _state.asStateFlow()

    fun refreshStats() {
        val stats = db.getEmbeddingStats(
            modelId = engine.modelId,
            modelVersion = engine.modelVersion,
            expectedDims = engine.outputDims,
        )
        _state.update {
            it.copy(
                indexedCount = stats.indexedCount,
                totalVerifiedCount = stats.totalVerifiedCount,
                modelVersion = engine.modelVersion,
            )
        }
    }

    suspend fun indexAllVerified(
        modelPath: String?,
        includeReadme: Boolean = true,
        forceRebuild: Boolean = false,
        onDocumentProcessed: ((done: Int, total: Int) -> Unit)? = null,
    ): EmbeddingIndexState = withContext(Dispatchers.IO) {
        val startNs = System.nanoTime()
        if (forceRebuild) {
            db.clearEmbeddingsForModel(engine.modelId)
        }

        if (!engine.isInitialized) {
            if (modelPath.isNullOrBlank()) {
                val stats = db.getEmbeddingStats(engine.modelId, engine.modelVersion)
                val failed = EmbeddingIndexState(
                    isRunning = false,
                    indexedCount = stats.indexedCount,
                    totalVerifiedCount = stats.totalVerifiedCount,
                    modelVersion = engine.modelVersion,
                    lastError = "Модель эмбеддингов не скачана.",
                    statusMessage = "Сначала скачайте EmbeddingGemma 2 Text 270M.",
                )
                _state.value = failed
                return@withContext failed
            }
            try {
                engine.load(modelPath)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val stats = db.getEmbeddingStats(engine.modelId, engine.modelVersion)
                val failed = EmbeddingIndexState(
                    isRunning = false,
                    indexedCount = stats.indexedCount,
                    totalVerifiedCount = stats.totalVerifiedCount,
                    modelVersion = engine.modelVersion,
                    lastError = t.message ?: t::class.java.simpleName,
                    statusMessage = "Не удалось загрузить модель эмбеддингов: ${t.message ?: t::class.java.simpleName}",
                )
                _state.value = failed
                return@withContext failed
            }
        }

        val pruned = db.pruneOrphanedEmbeddings(
            modelId = engine.modelId,
            modelVersion = engine.modelVersion,
            expectedDims = engine.outputDims,
        )
        val pending = db.getVerifiedEntriesNeedingEmbedding(
            modelId = engine.modelId,
            modelVersion = engine.modelVersion,
            includeReadme = includeReadme,
            expectedDims = engine.outputDims,
        )
        val statsBefore = db.getEmbeddingStats(
            modelId = engine.modelId,
            modelVersion = engine.modelVersion,
            expectedDims = engine.outputDims,
        )
        val skipped = (statsBefore.totalVerifiedCount - pending.size).coerceAtLeast(0)

        if (pending.isEmpty()) {
            val doneState = EmbeddingIndexState(
                isRunning = false,
                done = statsBefore.indexedCount,
                total = statsBefore.totalVerifiedCount,
                skippedUpToDate = skipped,
                indexedCount = statsBefore.indexedCount,
                totalVerifiedCount = statsBefore.totalVerifiedCount,
                modelVersion = engine.modelVersion,
                statusMessage = if (pruned > 0) {
                    "Индекс актуален (${statsBefore.indexedCount}/${statsBefore.totalVerifiedCount}), удалено устаревших: $pruned."
                } else {
                    "Все проверенные записи уже проиндексированы (${statsBefore.indexedCount}/${statsBefore.totalVerifiedCount})."
                },
                lastElapsedMs = (System.nanoTime() - startNs) / 1_000_000L,
            )
            _state.value = doneState
            return@withContext doneState
        }

        _state.value = EmbeddingIndexState(
            isRunning = true,
            done = 0,
            total = pending.size,
            skippedUpToDate = skipped,
            indexedCount = statsBefore.indexedCount,
            totalVerifiedCount = statsBefore.totalVerifiedCount,
            modelVersion = engine.modelVersion,
            statusMessage = "Индексация 0/${pending.size}...",
        )

        var processed = 0
        try {
            for ((factId, entry) in pending) {
                coroutineContext.ensureActive()
                val vector = engine.embedDocument(
                    title = entry.title,
                    content = entry.content,
                )
                coroutineContext.ensureActive()
                val contentHash = VectorMath.contentHash(entry.title, entry.content)
                db.upsertEmbedding(
                    factId = factId,
                    modelId = engine.modelId,
                    modelVersion = engine.modelVersion,
                    contentHash = contentHash,
                    vector = vector,
                )
                processed++
                onDocumentProcessed?.invoke(processed, pending.size)
                _state.update {
                    it.copy(
                        isRunning = true,
                        done = processed,
                        total = pending.size,
                        indexedCount = (statsBefore.indexedCount + processed)
                            .coerceAtMost(statsBefore.totalVerifiedCount),
                        statusMessage = "Индексация $processed/${pending.size}...",
                    )
                }
            }
        } catch (ce: CancellationException) {
            val statsAfter = db.getEmbeddingStats(engine.modelId, engine.modelVersion)
            _state.value = EmbeddingIndexState(
                isRunning = false,
                done = processed,
                total = pending.size,
                skippedUpToDate = skipped,
                indexedCount = statsAfter.indexedCount,
                totalVerifiedCount = statsAfter.totalVerifiedCount,
                modelVersion = engine.modelVersion,
                cancelled = true,
                statusMessage = "Индексация отменена (сохранено: ${statsAfter.indexedCount}/${statsAfter.totalVerifiedCount}).",
                lastElapsedMs = (System.nanoTime() - startNs) / 1_000_000L,
            )
            throw ce
        } catch (t: Throwable) {
            val statsAfter = db.getEmbeddingStats(engine.modelId, engine.modelVersion)
            val failed = EmbeddingIndexState(
                isRunning = false,
                done = processed,
                total = pending.size,
                skippedUpToDate = skipped,
                indexedCount = statsAfter.indexedCount,
                totalVerifiedCount = statsAfter.totalVerifiedCount,
                modelVersion = engine.modelVersion,
                lastError = t.message ?: t::class.java.simpleName,
                statusMessage = "Ошибка индексации: ${t.message ?: t::class.java.simpleName}",
                lastElapsedMs = (System.nanoTime() - startNs) / 1_000_000L,
            )
            _state.value = failed
            return@withContext failed
        }

        val statsAfter = db.getEmbeddingStats(
            modelId = engine.modelId,
            modelVersion = engine.modelVersion,
            expectedDims = engine.outputDims,
        )
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        val finished = EmbeddingIndexState(
            isRunning = false,
            done = processed,
            total = pending.size,
            skippedUpToDate = skipped,
            indexedCount = statsAfter.indexedCount,
            totalVerifiedCount = statsAfter.totalVerifiedCount,
            modelVersion = engine.modelVersion,
            statusMessage = "Готово: +$processed (всего ${statsAfter.indexedCount}/${statsAfter.totalVerifiedCount}, $elapsedMs мс).",
            lastElapsedMs = elapsedMs,
        )
        _state.value = finished
        return@withContext finished
    }
}
