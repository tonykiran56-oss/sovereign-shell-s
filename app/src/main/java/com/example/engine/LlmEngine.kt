package com.example.engine

import com.example.model.ChatMode
import com.example.model.ComputeBackend
import com.example.model.GenerationConfig
import kotlinx.coroutines.flow.Flow

interface LlmEngine {
  val isInitialized: Boolean
  val activeBackend: ComputeBackend?
  val isGenerating: Boolean

  suspend fun load(modelPath: String, backend: ComputeBackend): Long

  fun generate(
    prompt: String,
    generationConfig: GenerationConfig = ChatMode.CHAT.generationConfig,
  ): Flow<String>

  fun cancel()

  fun resetConversation() {}

  suspend fun close()
}

class EngineLoadException(
  val backend: ComputeBackend,
  override val message: String,
  override val cause: Throwable? = null,
) : Exception(message, cause)
