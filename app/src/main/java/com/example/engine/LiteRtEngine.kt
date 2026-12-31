package com.example.engine

import android.content.Context
import android.os.SystemClock
import com.example.actions.RawToolCall
import com.example.model.ComputeBackend
import com.example.model.GenerationConfig
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import com.google.ai.edge.litertlm.ToolChoice
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class LiteRtEngine(
  private val context: Context,
) : LlmEngine {

  private val lifecycleMutex = Mutex()

  @Volatile
  private var engine: Engine? = null

  @Volatile
  private var conversation: Conversation? = null

  @Volatile
  private var loadedBackend: ComputeBackend? = null

  @Volatile
  private var activeConversationConfig: GenerationConfig? = null

  private val initializedFlag = AtomicBoolean(false)
  private val generatingFlag = AtomicBoolean(false)
  private val engineClosedFlag = AtomicBoolean(false)
  private val conversationClosedFlag = AtomicBoolean(false)
  private val conversationNeedsReset = AtomicBoolean(false)
  private val cancelRequested = AtomicBoolean(false)

  @Volatile
  private var activeGenerationDone: CompletableDeferred<Unit>? = null

  @Volatile
  private var pendingInitialMessages: List<Pair<String, String>> = emptyList()

  override val isInitialized: Boolean
    get() = initializedFlag.get() && engine != null && !engineClosedFlag.get()

  override val activeBackend: ComputeBackend?
    get() = if (isInitialized) loadedBackend else null

  override val isGenerating: Boolean
    get() = generatingFlag.get()

  override suspend fun load(modelPath: String, backend: ComputeBackend): Long =
    load(modelPath = modelPath, backend = backend, enableVision = false, maxNumTokens = null)

  override suspend fun load(
    modelPath: String,
    backend: ComputeBackend,
    enableVision: Boolean,
  ): Long = load(
    modelPath = modelPath,
    backend = backend,
    enableVision = enableVision,
    maxNumTokens = null,
  )

  override suspend fun load(
    modelPath: String,
    backend: ComputeBackend,
    enableVision: Boolean,
    maxNumTokens: Int?,
  ): Long =
    withContext(Dispatchers.IO) {
      lifecycleMutex.withLock {
        val modelFile = File(modelPath)
        if (!modelFile.exists() || !modelFile.isFile || modelFile.length() <= 0L) {
          throw EngineLoadException(
            backend = backend,
            message = "Файл модели не найден или пуст: $modelPath",
          )
        }

        // Release any previous instance strictly after active generation finishes.
        closeInternalLocked()

        val nativeBackend = when (backend) {
          ComputeBackend.CPU -> Backend.CPU()
          ComputeBackend.GPU -> Backend.GPU()
        }

        val config = EngineConfig(
          modelPath = modelPath,
          backend = nativeBackend,
          visionBackend = if (enableVision) nativeBackend else null,
          maxNumTokens = maxNumTokens,
          maxNumImages = if (enableVision) 1 else null,
          cacheDir = context.cacheDir.path,
        )

        val candidateEngine = Engine(config)
        val startMs = SystemClock.elapsedRealtime()
        try {
          candidateEngine.initialize()
        } catch (t: Throwable) {
          // Per contract: do NOT call close() if initialize() threw an exception.
          engine = null
          conversation = null
          loadedBackend = null
          initializedFlag.set(false)
          engineClosedFlag.set(true)
          conversationClosedFlag.set(true)

          val detail = t.message?.takeIf { it.isNotBlank() } ?: t::class.java.simpleName
          throw EngineLoadException(
            backend = backend,
            message = "Ошибка инициализации ${backend.label}: $detail",
            cause = t,
          )
        }

        val elapsedMs = SystemClock.elapsedRealtime() - startMs

        engine = candidateEngine
        loadedBackend = backend
        initializedFlag.set(true)
        engineClosedFlag.set(false)
        conversationClosedFlag.set(true)
        conversationNeedsReset.set(true)
        cancelRequested.set(false)

        return@withLock elapsedMs
      }
    }

  override fun generate(
    prompt: String,
    generationConfig: GenerationConfig,
  ): Flow<String> = generate(
    prompt = prompt,
    generationConfig = generationConfig,
    imageBytes = null,
  )

  override fun generate(
    prompt: String,
    generationConfig: GenerationConfig,
    imageBytes: ByteArray?,
  ): Flow<String> = flow {
    val activeEngine = lifecycleMutex.withLock {
      val current = engine
      if (!initializedFlag.get() || current == null || engineClosedFlag.get()) {
        throw IllegalStateException("Движок не загружен.")
      }
      if (generatingFlag.get()) {
        throw IllegalStateException("Генерация уже выполняется.")
      }
      current
    }

    val doneSignal = CompletableDeferred<Unit>()
    activeGenerationDone = doneSignal
    generatingFlag.set(true)
    cancelRequested.set(false)
    val thinkingConfig = ThinkingConfig(
      enableThinking = generationConfig.enableThinking,
      thinkingTokenBudget = generationConfig.thinkingTokenBudget,
    )
    val thinkFilter = ThinkTagFilter()

    try {
      val activeConversation = ensureConversation(activeEngine, generationConfig)
      val responseFlow = if (imageBytes != null && imageBytes.isNotEmpty()) {
        // Gemma 4 LiteRT-LM expects image content before text content.
        val multimodalContents = Contents.of(
          Content.ImageBytes(imageBytes),
          Content.Text(prompt),
        )
        activeConversation.sendMessageAsync(
          contents = multimodalContents,
          maxOutputToken = generationConfig.maxOutputToken,
          thinkingConfig = thinkingConfig,
          toolChoice = ToolChoice.None,
        )
      } else {
        activeConversation.sendMessageAsync(
          text = prompt,
          maxOutputToken = generationConfig.maxOutputToken,
          thinkingConfig = thinkingConfig,
          toolChoice = ToolChoice.None,
        )
      }
      responseFlow.collect { message ->
        if (cancelRequested.get()) {
          throw CancellationException("Генерация остановлена пользователем.")
        }
        // Read only visible contents; message.channels carries separate reasoning channels.
        val rawChunk = message.contents.toString()
        val visibleChunk = thinkFilter.process(rawChunk)
        if (visibleChunk.isNotEmpty()) {
          emit(visibleChunk)
        }
      }
      val trailing = thinkFilter.flush()
      if (trailing.isNotEmpty()) {
        emit(trailing)
      }
    } catch (ce: CancellationException) {
      conversationNeedsReset.set(true)
      try {
        conversation?.cancelProcess()
      } catch (_: Throwable) {
        // Ignore cancellation race during teardown.
      }
      throw ce
    } catch (t: Throwable) {
      if (cancelRequested.get()) {
        conversationNeedsReset.set(true)
        throw CancellationException("Генерация остановлена пользователем.", t)
      }
      throw t
    } finally {
      generatingFlag.set(false)
      activeGenerationDone = null
      doneSignal.complete(Unit)
    }
  }.flowOn(Dispatchers.IO)

  override suspend fun proposeToolCall(
    rawUserPrompt: String,
    systemInstruction: String,
  ): RawToolCall? = withContext(Dispatchers.IO) {
    val trimmed = rawUserPrompt.trim()
    if (trimmed.isEmpty()) return@withContext null

    lifecycleMutex.withLock {
      val activeEngine = engine
      if (!initializedFlag.get() || activeEngine == null || engineClosedFlag.get() || generatingFlag.get()) {
        return@withLock null
      }

      var toolConversation: Conversation? = null
      try {
        toolConversation = activeEngine.createConversation(
          ConversationConfig(
            systemInstruction = Contents.of(systemInstruction),
            tools = LiteRtToolBridge.toolProviders(),
            samplerConfig = SamplerConfig(
              topK = 20,
              topP = 0.9,
              temperature = 0.0,
            ),
            automaticToolCalling = false,
            maxOutputToken = 128,
            thinkingConfig = ThinkingConfig(
              enableThinking = false,
              thinkingTokenBudget = 0,
            ),
          ),
        )
        val response = toolConversation.sendMessage(
          text = trimmed,
          maxOutputToken = 128,
          thinkingConfig = ThinkingConfig(enableThinking = false, thinkingTokenBudget = 0),
          toolChoice = ToolChoice.Auto,
        )
        val firstCall = response.toolCalls.firstOrNull() ?: return@withLock null
        RawToolCall(name = firstCall.name, arguments = firstCall.arguments)
      } catch (_: Throwable) {
        null
      } finally {
        try {
          toolConversation?.close()
        } catch (_: Throwable) {
          // Best-effort cleanup of isolated tool-routing conversation.
        }
      }
    }
  }

  override fun cancel() {
    cancelRequested.set(true)
    conversationNeedsReset.set(true)
    val currentConversation = conversation
    if (currentConversation != null && !conversationClosedFlag.get()) {
      try {
        currentConversation.cancelProcess()
      } catch (_: Throwable) {
        // Native side may have already completed before cancel arrived.
      }
    }
  }

  override fun resetConversation() {
    pendingInitialMessages = emptyList()
    conversationNeedsReset.set(true)
  }

  override fun resetConversation(initialMessages: List<Pair<String, String>>) {
    pendingInitialMessages = initialMessages
    conversationNeedsReset.set(true)
  }

  override suspend fun close() = withContext(Dispatchers.IO) {
    lifecycleMutex.withLock {
      closeInternalLocked()
    }
  }

  private suspend fun ensureConversation(
    activeEngine: Engine,
    generationConfig: GenerationConfig,
  ): Conversation =
    lifecycleMutex.withLock {
      val existing = conversation
      if (
        existing != null &&
        !conversationClosedFlag.get() &&
        !conversationNeedsReset.get() &&
        activeConversationConfig == generationConfig
      ) {
        return@withLock existing
      }

      closeConversationLocked()

      val seedPairs = pendingInitialMessages
      pendingInitialMessages = emptyList()
      val initialMessages = buildList {
        seedPairs.forEach { (userText, modelText) ->
          if (userText.isNotBlank()) add(Message.user(Contents.of(userText)))
          if (modelText.isNotBlank()) add(Message.model(Contents.of(modelText)))
        }
      }

      val newConversation = activeEngine.createConversation(
        ConversationConfig(
          systemInstruction = Contents.of(SYSTEM_INSTRUCTION),
          initialMessages = initialMessages,
          samplerConfig = SamplerConfig(
            topK = generationConfig.topK,
            topP = generationConfig.topP,
            temperature = generationConfig.temperature,
          ),
          maxOutputToken = generationConfig.maxOutputToken,
          thinkingConfig = ThinkingConfig(
            enableThinking = generationConfig.enableThinking,
            thinkingTokenBudget = generationConfig.thinkingTokenBudget,
          ),
        ),
      )

      conversation = newConversation
      activeConversationConfig = generationConfig
      conversationClosedFlag.set(false)
      conversationNeedsReset.set(false)
      newConversation
    }

  private suspend fun closeInternalLocked() {
    // Wait for any active generation stream to terminate before closing native handles.
    if (generatingFlag.get()) {
      cancel()
      activeGenerationDone?.await()
    }

    // Close conversation FIRST, then engine — each strictly once.
    closeConversationLocked()
    closeEngineLocked()

    loadedBackend = null
    initializedFlag.set(false)
    cancelRequested.set(false)
  }

  private fun closeConversationLocked() {
    val current = conversation
    conversation = null
    activeConversationConfig = null
    if (current != null && conversationClosedFlag.compareAndSet(false, true)) {
      try {
        current.close()
      } catch (_: Throwable) {
        // Best-effort native cleanup.
      }
    } else {
      conversationClosedFlag.set(true)
    }
  }

  private fun closeEngineLocked() {
    val current = engine
    engine = null
    if (current != null && engineClosedFlag.compareAndSet(false, true)) {
      try {
        current.close()
      } catch (_: Throwable) {
        // Best-effort native cleanup.
      }
    } else {
      engineClosedFlag.set(true)
    }
  }

  companion object {
    const val SYSTEM_INSTRUCTION = "Отвечай кратко, на языке пользователя."
    const val DEFAULT_TOP_K = 40
    const val DEFAULT_TOP_P = 0.95
    const val DEFAULT_TEMPERATURE = 0.7
  }
}
