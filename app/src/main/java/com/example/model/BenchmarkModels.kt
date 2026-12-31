package com.example.model

import java.util.Locale

data class ModelSpec(
  val id: String = "gemma-4-e2b-it",
  val displayName: String,
  val fileName: String,
  val downloadUrl: String,
  val expectedSizeBytes: Long,
  val expectedSha256: String,
  val license: String,
  val supportedBackends: List<ComputeBackend> = listOf(ComputeBackend.CPU, ComputeBackend.GPU),
  val revision: String = "",
  val recommendedMinRamGb: Int = 0,
) {
  fun lowRamWarning(totalRamGb: Int): String? {
    if (recommendedMinRamGb <= 0 || totalRamGb <= 0) return null
    if (totalRamGb >= recommendedMinRamGb) return null
    return "Для $displayName рекомендуется от $recommendedMinRamGb ГБ ОЗУ (на устройстве $totalRamGb ГБ) — возможны вылеты (OOM)."
  }

  val shortRevision: String?
    get() = revision.trim().takeIf { it.isNotEmpty() }?.take(7)

  /**
   * True only when revision, download URL, exact file size, and SHA-256 are all pinned.
   * Incomplete entries (e.g., missing commit SHA / TODO) disable network download.
   */
  val isDownloadMetadataComplete: Boolean
    get() = revision.isNotBlank() &&
      downloadUrl.isNotBlank() &&
      expectedSizeBytes > 0L &&
      expectedSha256.isNotBlank()

  companion object {
    val GEMMA_4_E2B_IT = ModelSpec(
      id = "gemma-4-e2b-it",
      displayName = "Gemma 4 E2B IT",
      fileName = "gemma-4-E2B-it.litertlm",
      downloadUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/2d74ac41a33d7da82f39f7d5720a04c68514a103/gemma-4-E2B-it.litertlm",
      expectedSizeBytes = 2_588_147_712L,
      expectedSha256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c",
      license = "Apache-2.0",
      supportedBackends = listOf(ComputeBackend.CPU, ComputeBackend.GPU),
      revision = "2d74ac41a33d7da82f39f7d5720a04c68514a103",
    )

    val GEMMA_4_E4B_IT = ModelSpec(
      id = "gemma-4-e4b-it",
      displayName = "Gemma 4 E4B IT",
      fileName = "gemma-4-E4B-it.litertlm",
      downloadUrl = "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/b36a48015f01c40eb6f973fc4dd3b7e67d1f734e/gemma-4-E4B-it.litertlm",
      expectedSizeBytes = 3_486_040_064L,
      expectedSha256 = "5fe10535721076d52470ace26f54952b1648fbbaf5e56f707e5432a74dc5bd1d",
      license = "Apache-2.0",
      supportedBackends = listOf(ComputeBackend.CPU, ComputeBackend.GPU),
      revision = "b36a48015f01c40eb6f973fc4dd3b7e67d1f734e",
      recommendedMinRamGb = 8,
    )

    val QWEN_3_5_0_8B = ModelSpec(
      id = "qwen-3.5-0.8b",
      displayName = "Qwen 3.5 0.8B",
      fileName = "Qwen3.5-0.8B_mixed48_h1024.litertlm",
      downloadUrl = "https://huggingface.co/litert-community/Qwen3.5-0.8B/resolve/main/Qwen3.5-0.8B_mixed48_h1024.litertlm",
      expectedSizeBytes = 486_539_264L,
      expectedSha256 = "61c65dbcaa86461184df1b60a82941c5d3e65fb535411d1b2192ccf222e98b35",
      license = "Apache-2.0",
      supportedBackends = listOf(ComputeBackend.CPU),
      // TODO: Pin exact Hugging Face commit SHA for Qwen3.5-0.8B_mixed48_h1024.litertlm when confirmed.
      revision = "",
    )

    val LFM_2_5_1_2B = ModelSpec(
      id = "lfm2.5-1.2b-instruct",
      displayName = "LFM2.5 1.2B",
      fileName = "LFM2.5-1.2B-Instruct_int4.litertlm",
      downloadUrl = "https://huggingface.co/litert-community/LFM2.5-1.2B-Instruct/resolve/67763498b4299e912a83984906c3a7f54e5256ef/LFM2.5-1.2B-Instruct_int4.litertlm",
      expectedSizeBytes = 736_015_744L,
      expectedSha256 = "e904729a8a8a0160658cb7cd22992e270a0547c05cc45b08c47ece5c0e29425b",
      license = "LFM Open License v1.0",
      supportedBackends = listOf(ComputeBackend.CPU),
      revision = "67763498b4299e912a83984906c3a7f54e5256ef",
    )

    val DEFAULT_CATALOG: List<ModelSpec> = listOf(
      GEMMA_4_E2B_IT,
      GEMMA_4_E4B_IT,
      QWEN_3_5_0_8B,
      LFM_2_5_1_2B,
    )
  }
}

