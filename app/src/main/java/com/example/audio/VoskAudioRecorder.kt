package com.example.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.example.nativebridge.VoskSttEngine
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.log10
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Captures 16 kHz mono PCM16 audio and feeds frames into [VoskSttEngine].
 * Ported from Sovereign Shell 11.6 mic capture excerpt.
 */
class VoskAudioRecorder(
    private val scope: CoroutineScope,
    private val onRmsChanged: (Float) -> Unit,
    private val onFinished: (sessionId: Long, recognizedText: String) -> Unit
) {
    private var recordJob: Job? = null
    private val discardResult = AtomicBoolean(false)
    private val activeSessionId = AtomicLong(0L)

    val isActive: Boolean
        get() = recordJob?.isActive == true

    @SuppressLint("MissingPermission")
    fun start(sessionId: Long = 0L, autoStopAfterPhrase: Boolean = true): Boolean {
        if (isActive) return true

        val sampleRate = SAMPLE_RATE_HZ
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) {
            return false
        }

        val bufSize = (minBuf * 2).coerceAtLeast(4096)
        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufSize
            )
        }.getOrNull()

        if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder?.release()
            return false
        }

        discardResult.set(false)
        activeSessionId.set(sessionId)
        val jobSessionId = sessionId
        recordJob = scope.launch(Dispatchers.IO) {
            val pcm = ShortArray(2048)
            val finalBuffer = StringBuilder()
            try {
                recorder.startRecording()
                while (isActive) {
                    val read = recorder.read(pcm, 0, pcm.size)
                    if (read <= 0) continue

                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val v = pcm[i].toDouble()
                        sumSq += v * v
                    }
                    val rms = sqrt(sumSq / read.coerceAtLeast(1))
                    val rmsDb = if (rms > 1.0) {
                        (20.0 * log10(rms / 32768.0) + 12.0).toFloat()
                    } else {
                        -2f
                    }
                    withContext(Dispatchers.Main) {
                        onRmsChanged(rmsDb.coerceIn(-2f, 12f))
                    }

                    val json = VoskSttEngine.acceptWaveform(pcm, read)
                    if (json.isNotBlank()) {
                        val text = runCatching {
                            JSONObject(json).optString("text", "")
                        }.getOrDefault("")
                        if (text.isNotBlank()) {
                            if (finalBuffer.isNotEmpty()) finalBuffer.append(' ')
                            finalBuffer.append(text.trim())
                            if (autoStopAfterPhrase) {
                                break
                            }
                        }
                    }
                }
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
                val shouldDeliver = !discardResult.getAndSet(false)
                if (shouldDeliver) {
                    val tailJson = VoskSttEngine.finalResult()
                    val tailText = runCatching {
                        JSONObject(tailJson).optString("text", "")
                    }.getOrDefault("")
                    if (tailText.isNotBlank()) {
                        if (finalBuffer.isNotEmpty()) finalBuffer.append(' ')
                        finalBuffer.append(tailText.trim())
                    }
                }
                val spoken = if (shouldDeliver) finalBuffer.toString().trim() else ""
                withContext(NonCancellable + Dispatchers.Main) {
                    if (activeSessionId.get() == jobSessionId) {
                        recordJob = null
                    }
                    onFinished(jobSessionId, spoken)
                }
            }
        }
        return true
    }

    fun stop(discard: Boolean) {
        discardResult.set(discard)
        recordJob?.cancel()
    }

    companion object {
        const val SAMPLE_RATE_HZ = 16000
    }
}
