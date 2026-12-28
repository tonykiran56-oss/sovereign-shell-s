package com.example.audio

import com.example.model.DownloadProgressState
import com.example.model.SttEngine
import com.example.nativebridge.VoskCapabilities

data class SttUiState(
    val selectedEngine: SttEngine = SttEngine.ANDROID_SPEECH,
    val isListening: Boolean = false,
    val voiceRmsDb: Float = 0f,
    val voskModelInstalled: Boolean = false,
    val voskModelInstallPath: String = "",
    val voskVerifiedSha256: String? = null,
    val voskCapabilities: VoskCapabilities = VoskCapabilities(),
    val voskDownloadState: DownloadProgressState? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null
) {
    val voskUnavailableReason: String?
        get() = SttPolicy.resolveVoskAvailabilityReason(
            modelInstalled = voskModelInstalled,
            capabilities = voskCapabilities
        )

    val isVoskReady: Boolean
        get() = voskUnavailableReason == null

    val isDownloadingVosk: Boolean
        get() = voskDownloadState?.isRunning == true
}

/**
 * Pure policy helpers for STT selection, explicit Vosk error diagnostics, and prompt text merging.
 * Enforces explicit reporting when Vosk is unavailable (no silent fallback to Android STT).
 */
object SttPolicy {

    fun resolveVoskAvailabilityReason(
        modelInstalled: Boolean,
        capabilities: VoskCapabilities
    ): String? {
        return when {
            !capabilities.jniLoaded -> {
                val detail = capabilities.loadError?.takeIf { it.isNotBlank() }
                if (detail != null) {
                    "Vosk недоступен: не загружена библиотека libsovereign_vosk.so ($detail). Выберите Android STT вручную или пересоберите APK с NDK."
                } else {
                    "Vosk недоступен: не загружена библиотека libsovereign_vosk.so. Выберите Android STT вручную или пересоберите APK с NDK."
                }
            }
            !capabilities.voskLinked ->
                "Vosk недоступен: libvosk.so и vosk_api.h не слинкованы в этой сборке (нужна сборка на GitHub). Автопереключение на Android STT отключено."
            !modelInstalled ->
                "Vosk недоступен: модель vosk-model-small-ru-0.22 не скачана. Нажмите «Скачать Vosk RU» или выберите Android STT вручную."
            !capabilities.modelLoaded ->
                "Vosk недоступен: модель не загружена в движок. Проверьте целостность файлов модели или выберите Android STT вручную."
            else -> null
        }
    }

    fun appendRecognizedText(existing: String, recognized: String): String {
        val clean = recognized.trim()
        if (clean.isEmpty()) return existing
        return if (existing.isBlank()) clean else "${existing.trimEnd()} $clean"
    }
}