data class GenerationConfig(
  val enableThinking: Boolean,
  val thinkingTokenBudget: Int,
  val maxOutputToken: Int,
  val temperature: Double = GenerationParamsSettings.DEFAULT_TEMPERATURE,
  val topK: Int = GenerationParamsSettings.DEFAULT_TOP_K,
  val topP: Double = GenerationParamsSettings.DEFAULT_TOP_P,
)

/**
 * User-configurable LiteRT-LM 0.20.0 sampling, output-length, and context-window parameters.
 *  - `temperature`, `topK`, and `topP` live on `ConversationConfig.samplerConfig` -> require
 *    recreating `Conversation` (preserving chat history via `initialMessages`), NOT reloading `Engine`.
 *  - `maxOutputTokenOverride` is passed on `ConversationConfig` and per `sendMessageAsync(...)` call.
 *  - `contextWindowOverride` maps to `EngineConfig.maxNumTokens` and strictly requires reloading `Engine`.
 */
data class GenerationParamsSettings(
  val temperature: Double = DEFAULT_TEMPERATURE,
  val topK: Int = DEFAULT_TOP_K,
  val topP: Double = DEFAULT_TOP_P,
  val maxOutputTokenOverride: Int? = null,
  val contextWindowOverride: Int? = null,
) {
  fun normalized(): GenerationParamsSettings = copy(
    temperature = ((temperature * 20.0).let { kotlin.math.round(it) } / 20.0)
      .coerceIn(MIN_TEMPERATURE, MAX_TEMPERATURE),
    topK = topK.coerceIn(MIN_TOP_K, MAX_TOP_K),
    topP = ((topP * 20.0).let { kotlin.math.round(it) } / 20.0)
      .coerceIn(MIN_TOP_P, MAX_TOP_P),
    maxOutputTokenOverride = maxOutputTokenOverride?.coerceIn(MIN_MAX_OUTPUT_TOKENS, MAX_MAX_OUTPUT_TOKENS),
    contextWindowOverride = contextWindowOverride?.takeIf { it in CONTEXT_WINDOW_PRESETS },
  )

  fun applyTo(base: GenerationConfig): GenerationConfig {
    val clean = normalized()
    return base.copy(
      temperature = clean.temperature,
      topK = clean.topK,
      topP = clean.topP,
      maxOutputToken = clean.maxOutputTokenOverride ?: base.maxOutputToken,
    )
  }

  fun isDefault(): Boolean {
    val clean = normalized()
    return kotlin.math.abs(clean.temperature - DEFAULT_TEMPERATURE) < 0.001 &&
      clean.topK == DEFAULT_TOP_K &&
      kotlin.math.abs(clean.topP - DEFAULT_TOP_P) < 0.001 &&
      clean.maxOutputTokenOverride == null &&
      clean.contextWindowOverride == null
  }

  companion object {
    const val MIN_TEMPERATURE = 0.0
    const val MAX_TEMPERATURE = 1.5
    const val DEFAULT_TEMPERATURE = 0.7

    const val MIN_TOP_K = 1
    const val MAX_TOP_K = 100
    const val DEFAULT_TOP_K = 40

    const val MIN_TOP_P = 0.1
    const val MAX_TOP_P = 1.0
    const val DEFAULT_TOP_P = 0.95

    const val MIN_MAX_OUTPUT_TOKENS = 64
    const val MAX_MAX_OUTPUT_TOKENS = 2048
    const val MAX_OUTPUT_TOKENS_STEP = 64

    val CONTEXT_WINDOW_PRESETS: List<Int> = listOf(1024, 2048, 4096)
  }
}

