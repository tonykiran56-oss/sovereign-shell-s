package com.example.audio

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.example.R
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class TtsVoiceMode {
    OFFLINE,
    ONLINE
}

enum class TtsAvailability {
    INITIALIZING,
    READY,
    RUSSIAN_MISSING,
    ENGINE_ERROR
}

data class TtsVoiceInfo(
    val name: String,
    val languageTag: String,
    val requiresNetwork: Boolean,
    val dataInstalled: Boolean,
    val quality: Int = 0,
    val latency: Int = 0,
) {
    val isRussian: Boolean
        get() {
            val lang = languageTag.substringBefore('-').substringBefore('_')
            return lang.equals("ru", ignoreCase = true)
        }

    val isRussiaRegion: Boolean
        get() {
            val parts = languageTag.replace('_', '-').split('-')
            return parts.size >= 2 && parts[1].equals("RU", ignoreCase = true)
        }
}

sealed class VoiceSelectionResult {
    data class Selected(val voice: TtsVoiceInfo) : VoiceSelectionResult()
    data class Missing(val hasOnlyNetworkOrUninstalledRussian: Boolean) : VoiceSelectionResult()
}

data class TtsUiState(
    val enabled: Boolean = true,
    val voiceMode: TtsVoiceMode = TtsVoiceMode.OFFLINE,
    val onlineConsentAccepted: Boolean = false,
    val availability: TtsAvailability = TtsAvailability.INITIALIZING,
    val isSpeaking: Boolean = false,
    val speechRate: Float = StreamingTtsManager.DEFAULT_SPEECH_RATE,
    val pitch: Float = StreamingTtsManager.DEFAULT_PITCH,
    val selectedVoiceName: String? = null,
    val selectedVoiceRequiresNetwork: Boolean? = null,
    val lastFirstAudioMs: Long? = null,
    val lastErrorMessage: String? = null,
    val errorEventId: Long = 0L,
    val statusMessage: String? = null
) {
    val isRussianReady: Boolean
        get() = availability == TtsAvailability.READY

    val isOnlineVoiceMode: Boolean
        get() = voiceMode == TtsVoiceMode.ONLINE

    val hasVoiceIssue: Boolean
        get() = availability == TtsAvailability.RUSSIAN_MISSING || availability == TtsAvailability.ENGINE_ERROR

    val hasError: Boolean
        get() = !lastErrorMessage.isNullOrBlank() || hasVoiceIssue
}

/**
 * Manages sentence-by-sentence Android [TextToSpeech] playback during streaming output.
 * Rules:
 * - Default mode is OFFLINE: only Russian voices with isNetworkConnectionRequired == false and installed data.
 * - ONLINE mode is enabled only by explicit user action after consent; never switched automatically on errors.
 * - Surfaces missing connectivity, speak(), and onError() failures visibly without changing voiceMode.
 * - Measures latency from queue start to the first spoken audio callback (onStart).
 */
