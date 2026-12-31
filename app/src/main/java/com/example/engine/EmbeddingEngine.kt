package com.example.engine

import android.content.Context
import com.example.data.ModelManager
import com.example.data.VectorMath
import com.example.model.ComputeBackend
import com.example.model.ModelSpec
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.EmbeddingEngine
import com.google.ai.edge.litertlm.EmbeddingEngineConfig
import com.google.ai.edge.litertlm.EmbeddingOptions
import com.google.ai.edge.litertlm.InputData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Model card prompt formatting and specification for
 * `litert-community/embeddinggemma-2-text-270m-litert-lm`.
 *
 * Kept separate from `ModelSpec.DEFAULT_CATALOG` (the 4 chat LLMs) so the embedding model
 * never appears as a selectable conversation model.
 */
object EmbeddingGemmaPrompts {
    const val MODEL_ID = "embeddinggemma-2-text-270m"
    const val MODEL_FILE_NAME = "embeddinggemma-2-text-270m.litertlm"
    const val MODEL_REVISION = "9be6e8b90982095dc05c2bd162e4b954ee4dbac7"
    const val MODEL_SIZE_BYTES = 164_626_432L
    const val MODEL_SHA256 = "2d079ee2f6f066b1f368e8d7c819f55214eaef1d0513b312321901f30ab286fb"

    /**
     * Schema version stamped into `fact_embeddings.model_version` so changing the model revision,
     * vector dimensions (256d), or prompt formatting invalidates stale vectors cleanly.
     */
    const val OUTPUT_DIMS = 256
    const val MODEL_VERSION = "emb-gemma2-270m-r9be6e8b-d$OUTPUT_DIMS"

    // Asymmetric retrieval prefixes verbatim from the Hugging Face model card:
    // https://huggingface.co/google/embeddinggemma-2
    // Query: `task: search result | query: {query}`
    // Document: `title: {title} | text: {content}` (or `title: none | text: {content}` if no title)
    // Matryoshka truncation (e.g. 256d) MUST be L2-renormalized before cosine similarity.
    const val QUERY_PREFIX = "task: search result | query: "
    const val DOC_TITLE_PREFIX = "title: "
    const val DOC_TEXT_SEPARATOR = " | text: "
    const val EMPTY_TITLE = "none"

    fun formatQuery(query: String): String = QUERY_PREFIX + query.trim()

    fun formatDocument(title: String, content: String): String {
        val cleanTitle = title.trim().ifBlank { EMPTY_TITLE }
        return "$DOC_TITLE_PREFIX$cleanTitle$DOC_TEXT_SEPARATOR${content.trim()}"
    }

    val MODEL_SPEC = ModelSpec(
        id = MODEL_ID,
        displayName = "EmbeddingGemma 2 Text 270M",
        fileName = MODEL_FILE_NAME,
        downloadUrl = "https://huggingface.co/litert-community/embeddinggemma-2-text-270m-litert-lm/resolve/$MODEL_REVISION/$MODEL_FILE_NAME",
        expectedSizeBytes = MODEL_SIZE_BYTES,
        expectedSha256 = MODEL_SHA256,
        license = "Apache-2.0",
        supportedBackends = listOf(ComputeBackend.CPU),
        revision = MODEL_REVISION,
        recommendedMinRamGb = 0,
    )
}

interface TextEmbeddingEngine {
    val isInitialized: Boolean
    val modelId: String
    val modelVersion: String
    val outputDims: Int

    suspend fun load(modelPath: String)
    suspend fun embedQuery(query: String): FloatArray
    suspend fun embedDocument(title: String, content: String): FloatArray
    suspend fun close()
}

/**
 * On-device LiteRT-LM 0.20.0 wrapper over [EmbeddingEngine].
 * Uses CPU backend, L2 normalization, and [EmbeddingGemmaPrompts] task-steered prefixes.
 */
class LiteRtEmbeddingEngine(
    context: Context,
    override val outputDims: Int = EmbeddingGemmaPrompts.OUTPUT_DIMS,
) : TextEmbeddingEngine {

    private val appContext = context.applicationContext
    private val mutex = Mutex()

    @Volatile
    private var engine: EmbeddingEngine? = null

    @Volatile
    private var loadedPath: String? = null

    override val modelId: String = EmbeddingGemmaPrompts.MODEL_ID
    override val modelVersion: String = EmbeddingGemmaPrompts.MODEL_VERSION

    override val isInitialized: Boolean
        get() = engine?.isInitialized() == true

    override suspend fun load(modelPath: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = engine
            if (current != null && current.isInitialized() && loadedPath == modelPath) {
                return@withLock
            }
            runCatching { current?.close() }
            engine = null
            loadedPath = null

            val config = EmbeddingEngineConfig(
                modelPath = modelPath,
                backend = Backend.CPU(),
                visionBackend = null,
                audioBackend = null,
                cacheDir = appContext.cacheDir.absolutePath,
            )
            val created = EmbeddingEngine(config)
            created.initialize()
            engine = created
            loadedPath = modelPath
        }
    }

    override suspend fun embedQuery(query: String): FloatArray {
        val formatted = EmbeddingGemmaPrompts.formatQuery(query)
        return computeNormalized(formatted)
    }

    override suspend fun embedDocument(title: String, content: String): FloatArray {
        val formatted = EmbeddingGemmaPrompts.formatDocument(title = title, content = content)
        return computeNormalized(formatted)
    }

    private suspend fun computeNormalized(text: String): FloatArray = withContext(Dispatchers.IO) {
        mutex.withLock {
            val active = engine
                ?: throw IllegalStateException("Модель эмбеддингов не загружена.")
            val options = EmbeddingOptions(
                normalize = true,
                insertSpecialTokens = true,
                outputSize = outputDims,
            )
            val response = active.computeEmbedding(
                listOf(InputData.Text(text)),
                options,
            )
            VectorMath.l2Normalize(response.embedding)
        }
    }

    override suspend fun close() = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching { engine?.close() }
            engine = null
            loadedPath = null
        }
    }
}

/**
 * Process-scoped holder so Settings (`MemoryViewModel`) and chat RAG (`BenchmarkViewModel`)
 * share a single [TextEmbeddingEngine] instance without double-loading the 270M model into RAM.
 */
object SharedEmbeddingEngine {
    private val lock = Any()

    @Volatile
    private var instance: TextEmbeddingEngine? = null

    fun get(context: Context): TextEmbeddingEngine {
        val current = instance
        if (current != null) return current
        return synchronized(lock) {
            instance ?: LiteRtEmbeddingEngine(context.applicationContext).also { instance = it }
        }
    }

    fun getInstalledModelPath(context: Context): String? {
        val info = ModelManager(context.applicationContext, EmbeddingGemmaPrompts.MODEL_SPEC)
            .inspectLocalModel()
        return info.absolutePath?.takeIf { it.isNotBlank() }
    }

    internal fun setForTest(engine: TextEmbeddingEngine?) {
        synchronized(lock) {
            instance = engine
        }
    }
}
