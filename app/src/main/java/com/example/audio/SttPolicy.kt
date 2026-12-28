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
    val autoSendVoice: Boolean = true,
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
 * Coordinates a single voice recognition session across both Vosk (IO thread)
 * and Android SpeechRecognizer (binder callbacks). Guarantees:
 * - Empty/whitespace results never populate or send.
 * - A completed phrase is inserted and auto-sent at most once per session.
 * - Cancelling ("Стоп" / lifecycle pause) drops any delayed result callbacks.
 */
class VoiceSessionController {
    private val lock = Any()
    private var currentSessionId: Long = 0L
    private var isActive: Boolean = false
    private var isCancelled: Boolean = false
    private var isSubmitted: Boolean = false

    fun beginSession(): Long = synchronized(lock) {
        currentSessionId += 1L
        isActive = true
        isCancelled = false
        isSubmitted = false
        currentSessionId
    }

    fun isActive(sessionId: Long): Boolean = synchronized(lock) {
        sessionId == currentSessionId && isActive && !isCancelled && !isSubmitted
    }

    fun cancelSession(sessionId: Long? = null): Boolean = synchronized(lock) {
        if (sessionId != null && sessionId != currentSessionId) {
            return false
        }
        val wasOpen = isActive
        isCancelled = true
        isActive = false
        wasOpen
    }

    /**
     * Completes [sessionId] once.
     * Returns `true` only if non-empty text was accepted AND auto-sent (`autoSend == true`).
     */
    fun completeSession(
        sessionId: Long,
        recognizedText: String,
        autoSend: Boolean,
        onPutText: (String) -> Unit,
        onSend: () -> Unit,
    ): Boolean {
        val clean: String
        val shouldAutoSend: Boolean
        synchronized(lock) {
            if (sessionId != currentSessionId || isCancelled || isSubmitted) {
                return false
            }
            clean = recognizedText.trim()
            if (clean.isEmpty()) {
                isActive = false
                return false
            }
            isSubmitted = true
            isActive = false
            shouldAutoSend = autoSend
        }
        onPutText(clean)
        if (shouldAutoSend) {
            onSend()
            return true
        }
        return false
    }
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