enum class ChatMode(
  val label: String,
  val defaultModelId: String,
  val generationConfig: GenerationConfig,
) {
  CHAT(
    label = "Чат",
    defaultModelId = ModelSpec.QWEN_3_5_0_8B.id,
    generationConfig = GenerationConfig(
      enableThinking = false,
      thinkingTokenBudget = 0,
      maxOutputToken = 384,
    ),
  ),
  REASONING(
    label = "Рассуждения",
    defaultModelId = ModelSpec.GEMMA_4_E2B_IT.id,
    generationConfig = GenerationConfig(
      enableThinking = true,
      thinkingTokenBudget = 512,
      maxOutputToken = 768,
    ),
  ),
  CODE(
    label = "Код",
    defaultModelId = ModelSpec.GEMMA_4_E2B_IT.id,
    generationConfig = GenerationConfig(
      enableThinking = false,
      thinkingTokenBudget = 0,
      maxOutputToken = 512,
    ),
  ),
  ;

  companion object {
    fun defaultAssignments(): Map<ChatMode, String> = entries.associateWith { it.defaultModelId }
  }
}

enum class ComputeBackend(val label: String) {
  CPU("CPU"),
  GPU("GPU"),
}

enum class ModelVerificationStatus {
  MISSING,
  PARTIAL,
  VERIFIED,
  CUSTOM_HASH_COMPUTED,
  HASH_MISMATCH,
}

data class LocalModelInfo(
  val fileName: String = ModelSpec.GEMMA_4_E2B_IT.fileName,
  val absolutePath: String? = null,
  val sizeBytes: Long = 0L,
  val partialBytes: Long = 0L,
  val sha256: String? = null,
  val verificationStatus: ModelVerificationStatus = ModelVerificationStatus.MISSING,
  val isImported: Boolean = false,
)

data class FolderModelEntry(
  val uriString: String,
  val displayName: String,
  val sizeBytes: Long,
  val isInstalled: Boolean,
  val matchedCatalogName: String? = null,
)

data class ModelsFolderState(
  val folderUriString: String? = null,
  val folderDisplayName: String? = null,
  val isScanning: Boolean = false,
  val files: List<FolderModelEntry> = emptyList(),
  val errorMessage: String? = null,
  val activeImportUriString: String? = null,
)

object BackendPolicy {
  fun isCustomUnverifiedModel(localModel: LocalModelInfo): Boolean {
    return !localModel.absolutePath.isNullOrBlank() &&
      localModel.verificationStatus == ModelVerificationStatus.CUSTOM_HASH_COMPUTED
  }

  fun allowedBackends(
    spec: ModelSpec,
    localModel: LocalModelInfo,
  ): List<ComputeBackend> {
    if (isCustomUnverifiedModel(localModel)) {
      return listOf(ComputeBackend.CPU)
    }
    val supported = spec.supportedBackends.distinct()
    return if (supported.isNotEmpty()) supported else listOf(ComputeBackend.CPU)
  }

