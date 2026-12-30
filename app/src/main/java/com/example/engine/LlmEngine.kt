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

  suspend fun load(modelPath: String, backend: ComputeBackend, enableVision: Boolean): Long =
    load(modelPath, backend)

  fun generate(
    prompt: String,
    generationConfig: GenerationConfig = ChatMode.CHAT.generationConfig,
  ): Flow<String>

  fun generate(
    prompt: String,
    generationConfig: GenerationConfig,
    imageBytes: ByteArray?,
  ): Flow<String> = generate(prompt, generationConfig)

  fun cancel()

  fun resetConversation() {}

  suspend fun close()
}

class EngineLoadException(
  val backend: ComputeBackend,
  override val message: String,
  override val cause: Throwable? = null,
) : Exception(message, cause)