class StreamingTtsManager(
    context: Context,
    private val scope: CoroutineScope,
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val isNetworkAvailable: () -> Boolean = { checkNetworkAvailable(context.applicationContext) },
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private var tts: TextToSpeech? = null
    private var engineInitialized: Boolean = false
    private val pendingUtterances = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private var ttsQueueChannel: Channel<String>? = null
    private var ttsWorkerJob: Job? = null
    private val errorSeq = AtomicLong(0L)
    private val queueLock = Any()
    private var activeQueueId: Long = 0L
    private var activeQueueStartMs: Long? = null
    private var activeQueueFirstAudioRecorded: Boolean = false

    private val initialMode = parseVoiceMode(prefs.getString(KEY_VOICE_MODE, TtsVoiceMode.OFFLINE.name))
    private val initialConsent = prefs.getBoolean(KEY_ONLINE_CONSENT_ACCEPTED, false)

    private val _state = MutableStateFlow(
        TtsUiState(
            enabled = prefs.getBoolean(KEY_ENABLED, true),
            voiceMode = initialMode,
            onlineConsentAccepted = initialConsent,
            availability = TtsAvailability.INITIALIZING,
            isSpeaking = false,
            speechRate = clampSpeechRate(prefs.getFloat(KEY_SPEECH_RATE, DEFAULT_SPEECH_RATE)),
            pitch = clampPitch(prefs.getFloat(KEY_PITCH, DEFAULT_PITCH)),
            statusMessage = appContext.getString(R.string.tts_status_initializing)
        )
    )
    val state: StateFlow<TtsUiState> = _state.asStateFlow()

    init {
        initTts()
    }

    private fun initTts() {
        runCatching {
            tts = TextToSpeech(appContext) { status ->
                if (status != TextToSpeech.SUCCESS) {
                    engineInitialized = false
                    reportError(
                        availability = TtsAvailability.ENGINE_ERROR,
                        message = appContext.getString(R.string.tts_status_engine_error) + " (код $status)",
                    )
                    return@TextToSpeech
                }

                engineInitialized = true
                attachProgressListener()
                applyRussianVoiceSelection()
            }
        }.onFailure { err ->
            engineInitialized = false
            val detail = err.message?.takeIf { it.isNotBlank() } ?: err::class.java.simpleName
            reportError(
                availability = TtsAvailability.ENGINE_ERROR,
                message = "${appContext.getString(R.string.tts_status_engine_error)}: $detail",
            )
        }
    }

    private fun attachProgressListener() {
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                val firstAudioLatency = recordFirstAudioIfNeeded()
                _state.update { current ->
                    current.copy(
                        isSpeaking = true,
                        lastFirstAudioMs = firstAudioLatency ?: current.lastFirstAudioMs,
                        statusMessage = appContext.getString(R.string.tts_status_speaking),
                    )
                }
            }

            override fun onDone(utteranceId: String?) {
                completeUtterance(utteranceId)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                val current = _state.value
                val msg = if (current.voiceMode == TtsVoiceMode.ONLINE) {
                    appContext.getString(
                        R.string.tts_error_online_failed,
                        "UNKNOWN",
                        TextToSpeech.ERROR,
                    )
                } else {
                    appContext.getString(R.string.tts_error_on_error_unknown)
                }
                handleUtteranceError(utteranceId, msg)
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                val current = _state.value
                val codeLabel = describeTtsErrorCode(errorCode)
                val msg = if (current.voiceMode == TtsVoiceMode.ONLINE) {
                    appContext.getString(R.string.tts_error_online_failed, codeLabel, errorCode)
                } else {
                    appContext.getString(R.string.tts_error_on_error_code, codeLabel, errorCode)
                }
                handleUtteranceError(utteranceId, msg)
            }
        })
    }

    /**
     * Re-checks installed Russian voices (e.g., when user returns from TTS settings).
     * Never changes [TtsUiState.voiceMode].
     */
    fun refreshVoiceSelection() {
        if (!engineInitialized) {
            if (_state.value.availability != TtsAvailability.INITIALIZING) {
                _state.update {
                    it.copy(
                        availability = TtsAvailability.INITIALIZING,
                        statusMessage = appContext.getString(R.string.tts_status_initializing),
                    )
                }
                shutdownEngineOnly()
                initTts()
            }
            return
        }
        applyRussianVoiceSelection()
    }

    private fun applyRussianVoiceSelection() {
        val mode = _state.value.voiceMode
        val engine = tts ?: run {
            reportError(
                availability = TtsAvailability.ENGINE_ERROR,
                message = appContext.getString(R.string.tts_status_engine_error),
            )
            return
        }

        val androidVoices = runCatching { engine.voices }
            .onFailure { err ->
                val detail = err.message?.takeIf { it.isNotBlank() } ?: err::class.java.simpleName
                reportError(
                    availability = TtsAvailability.ENGINE_ERROR,
                    message = appContext.getString(R.string.tts_error_voices_query, detail),
                )
                return
            }
            .getOrNull()
            .orEmpty()

        val voiceInfos = androidVoices.map { it.toTtsVoiceInfo() }
        when (val result = selectRussianVoice(voiceInfos, mode)) {
            is VoiceSelectionResult.Missing -> {
                val message = when (mode) {
                    TtsVoiceMode.OFFLINE -> {
                        if (result.hasOnlyNetworkOrUninstalledRussian) {
                            appContext.getString(R.string.tts_status_ru_offline_only_network)
                        } else {
                            appContext.getString(R.string.tts_status_ru_missing)
                        }
                    }
                    TtsVoiceMode.ONLINE -> appContext.getString(R.string.tts_status_online_ru_missing)
                }
                // Never switch voiceMode automatically on missing voices.
                _state.update { current ->
                    current.copy(
                        availability = TtsAvailability.RUSSIAN_MISSING,
                        isSpeaking = false,
                        selectedVoiceName = null,
                        selectedVoiceRequiresNetwork = null,
                        lastErrorMessage = null,
                        statusMessage = message,
                    )
                }
            }
            is VoiceSelectionResult.Selected -> {
                val chosen = androidVoices.firstOrNull { it.name == result.voice.name }
                val setResult = if (chosen != null) {
                    runCatching { engine.setVoice(chosen) }
                        .getOrElse { err ->
                            val detail = err.message?.takeIf { it.isNotBlank() } ?: err::class.java.simpleName
                            reportError(
                                availability = TtsAvailability.ENGINE_ERROR,
                                message = appContext.getString(R.string.tts_error_set_voice, detail),
                            )
                            return
                        }
                } else {
                    TextToSpeech.ERROR
                }

                if (setResult != TextToSpeech.SUCCESS) {
                    reportError(
                        availability = TtsAvailability.ENGINE_ERROR,
                        message = appContext.getString(
                            R.string.tts_error_set_voice,
                            "${describeTtsErrorCode(setResult)} ($setResult)",
                        ),
                    )
                    return
                }

                _state.update { current ->
                    current.copy(
                        availability = TtsAvailability.READY,
                        selectedVoiceName = result.voice.name,
                        selectedVoiceRequiresNetwork = result.voice.requiresNetwork,
                        lastErrorMessage = null,
                        statusMessage = statusMessageForState(
                            enabled = current.enabled,
                            voiceMode = current.voiceMode,
                            availability = TtsAvailability.READY,
                            isSpeaking = false,
                            lastErrorMessage = null,
                        ),
                    )
                }
            }
        }
    }

    private fun recordFirstAudioIfNeeded(): Long? = synchronized(queueLock) {
        val startMs = activeQueueStartMs ?: return null
        if (activeQueueFirstAudioRecorded) return null
        activeQueueFirstAudioRecorded = true
        (clockMs() - startMs).coerceAtLeast(0L)
    }

    private fun handleUtteranceError(utteranceId: String?, message: String) {
        utteranceId?.let { pendingUtterances.remove(it)?.complete(Unit) }
        _state.update { current ->
            current.copy(
                isSpeaking = false,
                lastErrorMessage = message,
                errorEventId = errorSeq.incrementAndGet(),
                statusMessage = message,
            )
        }
    }

    private fun reportError(availability: TtsAvailability, message: String) {
        _state.update { current ->
            current.copy(
                availability = availability,
                isSpeaking = false,
                selectedVoiceName = if (availability == TtsAvailability.READY) current.selectedVoiceName else null,
                selectedVoiceRequiresNetwork = if (availability == TtsAvailability.READY) current.selectedVoiceRequiresNetwork else null,
                lastErrorMessage = message,
                errorEventId = errorSeq.incrementAndGet(),
                statusMessage = message,
            )
        }
    }

    private fun completeUtterance(utteranceId: String?) {
        utteranceId?.let { pendingUtterances.remove(it)?.complete(Unit) }
        if (pendingUtterances.isEmpty()) {
            _state.update { current ->
                current.copy(
                    isSpeaking = false,
                    statusMessage = statusMessageForState(
                        enabled = current.enabled,
                        voiceMode = current.voiceMode,
                        availability = current.availability,
                        isSpeaking = false,
                        lastErrorMessage = current.lastErrorMessage,
                    ),
                )
            }
        }
    }

    private fun statusMessageForState(
        enabled: Boolean,
        voiceMode: TtsVoiceMode,
        availability: TtsAvailability,
        isSpeaking: Boolean,
        lastErrorMessage: String?,
    ): String {
        return when {
            availability == TtsAvailability.INITIALIZING -> appContext.getString(R.string.tts_status_initializing)
            availability == TtsAvailability.RUSSIAN_MISSING -> lastErrorMessage ?: if (voiceMode == TtsVoiceMode.ONLINE) {
                appContext.getString(R.string.tts_status_online_ru_missing)
            } else {
                appContext.getString(R.string.tts_status_ru_missing)
            }
            availability == TtsAvailability.ENGINE_ERROR -> lastErrorMessage ?: appContext.getString(R.string.tts_status_engine_error)
            !lastErrorMessage.isNullOrBlank() -> lastErrorMessage
            isSpeaking -> appContext.getString(R.string.tts_status_speaking)
            !enabled -> appContext.getString(R.string.tts_status_disabled)
            voiceMode == TtsVoiceMode.ONLINE -> appContext.getString(R.string.tts_status_online_ready)
            else -> appContext.getString(R.string.tts_status_ready)
        }
    }

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (!enabled) {
            cancelQueue()
        }
        _state.update { current ->
            current.copy(
                enabled = enabled,
                statusMessage = statusMessageForState(
                    enabled = enabled,
                    voiceMode = current.voiceMode,
                    availability = current.availability,
                    isSpeaking = if (!enabled) false else current.isSpeaking,
                    lastErrorMessage = current.lastErrorMessage,
                ),
            )
        }
    }

    fun setOnlineConsentAccepted(accepted: Boolean) {
        prefs.edit().putBoolean(KEY_ONLINE_CONSENT_ACCEPTED, accepted).apply()
        _state.update { it.copy(onlineConsentAccepted = accepted) }
    }

    fun setVoiceMode(mode: TtsVoiceMode) {
        prefs.edit().putString(KEY_VOICE_MODE, mode.name).apply()
        cancelQueue(clearError = true)
        _state.update { current ->
            current.copy(
                voiceMode = mode,
                lastErrorMessage = null,
                statusMessage = if (engineInitialized) {
                    current.statusMessage
                } else {
                    statusMessageForState(
                        enabled = current.enabled,
                        voiceMode = mode,
                        availability = current.availability,
                        isSpeaking = false,
                        lastErrorMessage = null,
                    )
                },
            )
        }
        if (engineInitialized) {
            applyRussianVoiceSelection()
        }
    }

    fun setSpeechRate(rate: Float) {
        val clamped = clampSpeechRate(rate)
        prefs.edit().putFloat(KEY_SPEECH_RATE, clamped).apply()
        _state.update { it.copy(speechRate = clamped) }
    }

    fun setPitch(pitch: Float) {
        val clamped = clampPitch(pitch)
        prefs.edit().putFloat(KEY_PITCH, clamped).apply()
        _state.update { it.copy(pitch = clamped) }
    }

    fun startQueue(requestStartMs: Long = clockMs()) {
        cancelQueue(clearError = true)
        val queueId = synchronized(queueLock) {
            activeQueueId += 1L
            activeQueueStartMs = requestStartMs
            activeQueueFirstAudioRecorded = false
            activeQueueId
        }
        _state.update { current ->
            current.copy(
                lastFirstAudioMs = null,
                lastErrorMessage = if (current.hasVoiceIssue) current.lastErrorMessage else null,
            )
        }
        val channel = Channel<String>(capacity = Channel.UNLIMITED)
        ttsQueueChannel = channel
        ttsWorkerJob = scope.launch {
            try {
                for (sentence in channel) {
                    if (sentence.isBlank()) continue
                    if (synchronized(queueLock) { activeQueueId != queueId }) break
                    speakSentenceBlocking(sentence)
                }
            } catch (_: CancellationException) {
                // Queue cancelled by user stop or new request.
            } finally {
                if (pendingUtterances.isEmpty()) {
                    _state.update { current ->
                        current.copy(
                            isSpeaking = false,
                            statusMessage = statusMessageForState(
                                enabled = current.enabled,
                                voiceMode = current.voiceMode,
                                availability = current.availability,
                                isSpeaking = false,
                                lastErrorMessage = current.lastErrorMessage,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun enqueueSentence(sentence: String) {
        if (!_state.value.isRussianReady) return
        val clean = MarkdownCleaner.stripForTts(sentence)
        if (clean.isEmpty()) return
        ttsQueueChannel?.trySend(clean)
    }

    fun finishQueue() {
        ttsQueueChannel?.close()
    }

    fun cancelQueue(clearError: Boolean = false) {
        synchronized(queueLock) {
            activeQueueStartMs = null
            activeQueueFirstAudioRecorded = false
        }
        ttsWorkerJob?.cancel()
        ttsWorkerJob = null
        ttsQueueChannel?.cancel()
        ttsQueueChannel = null
        runCatching { tts?.stop() }
        pendingUtterances.values.forEach { it.complete(Unit) }
        pendingUtterances.clear()
        _state.update { current ->
            val nextError = if (clearError && !current.hasVoiceIssue) null else current.lastErrorMessage
            current.copy(
                isSpeaking = false,
                lastErrorMessage = nextError,
                statusMessage = statusMessageForState(
                    enabled = current.enabled,
                    voiceMode = current.voiceMode,
                    availability = current.availability,
                    isSpeaking = false,
                    lastErrorMessage = nextError,
                ),
            )
        }
    }

    /**
     * Speaks a short test phrase using the current mode, rate, and pitch.
     * Returns `false` if no valid Russian voice is ready or online voice lacks network.
     */
    fun speakTestPhrase(text: String, requestStartMs: Long = clockMs()): Boolean {
        val current = _state.value
        if (!current.isRussianReady) {
            return false
        }
        val onlineNetworkError = checkOnlineNetworkError(current)
        if (onlineNetworkError != null) {
            _state.update {
                it.copy(
                    isSpeaking = false,
                    lastErrorMessage = onlineNetworkError,
                    errorEventId = errorSeq.incrementAndGet(),
                    statusMessage = onlineNetworkError,
                )
            }
            return false
        }
        val buffer = StreamSentenceBuffer()
        val sentences = buffer.append(text.take(800)) + listOfNotNull(buffer.flush())
        if (sentences.isEmpty()) return false
        startQueue(requestStartMs = requestStartMs)
        sentences.forEach { enqueueSentence(it) }
        finishQueue()
        return true
    }

    private fun checkOnlineNetworkError(state: TtsUiState): String? {
        return evaluateOnlineNetworkAvailability(
            mode = state.voiceMode,
            selectedVoiceRequiresNetwork = state.selectedVoiceRequiresNetwork,
            networkConnected = isNetworkAvailable(),
        )?.let { appContext.getString(R.string.tts_error_online_no_network) }
    }

    private suspend fun speakSentenceBlocking(sentence: String) {
        val current = _state.value
        val clean = MarkdownCleaner.stripForTts(sentence).take(MAX_UTTERANCE_CHARS)
        if (clean.isEmpty() || !current.isRussianReady) return

        val onlineNetworkError = checkOnlineNetworkError(current)
        if (onlineNetworkError != null) {
            _state.update {
                it.copy(
                    isSpeaking = false,
                    lastErrorMessage = onlineNetworkError,
                    errorEventId = errorSeq.incrementAndGet(),
                    statusMessage = onlineNetworkError,
                )
            }
            return
        }

        val engine = tts ?: run {
            val msg = appContext.getString(R.string.tts_status_engine_error)
            _state.update {
                it.copy(
                    isSpeaking = false,
                    lastErrorMessage = msg,
                    errorEventId = errorSeq.incrementAndGet(),
                    statusMessage = msg,
                )
            }
            return
        }

        val utteranceId = UUID.randomUUID().toString()
        val done = CompletableDeferred<Unit>()
        pendingUtterances[utteranceId] = done
        engine.setSpeechRate(clampSpeechRate(current.speechRate))
        engine.setPitch(clampPitch(current.pitch))

        val result = try {
            engine.speak(clean, TextToSpeech.QUEUE_ADD, null, utteranceId)
        } catch (t: Throwable) {
            pendingUtterances.remove(utteranceId)
            val detail = t.message?.takeIf { it.isNotBlank() } ?: t::class.java.simpleName
            val msg = appContext.getString(R.string.tts_error_speak_exception, detail)
            _state.update {
                it.copy(
                    isSpeaking = false,
                    lastErrorMessage = msg,
                    errorEventId = errorSeq.incrementAndGet(),
                    statusMessage = msg,
                )
            }
            return
        }

        if (result == TextToSpeech.SUCCESS) {
            done.await()
        } else {
            pendingUtterances.remove(utteranceId)
            val codeLabel = describeTtsErrorCode(result)
            val msg = if (current.voiceMode == TtsVoiceMode.ONLINE) {
                appContext.getString(R.string.tts_error_online_failed, codeLabel, result)
            } else {
                appContext.getString(R.string.tts_error_speak_code, codeLabel, result)
            }
            _state.update {
                it.copy(
                    isSpeaking = false,
                    lastErrorMessage = msg,
                    errorEventId = errorSeq.incrementAndGet(),
                    statusMessage = msg,
                )
            }
        }
    }

    private fun shutdownEngineOnly() {
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        engineInitialized = false
    }

    fun shutdown() {
        cancelQueue()
        shutdownEngineOnly()
    }

    companion object {
        private const val PREFS_NAME = "sovereign_shell_s_tts_prefs"
        private const val KEY_ENABLED = "tts_enabled"
        private const val KEY_VOICE_MODE = "tts_voice_mode"
        private const val KEY_ONLINE_CONSENT_ACCEPTED = "tts_online_consent_accepted"
        private const val KEY_SPEECH_RATE = "tts_speech_rate"
        private const val KEY_PITCH = "tts_pitch"
        private const val MAX_UTTERANCE_CHARS = 500
        const val ACTION_TTS_SETTINGS = "com.android.settings.TTS_SETTINGS"

        const val MIN_SPEECH_RATE = 0.5f
        const val MAX_SPEECH_RATE = 2.0f
        const val DEFAULT_SPEECH_RATE = 1.0f

        const val MIN_PITCH = 0.5f
        const val MAX_PITCH = 1.8f
        const val DEFAULT_PITCH = 1.0f

        fun parseVoiceMode(raw: String?): TtsVoiceMode {
            return runCatching { TtsVoiceMode.valueOf(raw.orEmpty()) }
                .getOrDefault(TtsVoiceMode.OFFLINE)
        }

        fun evaluateRussianAvailability(langResult: Int): Boolean {
            return langResult >= TextToSpeech.LANG_AVAILABLE
        }

        /**
         * Returns a diagnostic key when an Online network voice cannot speak due to missing connectivity.
         * Never requests switching back to Offline mode.
         */
        fun evaluateOnlineNetworkAvailability(
            mode: TtsVoiceMode,
            selectedVoiceRequiresNetwork: Boolean?,
            networkConnected: Boolean,
        ): String? {
            if (mode == TtsVoiceMode.ONLINE && selectedVoiceRequiresNetwork == true && !networkConnected) {
                return "NO_NETWORK"
            }
            return null
        }

        /**
         * Selects a Russian voice according to [mode]:
         * - [TtsVoiceMode.OFFLINE]: strictly `!requiresNetwork && dataInstalled`.
         * - [TtsVoiceMode.ONLINE]: allows Russian network voices (`requiresNetwork || dataInstalled`).
         * Never falls back to English or switches [mode].
         */
        fun selectRussianVoice(
            voices: Collection<TtsVoiceInfo>,
            mode: TtsVoiceMode,
        ): VoiceSelectionResult {
            val russianVoices = voices.filter { it.isRussian }
            val candidates = when (mode) {
                TtsVoiceMode.OFFLINE -> russianVoices.filter { !it.requiresNetwork && it.dataInstalled }
                TtsVoiceMode.ONLINE -> russianVoices.filter { it.requiresNetwork || it.dataInstalled }
            }
            val best = candidates.sortedWith(
                compareByDescending<TtsVoiceInfo> { it.isRussiaRegion }
                    .thenByDescending { it.quality }
                    .thenBy { it.latency }
                    .thenBy { it.requiresNetwork }
                    .thenBy { it.name },
            ).firstOrNull()
            return if (best != null) {
                VoiceSelectionResult.Selected(best)
            } else {
                VoiceSelectionResult.Missing(
                    hasOnlyNetworkOrUninstalledRussian = russianVoices.isNotEmpty(),
                )
            }
        }

        fun selectOfflineRussianVoice(voices: Collection<TtsVoiceInfo>): VoiceSelectionResult {
            return selectRussianVoice(voices, TtsVoiceMode.OFFLINE)
        }

        fun describeTtsErrorCode(code: Int): String {
            return when (code) {
                TextToSpeech.ERROR -> "ERROR"
                TextToSpeech.ERROR_SYNTHESIS -> "ERROR_SYNTHESIS"
                TextToSpeech.ERROR_SERVICE -> "ERROR_SERVICE"
                TextToSpeech.ERROR_OUTPUT -> "ERROR_OUTPUT"
                TextToSpeech.ERROR_NETWORK -> "ERROR_NETWORK"
                TextToSpeech.ERROR_NETWORK_TIMEOUT -> "ERROR_NETWORK_TIMEOUT"
                TextToSpeech.ERROR_INVALID_REQUEST -> "ERROR_INVALID_REQUEST"
                TextToSpeech.ERROR_NOT_INSTALLED_YET -> "ERROR_NOT_INSTALLED_YET"
                else -> "UNKNOWN"
            }
        }

        fun clampSpeechRate(rate: Float): Float = rate.coerceIn(MIN_SPEECH_RATE, MAX_SPEECH_RATE)

        fun clampPitch(pitch: Float): Float = pitch.coerceIn(MIN_PITCH, MAX_PITCH)

        fun checkNetworkAvailable(context: Context): Boolean {
            return runCatching {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                    ?: return false
                val activeNetwork = cm.activeNetwork ?: return false
                val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }.getOrDefault(false)
        }

        /**
         * Opens system Text-to-Speech settings so the user can install RHVoice or download an offline Russian voice.
         */
        fun openTtsSettings(context: Context): Result<Unit> = runCatching {
            val intent = Intent(ACTION_TTS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                val fallback = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
            }
        }
    }
}

private fun Voice.toTtsVoiceInfo(): TtsVoiceInfo {
    val notInstalled = features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) == true
    return TtsVoiceInfo(
        name = name.orEmpty(),
        languageTag = locale?.toLanguageTag().orEmpty(),
        requiresNetwork = isNetworkConnectionRequired,
        dataInstalled = !notInstalled,
        quality = quality,
        latency = latency,
    )
}