  fun restrictionReason(
    spec: ModelSpec,
    localModel: LocalModelInfo,
  ): String? {
    return when {
      isCustomUnverifiedModel(localModel) ->
        "Модель не из каталога: доступен только CPU."
      ComputeBackend.GPU !in spec.supportedBackends ->
        "Для ${spec.displayName} доступен только CPU."
      else -> null
    }
  }

  fun switchedFromGpuMessage(
    spec: ModelSpec,
    localModel: LocalModelInfo,
  ): String {
    return if (isCustomUnverifiedModel(localModel)) {
      "Модель не из каталога: доступен только CPU — переключено с GPU на CPU."
    } else {
      "Для ${spec.displayName} доступен только CPU — переключено с GPU на CPU."
    }
  }
}

sealed interface ModelTransferState {
  data object Idle : ModelTransferState
  data object CheckingSpace : ModelTransferState
  data class Downloading(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val bytesPerSecond: Long,
  ) : ModelTransferState
  data class Verifying(val progressFraction: Float) : ModelTransferState
  data class Importing(val copiedBytes: Long, val totalBytes: Long) : ModelTransferState
  data class Paused(val downloadedBytes: Long, val totalBytes: Long) : ModelTransferState
  data class Error(val message: String, val isHashMismatch: Boolean = false) : ModelTransferState
}

sealed interface EngineState {
  data object Unloaded : EngineState
  data class Loading(val backend: ComputeBackend) : EngineState
  data class Ready(val backend: ComputeBackend, val loadDurationMs: Long) : EngineState
  data class Generating(val backend: ComputeBackend) : EngineState
  data class Error(
    val backend: ComputeBackend,
    val message: String,
    val offerCpuSwitch: Boolean,
  ) : EngineState
}

data class BenchmarkMetrics(
  val chatModeLabel: String? = null,
  val modelDisplayName: String? = null,
  val thinkingEnabled: Boolean? = null,
  val thinkingTokenBudget: Int? = null,
  val maxOutputToken: Int? = null,
  val engineLoadMs: Long? = null,
  val timeToFirstTokenMs: Long? = null,
  val totalGenerationMs: Long? = null,
  val promptCharCount: Int = 0,
  val responseCharCount: Int = 0,
  val actualBackend: String? = null,
  val wasStoppedByUser: Boolean = false,
  val ttsVoiceName: String? = null,
  val ttsRequiresNetwork: Boolean? = null,
  val ttsTimeToFirstAudioMs: Long? = null,
)

data class DeviceInfo(
  val manufacturer: String,
  val model: String,
  val androidRelease: String,
  val sdkInt: Int,
  val supportedAbis: String,
  val appVersion: String,
)

object ByteFormatter {
  fun formatBytes(bytes: Long): String {
    if (bytes < 0L) return "0 Б"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
      bytes >= gb -> String.format(Locale.US, "%.2f ГБ", bytes / gb)
      bytes >= mb -> String.format(Locale.US, "%.1f МБ", bytes / mb)
      bytes >= kb -> String.format(Locale.US, "%.0f КБ", bytes / kb)
      else -> "$bytes Б"
    }
  }

  fun formatSpeed(bytesPerSecond: Long): String {
    return if (bytesPerSecond <= 0L) {
      "—"
    } else {
      "${formatBytes(bytesPerSecond)}/с"
    }
  }

  fun formatDurationMs(durationMs: Long?): String {
    if (durationMs == null) return "—"
    return if (durationMs < 1000L) {
      "$durationMs мс"
    } else {
      String.format(Locale.US, "%.2f с", durationMs / 1000.0)
    }
  }
}

