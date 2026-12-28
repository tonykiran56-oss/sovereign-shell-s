package com.example.model

/**
 * Execution target for chat prompts. Defaults to [PHONE] and never switches to [PC] silently.
 */
enum class ChatTarget(val label: String) {
  PHONE("Телефон"),
  PC("ПК"),
}

data class PcAgentUiState(
  val host: String = DEFAULT_HOST,
  val tokenDraft: String = "",
  val hasSavedToken: Boolean = false,
  val isChecking: Boolean = false,
  val isStreaming: Boolean = false,
  val connectionStatus: String? = null,
  val errorMessage: String? = null,
  val isReachable: Boolean = false,
  val lastResponseBadge: String? = null,
) {
  companion object {
    const val DEFAULT_HOST = "192.168.1.100:8765"
  }
}
