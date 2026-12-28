package com.example.audio

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.example.R
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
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

enum class TtsAvailability {
    INITIALIZING,
    READY,
    RUSSIAN_MISSING,
    ENGINE_ERROR
}

data class TtsUiState(
    val enabled: Boolean = true,
    val availability: TtsAvailability = TtsAvailability.INITIALIZING,
    val isSpeaking: Boolean = false,
    val speechRate: Float = StreamingTtsManager.DEFAULT_SPEECH_RATE,
    val pitch: Float = StreamingTtsManager.DEFAULT_PITCH,
    val statusMessage: String? = null
) {
    val isRussianReady: Boolean
        get() = availability == TtsAvailability.READY

    val hasVoiceIssue: Boolean
        get() = availability == TtsAvailability.RUSSIAN_MISSING || availability == TtsAvailability.ENGINE_ERROR
}

/**
 * Manages offline sentence-by-sentence Android [TextToSpeech] playback during streaming output.
 * Never falls back silently to English when a Russian voice pack is missing.
 */
class StreamingTtsManager(
    context: Context,
    private val scope: CoroutineScope
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private var tts: TextToSpeech? = null
    private val pendingUtterances = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private var ttsQueueChannel: Channel<String>? = null
    private var ttsWorkerJob: Job? = null

    private val _state = MutableStateFlow(
        TtsUiState(
            enabled = prefs.getBoolean(KEY_ENABLED, true),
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
                    _state.update {
                        it.copy(
                            availability = TtsAvailability.ENGINE_ERROR,
                            isSpeaking = false,
                            statusMessage = appContext.getString(R.string.tts_status_engine_error)
                        )
                    }
                    return@TextToSpeech
                }

                val ruResult = tts?.setLanguage(Locale.forLanguageTag("ru-RU"))
                    ?: TextToSpeech.LANG_NOT_SUPPORTED
                if (!evaluateRussianAvailability(ruResult)) {
                    // Explicit requirement: never silently switch to Locale.US when Russian is missing.
                    _state.update {
                        it.copy(
                            availability = TtsAvailability.RUSSIAN_MISSING,
                            isSpeaking = false,
                            statusMessage = appContext.getString(R.string.tts_status_ru_missing)
                        )
                    }
                    return@TextToSpeech
                }

                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _state.update {
                            it.copy(
                                isSpeaking = true,
                                statusMessage = appContext.getString(R.string.tts_status_speaking)
                            )
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        completeUtterance(utteranceId)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        completeUtterance(utteranceId)
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        completeUtterance(utteranceId)
                    }
                })

                _state.update { current ->
                    current.copy(
                        availability = TtsAvailability.READY,
                        statusMessage = statusMessageForState(
                            enabled = current.enabled,
                            availability = TtsAvailability.READY,
                            isSpeaking = false
                        )
                    )
                }
            }
        }.onFailure {
            _state.update {
                it.copy(
                    availability = TtsAvailability.ENGINE_ERROR,
                    isSpeaking = false,
                    statusMessage = appContext.getString(R.string.tts_status_engine_error)
                )
            }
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
                        availability = current.availability,
                        isSpeaking = false
                    )
                )
            }
        }
    }

    private fun statusMessageForState(
        enabled: Boolean,
        availability: TtsAvailability,
        isSpeaking: Boolean
    ): String {
        return when (availability) {
            TtsAvailability.INITIALIZING -> appContext.getString(R.string.tts_status_initializing)
            TtsAvailability.RUSSIAN_MISSING -> appContext.getString(R.string.tts_status_ru_missing)
            TtsAvailability.ENGINE_ERROR -> appContext.getString(R.string.tts_status_engine_error)
            TtsAvailability.READY -> when {
                isSpeaking -> appContext.getString(R.string.tts_status_speaking)
                !enabled -> appContext.getString(R.string.tts_status_disabled)
                else -> appContext.getString(R.string.tts_status_ready)
            }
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
                    availability = current.availability,
                    isSpeaking = if (!enabled) false else current.isSpeaking
                )
            )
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

    fun startQueue() {
        cancelQueue()
        val channel = Channel<String>(capacity = Channel.UNLIMITED)
        ttsQueueChannel = channel
        ttsWorkerJob = scope.launch {
            try {
                for (sentence in channel) {
                    if (sentence.isBlank()) continue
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
                                availability = current.availability,
                                isSpeaking = false
                            )
                        )
                    }
                }
            }
        }
    }

    fun enqueueSentence(sentence: String) {
        if (!_state.value.isRussianReady) return
        ttsQueueChannel?.trySend(sentence)
    }

    fun finishQueue() {
        ttsQueueChannel?.close()
    }

    fun cancelQueue() {
        ttsWorkerJob?.cancel()
        ttsWorkerJob = null
        ttsQueueChannel?.cancel()
        ttsQueueChannel = null
        runCatching { tts?.stop() }
        pendingUtterances.values.forEach { it.complete(Unit) }
        pendingUtterances.clear()
        _state.update { current ->
            current.copy(
                isSpeaking = false,
                statusMessage = statusMessageForState(
                    enabled = current.enabled,
                    availability = current.availability,
                    isSpeaking = false
                )
            )
        }
    }

    /**
     * Speaks a short test phrase using the current rate and pitch.
     * Returns `false` if the Russian voice is unavailable or the TTS engine failed.
     */
    fun speakTestPhrase(text: String): Boolean {
        if (!_state.value.isRussianReady) {
            return false
        }
        val buffer = StreamSentenceBuffer()
        val sentences = buffer.append(text.take(800)) + listOfNotNull(buffer.flush())
        if (sentences.isEmpty()) return false
        startQueue()
        sentences.forEach { enqueueSentence(it) }
        finishQueue()
        return true
    }

    private suspend fun speakSentenceBlocking(sentence: String) {
        val current = _state.value
        val clean = sentence.trim().take(MAX_UTTERANCE_CHARS)
        if (clean.isEmpty() || !current.isRussianReady) return

        val engine = tts ?: return
        val utteranceId = UUID.randomUUID().toString()
        val done = CompletableDeferred<Unit>()
        pendingUtterances[utteranceId] = done
        engine.setSpeechRate(clampSpeechRate(current.speechRate))
        engine.setPitch(clampPitch(current.pitch))
        val result = engine.speak(clean, TextToSpeech.QUEUE_ADD, null, utteranceId)
        if (result == TextToSpeech.SUCCESS) {
            done.await()
        } else {
            pendingUtterances.remove(utteranceId)
        }
    }

    fun shutdown() {
        cancelQueue()
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
    }

    companion object {
        private const val PREFS_NAME = "sovereign_shell_s_tts_prefs"
        private const val KEY_ENABLED = "tts_enabled"
        private const val KEY_SPEECH_RATE = "tts_speech_rate"
        private const val KEY_PITCH = "tts_pitch"
        private const val MAX_UTTERANCE_CHARS = 500

        const val MIN_SPEECH_RATE = 0.5f
        const val MAX_SPEECH_RATE = 2.0f
        const val DEFAULT_SPEECH_RATE = 1.0f

        const val MIN_PITCH = 0.5f
        const val MAX_PITCH = 1.8f
        const val DEFAULT_PITCH = 1.0f

        fun evaluateRussianAvailability(langResult: Int): Boolean {
            return langResult >= TextToSpeech.LANG_AVAILABLE
        }

        fun clampSpeechRate(rate: Float): Float = rate.coerceIn(MIN_SPEECH_RATE, MAX_SPEECH_RATE)

        fun clampPitch(pitch: Float): Float = pitch.coerceIn(MIN_PITCH, MAX_PITCH)
    }
}