object BenchmarkReportFormatter {
  fun buildReport(
    deviceInfo: DeviceInfo,
    modelInfo: LocalModelInfo,
    requestedBackend: ComputeBackend,
    metrics: BenchmarkMetrics,
    errorText: String?,
  ): String {
    return buildString {
      appendLine("Sovereign Shell S — Отчёт замера (Этап 1)")
      appendLine("Версия приложения: ${deviceInfo.appVersion}")
      appendLine("Устройство: ${deviceInfo.manufacturer} ${deviceInfo.model}")
      appendLine("Android: ${deviceInfo.androidRelease} (API ${deviceInfo.sdkInt})")
      appendLine("ABI: ${deviceInfo.supportedAbis}")
      appendLine("Режим: ${metrics.chatModeLabel ?: "—"}")
      appendLine(
        "Модель: ${
          if (!metrics.modelDisplayName.isNullOrBlank()) {
            "${metrics.modelDisplayName} (${modelInfo.fileName})"
          } else {
            modelInfo.fileName
          }
        }",
      )
      appendLine(
        "Рассуждения: ${
          when (metrics.thinkingEnabled) {
            true -> "вкл (бюджет ${metrics.thinkingTokenBudget ?: 0} ток.)"
            false -> "выкл (бюджет ${metrics.thinkingTokenBudget ?: 0} ток.)"
            null -> "—"
          }
        }",
      )
      appendLine("Лимит токенов ответа: ${metrics.maxOutputToken?.toString() ?: "—"}")
      appendLine("Размер файла: ${modelInfo.sizeBytes} Б (${ByteFormatter.formatBytes(modelInfo.sizeBytes)})")
      appendLine("Статус SHA256: ${modelInfo.verificationStatus.name}")
      if (!modelInfo.sha256.isNullOrBlank()) {
        appendLine("SHA256: ${modelInfo.sha256}")
      }
      appendLine("Выбранный бэкенд: ${requestedBackend.label}")
      appendLine("Фактический бэкенд: ${metrics.actualBackend ?: "—"}")
      appendLine("Загрузка движка: ${metrics.engineLoadMs?.let { "$it мс" } ?: "—"}")
      appendLine("Время до первого фрагмента: ${metrics.timeToFirstTokenMs?.let { "$it мс" } ?: "—"}")
      appendLine("Общее время ответа: ${metrics.totalGenerationMs?.let { "$it мс" } ?: "—"}")
      appendLine("Длина всего запроса: ${metrics.promptCharCount} симв.")
      appendLine("Символов ответа: ${metrics.responseCharCount}")
      appendLine("Прервано кнопкой «Стоп»: ${if (metrics.wasStoppedByUser) "да" else "нет"}")
      appendLine("Голос TTS: ${metrics.ttsVoiceName ?: "—"}")
      appendLine(
        "Сеть для голоса TTS: ${
          when (metrics.ttsRequiresNetwork) {
            true -> "да"
            false -> "нет"
            null -> "—"
          }
        }",
      )
      appendLine("Время до первого звука TTS: ${metrics.ttsTimeToFirstAudioMs?.let { "$it мс" } ?: "—"}")
      appendLine("Ошибка: ${errorText?.takeIf { it.isNotBlank() } ?: "нет"}")
    }.trimEnd()
  }
}

object AboutReportFormatter {
  /**
   * Minimal privacy-safe diagnostic report for the "О программе" section.
   * Strictly excludes auth tokens, PC Agent addresses, chat history, prompts, and memory contents.
   */
  fun buildReport(
    deviceInfo: DeviceInfo,
    modelDisplayName: String,
    modelFileName: String,
    backend: ComputeBackend,
  ): String {
    return buildString {
      appendLine("Sovereign Shell S — Отчёт")
      appendLine("Версия: ${deviceInfo.appVersion}")
      appendLine("Устройство: ${listOf(deviceInfo.manufacturer, deviceInfo.model).filter { it.isNotBlank() }.joinToString(" ")}")
      appendLine("Android: ${deviceInfo.androidRelease} (API ${deviceInfo.sdkInt})")
      appendLine("Модель: $modelDisplayName ($modelFileName)")
      appendLine("Вычисления: ${backend.label}")
    }.trimEnd()
  }
}

