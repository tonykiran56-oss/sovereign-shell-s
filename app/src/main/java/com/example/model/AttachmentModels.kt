package com.example.model

/**
 * Vision capability checks based strictly on verified LiteRT-LM 0.20.0 API support
 * and confirmed model architectures in the local catalog.
 */
object VisionCapabilityHelper {
  private val VERIFIED_VISION_MODEL_IDS = setOf("gemma-4-e2b-it", "gemma-4-e4b-it")
  private val VERIFIED_VISION_FILE_NAMES = setOf("gemma-4-e2b-it.litertlm", "gemma-4-e4b-it.litertlm")

  /**
   * Returns true only when the selected model is verified to include an on-demand
   * vision encoder compatible with LiteRT-LM 0.20.0 (`EngineConfig.visionBackend` +
   * `Content.ImageBytes`).
   */
  fun supportsVision(spec: ModelSpec): Boolean {
    val id = spec.id.trim().lowercase()
    val file = spec.fileName.trim().lowercase()
    return id in VERIFIED_VISION_MODEL_IDS || file in VERIFIED_VISION_FILE_NAMES
  }

  /**
   * Returns a concise Russian explanation why photo attachment is unavailable, or null
   * when photo attachment is supported.
   */
  fun unavailableReason(spec: ModelSpec, chatTarget: ChatTarget): String? {
    if (chatTarget == ChatTarget.PC) {
      return "Вложения недоступны в режиме ПК."
    }
    if (supportsVision(spec)) {
      return null
    }
    return "Фото недоступно: ${spec.displayName} — только текст (без vision-энкодера). Для фото выберите Gemma 4 E2B IT."
  }
}

/**
 * Transient, in-memory-only attachment waiting to be sent with the next Phone message.
 * Never persisted to `memory.db`, `chat_history.db`, or disk, and never sent to PC Agent.
 */
sealed class PendingAttachment {
  abstract val displayName: String

  data class TextFile(
    override val displayName: String,
    val content: String,
    val originalLength: Int,
    val truncated: Boolean,
    val maxChars: Int,
  ) : PendingAttachment() {
    fun formatForModelPrompt(userPrompt: String): String {
      val header = buildString {
        append("[Файл: ")
        append(displayName)
        if (truncated) {
          append(" (обрезан до ")
          append(content.length)
          append(" из ")
          append(originalLength)
          append(" симв.)")
        }
        append("]")
      }
      return buildString {
        appendLine(header)
        appendLine(content)
        appendLine("[Конец файла]")
        if (userPrompt.isNotBlank()) {
          appendLine()
          append(userPrompt)
        }
      }
    }

    fun formatForHistoryDisplay(userPrompt: String): String {
      val tag = "[Файл: $displayName]"
      return if (userPrompt.isBlank()) tag else "$tag\n$userPrompt"
    }
  }

  data class Photo(
    override val displayName: String,
    val jpegBytes: ByteArray,
    val width: Int,
    val height: Int,
  ) : PendingAttachment() {
    fun formatForHistoryDisplay(userPrompt: String): String {
      val tag = "[Фото: $displayName]"
      return if (userPrompt.isBlank()) tag else "$tag\n$userPrompt"
    }

    override fun equals(other: Any?): Boolean {
      if (this === other) return true
      if (other !is Photo) return false
      return displayName == other.displayName &&
        width == other.width &&
        height == other.height &&
        jpegBytes.contentEquals(other.jpegBytes)
    }

    override fun hashCode(): Int {
      var result = displayName.hashCode()
      result = 31 * result + jpegBytes.contentHashCode()
      result = 31 * result + width
      result = 31 * result + height
      return result
    }
  }
}
