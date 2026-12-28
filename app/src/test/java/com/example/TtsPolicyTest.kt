package com.example

import android.speech.tts.TextToSpeech
import com.example.audio.StreamingTtsManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsPolicyTest {

    @Test
    fun evaluateRussianAvailabilityRejectsMissingOrUnsupportedLanguages() {
        assertFalse(StreamingTtsManager.evaluateRussianAvailability(TextToSpeech.LANG_MISSING_DATA))
        assertFalse(StreamingTtsManager.evaluateRussianAvailability(TextToSpeech.LANG_NOT_SUPPORTED))
    }

    @Test
    fun evaluateRussianAvailabilityAcceptsSupportedRussianResults() {
        assertTrue(StreamingTtsManager.evaluateRussianAvailability(TextToSpeech.LANG_AVAILABLE))
        assertTrue(StreamingTtsManager.evaluateRussianAvailability(TextToSpeech.LANG_COUNTRY_AVAILABLE))
        assertTrue(StreamingTtsManager.evaluateRussianAvailability(TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE))
    }

    @Test
    fun clampSpeechRateAndPitchStayWithinBounds() {
        assertEquals(0.5f, StreamingTtsManager.clampSpeechRate(0.1f), 0.0001f)
        assertEquals(2.0f, StreamingTtsManager.clampSpeechRate(3.5f), 0.0001f)
        assertEquals(1.25f, StreamingTtsManager.clampSpeechRate(1.25f), 0.0001f)

        assertEquals(0.5f, StreamingTtsManager.clampPitch(0.2f), 0.0001f)
        assertEquals(1.8f, StreamingTtsManager.clampPitch(2.4f), 0.0001f)
        assertEquals(1.1f, StreamingTtsManager.clampPitch(1.1f), 0.0001f)
    }
}
