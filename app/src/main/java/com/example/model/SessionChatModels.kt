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

data class ChatThreadSummary(
  val id: String,
  val title: String,
  val createdAtMs: Long,
  val updatedAtMs: Long,
  val messageCount: Int,
)

/**
 * Pure session history helpers for UI turn lists.
 * Persistence is handled separately by ChatHistoryDatabaseHelper ("chat_history.db").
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

/**
 * R4 context usage & bounded history replay helpers backed by ContextBudgetManager.
 * All estimates are approximate when exact tokenizer/KV-cache counts are unavailable from LiteRT.
 */
object ChatContextBudgetHelper {
  private const val MAX_TITLE_LENGTH = 60

  fun buildChatTitle(firstPrompt: String): String {
    val normalized = firstPrompt.replace(Regex("\\s+"), " ").trim()
    if (normalized.isEmpty()) return "Новый чат"
    return if (normalized.length <= MAX_TITLE_LENGTH) {
      normalized
    } else {
      normalized.take(MAX_TITLE_LENGTH - 1).trimEnd() + "…"
    }
  }

  fun toBudgetMessages(turns: List<ChatSessionTurn>): List<ChatMessage> {
    val messages = ArrayList<ChatMessage>(turns.size * 2)
    for (turn in turns) {
      val prompt = turn.prompt.trim()
      if (prompt.isNotEmpty()) {
        messages += ChatMessage(
          id = "${turn.id}_u",
          role = "user",
          content = prompt,
          timestamp = turn.timestampMs,
        )
      }
      val reply = turn.response.trim()
      if (reply.isNotEmpty() && turn.errorText.isNullOrBlank()) {
        messages += ChatMessage(
          id = "${turn.id}_a",
          role = "assistant",
          content = reply,
          timestamp = turn.timestampMs,
        )
      }
    }
    return messages
  }

  /**
   * Computes approximate context utilization (`CTX ≈ X%`) across system prompt,
   * active chat turns, pending prompt draft, and optional RAG overhead.
   */
  fun estimateUsage(
    nCtx: Int,
    systemPrompt: String,
    turns: List<ChatSessionTurn>,
    currentPrompt: String,
    injectRagContext: Boolean,
    lastRagChunkCount: Int = 0,
  ): ContextUsageSnapshot {
    val safeCtx = nCtx.coerceAtLeast(ContextBudgetManager.MIN_CONTEXT_WINDOW)
    val sysTokens = ContextBudgetManager.estimateTokens(systemPrompt)
    val turnTokens = toBudgetMessages(turns).sumOf {
      ContextBudgetManager.estimateTokens(it.content) + 6
    }
    val draftTokens = ContextBudgetManager.estimateTokens(currentPrompt)
    val ragTokens = when {
      !injectRagContext -> 0
      lastRagChunkCount > 0 -> lastRagChunkCount * 60
      else -> 0
    }
    val used = (sysTokens + turnTokens + draftTokens + ragTokens).coerceAtLeast(0)
    return ContextUsageSnapshot(usedTokens = used, maxTokens = safeCtx)
  }

  /**
   * Selects only the most recent messages from an opened historical chat that fit
   * within ContextBudgetManager's budget, leaving room for the system prompt,
   * the new user prompt, and model output tokens.
   * Walks strictly backwards from the newest message so one oversized old turn
   * never evicts recent relevant context.
   */
  fun selectHistoryForReplay(
    nCtx: Int,
    systemPrompt: String,
    historyTurns: List<ChatSessionTurn>,
    newUserPrompt: String,
    reservedOutputTokens: Int = ContextBudgetManager.DEFAULT_RESERVED_OUTPUT_TOKENS,
  ): List<ChatMessage> {
    val safeCtx = nCtx.coerceAtLeast(ContextBudgetManager.MIN_CONTEXT_WINDOW)
    val safeReserved = reservedOutputTokens.coerceIn(128, safeCtx / 2)
    val available = (safeCtx - safeReserved).coerceAtLeast(256)
    val sysTokens = ContextBudgetManager.estimateTokens(systemPrompt.trim())
    val newPromptTokens = ContextBudgetManager.estimateTokens(newUserPrompt.trim())
    val postFixed = (available - sysTokens - newPromptTokens).coerceAtLeast(0)
    // Reserve up to half of remaining room (bounded by ContextBudgetManager share) for replay
    val historyBudget = (postFixed * 0.5f).toInt().coerceAtLeast(0)
    if (historyBudget < 16) return emptyList()

    val validMessages = toBudgetMessages(historyTurns)
    if (validMessages.isEmpty()) return emptyList()

    val selected = ArrayList<ChatMessage>()
    var usedTokens = 0
    for (msg in validMessages.asReversed()) {
      val tokenCost = ContextBudgetManager.estimateTokens(msg.content) + 6
      if (usedTokens + tokenCost <= historyBudget) {
        selected.add(0, msg)
        usedTokens += tokenCost
      } else {
        // Stop once older turns no longer fit within the budget so chronological order stays intact.
        break
      }
    }
    return selected
  }

  fun formatHistoryPrefix(messages: List<ChatMessage>): String {
    if (messages.isEmpty()) return ""
    return buildString {
      appendLine("Предыдущий контекст этого чата (только последние сообщения в лимите):")
      for (msg in messages) {
        val roleLabel = if (msg.role == "user") "Пользователь" else "Ассистент"
        appendLine("$roleLabel: ${msg.content.trim()}")
      }
      appendLine()
    }
  }
}

