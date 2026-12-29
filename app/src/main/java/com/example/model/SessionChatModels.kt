package com.example.model

enum class ChatMessageSource(val label: String) {
  PHONE("Телефон"),
  PC("ПК"),
}

data class ChatSessionTurn(
  val id: Long,
  val prompt: String,
  val response: String = "",
  val source: ChatMessageSource,
  val isStreaming: Boolean = false,
  val wasStopped: Boolean = false,
  val errorText: String? = null,
  val badge: String? = null,
  val timestampMs: Long = 0L,
)

/**
 * Pure in-memory session history helpers.
 * Never persisted to disk and never appended to prompts sent to the LLM or PC Agent.
 */
object SessionChatHistory {
  fun appendTurn(
    history: List<ChatSessionTurn>,
    id: Long,
    prompt: String,
    source: ChatMessageSource,
    badge: String? = null,
    isStreaming: Boolean = true,
    response: String = "",
    timestampMs: Long = 0L,
  ): List<ChatSessionTurn> {
    return history + ChatSessionTurn(
      id = id,
      prompt = prompt,
      response = response,
      source = source,
      isStreaming = isStreaming,
      badge = badge,
      timestampMs = timestampMs,
    )
  }

  fun updateStreamingResponse(
    history: List<ChatSessionTurn>,
    id: Long,
    response: String,
    badge: String? = null,
  ): List<ChatSessionTurn> {
    val idx = history.indexOfLast { it.id == id }
    if (idx < 0) return history
    val current = history[idx]
    val next = current.copy(
      response = response,
      badge = badge ?: current.badge,
      isStreaming = true,
    )
    if (next == current) return history
    return history.toMutableList().apply { set(idx, next) }
  }

  fun finishTurn(
    history: List<ChatSessionTurn>,
    id: Long,
    response: String? = null,
    wasStopped: Boolean = false,
    errorText: String? = null,
    badge: String? = null,
  ): List<ChatSessionTurn> {
    val idx = history.indexOfLast { it.id == id }
    if (idx < 0) return history
    val current = history[idx]
    val next = current.copy(
      response = response ?: current.response,
      isStreaming = false,
      wasStopped = wasStopped,
      errorText = errorText,
      badge = badge ?: current.badge,
    )
    return history.toMutableList().apply { set(idx, next) }
  }
}
