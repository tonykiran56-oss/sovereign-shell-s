package com.example.engine

import com.example.actions.RawToolCall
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

  suspend fun load(
    modelPath: String,
    backend: ComputeBackend,
    enableVision: Boolean,
    maxNumTokens: Int?,
  ): Long = load(modelPath, backend, enableVision)

  fun generate(
    prompt: String,
    generationConfig: GenerationConfig = ChatMode.CHAT.generationConfig,
  ): Flow<String>

  fun generate(
    prompt: String,
    generationConfig: GenerationConfig,
    imageBytes: ByteArray?,
  ): Flow<String> = generate(prompt, generationConfig)

  /**
   * Queries an isolated, non-executing tool-calling conversation on [rawUserPrompt] ONLY.
   * RAG context, file contents, and chat history MUST NEVER be passed here.
   */
  suspend fun proposeToolCall(
    rawUserPrompt: String,
    systemInstruction: String,
  ): RawToolCall? = null

  fun cancel()

  fun resetConversation() {}

  /**
   * Recreates the active Conversation preserving prior `(userPrompt, assistantReply)` turns
   * via `ConversationConfig.initialMessages` without reloading the underlying Engine.
   */
  fun resetConversation(initialMessages: List<Pair<String, String>>) {
    resetConversation()
  }

  suspend fun close()
}

class EngineLoadException(
  val backend: ComputeBackend,
  override val message: String,
  override val cause: Throwable? = null,
) : Exception(message, cause)
