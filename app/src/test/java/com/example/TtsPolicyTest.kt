package com.example

import android.speech.tts.TextToSpeech
import com.example.audio.StreamingTtsManager
import com.example.audio.TtsUiState
import com.example.audio.TtsVoiceInfo
import com.example.audio.TtsVoiceMode
import com.example.audio.VoiceSelectionResult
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

    @Test
    fun selectOfflineRussianVoicePicksInstalledOfflineRuRuHighestQuality() {
        val voices = listOf(
            TtsVoiceInfo("en-us-local", "en-US", requiresNetwork = false, dataInstalled = true, quality = 500, latency = 100),
            TtsVoiceInfo("ru-ru-net", "ru-RU", requiresNetwork = true, dataInstalled = true, quality = 500, latency = 100),
            TtsVoiceInfo("ru-ru-missing", "ru-RU", requiresNetwork = false, dataInstalled = false, quality = 500, latency = 100),
            TtsVoiceInfo("ru-by-local", "ru-BY", requiresNetwork = false, dataInstalled = true, quality = 500, latency = 100),
            TtsVoiceInfo("ru-ru-std", "ru-RU", requiresNetwork = false, dataInstalled = true, quality = 300, latency = 200),
            TtsVoiceInfo("ru-ru-hq", "ru-RU", requiresNetwork = false, dataInstalled = true, quality = 400, latency = 250),
        )

        val result = StreamingTtsManager.selectOfflineRussianVoice(voices)
        assertTrue(result is VoiceSelectionResult.Selected)
        val selected = (result as VoiceSelectionResult.Selected).voice
        assertEquals("ru-ru-hq", selected.name)
        assertFalse(selected.requiresNetwork)
        assertTrue(selected.dataInstalled)
    }

    @Test
    fun selectOfflineRussianVoiceRejectsNetworkOnlyAndUninstalledRussianVoices() {
        val onlyNetworkOrUninstalled = listOf(
            TtsVoiceInfo("ru-ru-net", "ru-RU", requiresNetwork = true, dataInstalled = true, quality = 500),
            TtsVoiceInfo("ru-ru-not-downloaded", "ru-RU", requiresNetwork = false, dataInstalled = false, quality = 400),
            TtsVoiceInfo("en-us-local", "en-US", requiresNetwork = false, dataInstalled = true, quality = 400),
        )

        val result = StreamingTtsManager.selectOfflineRussianVoice(onlyNetworkOrUninstalled)
        assertEquals(VoiceSelectionResult.Missing(hasOnlyNetworkOrUninstalledRussian = true), result)
    }

    @Test
    fun selectOfflineRussianVoiceReturnsMissingWithoutFallbackToEnglish() {
        val englishOnly = listOf(
            TtsVoiceInfo("en-us-local", "en-US", requiresNetwork = false, dataInstalled = true, quality = 500),
        )

        assertEquals(
            VoiceSelectionResult.Missing(hasOnlyNetworkOrUninstalledRussian = false),
            StreamingTtsManager.selectOfflineRussianVoice(englishOnly),
        )
        assertEquals(
            VoiceSelectionResult.Missing(hasOnlyNetworkOrUninstalledRussian = false),
            StreamingTtsManager.selectOfflineRussianVoice(emptyList()),
        )
    }

    @Test
    fun describeTtsErrorCodeMapsStandardCodes() {
        assertEquals("ERROR", StreamingTtsManager.describeTtsErrorCode(TextToSpeech.ERROR))
        assertEquals("ERROR_NETWORK", StreamingTtsManager.describeTtsErrorCode(TextToSpeech.ERROR_NETWORK))
        assertEquals("ERROR_SYNTHESIS", StreamingTtsManager.describeTtsErrorCode(TextToSpeech.ERROR_SYNTHESIS))
        assertEquals("ERROR_OUTPUT", StreamingTtsManager.describeTtsErrorCode(TextToSpeech.ERROR_OUTPUT))
        assertEquals("ERROR_NOT_INSTALLED_YET", StreamingTtsManager.describeTtsErrorCode(TextToSpeech.ERROR_NOT_INSTALLED_YET))
    }

    @Test
    fun defaultModeIsOfflineAndInvalidPrefsFallBackToOffline() {
        assertEquals(TtsVoiceMode.OFFLINE, TtsUiState().voiceMode)
        assertFalse(TtsUiState().isOnlineVoiceMode)
        assertEquals(TtsVoiceMode.OFFLINE, StreamingTtsManager.parseVoiceMode(null))
        assertEquals(TtsVoiceMode.OFFLINE, StreamingTtsManager.parseVoiceMode("UNKNOWN_VALUE"))
        assertEquals(TtsVoiceMode.ONLINE, StreamingTtsManager.parseVoiceMode("ONLINE"))
    }

    @Test
    fun onlineModeAllowsRussianNetworkVoicesButNeverEnglishFallback() {
        val networkOnlyRussian = listOf(
            TtsVoiceInfo("en-us-local", "en-US", requiresNetwork = false, dataInstalled = true, quality = 500),
            TtsVoiceInfo("ru-ru-net", "ru-RU", requiresNetwork = true, dataInstalled = false, quality = 400, latency = 200),
        )

        // Item 4: Offline mode still refuses the network voice even when no offline Russian voice exists.
        assertEquals(
            VoiceSelectionResult.Missing(hasOnlyNetworkOrUninstalledRussian = true),
            StreamingTtsManager.selectRussianVoice(networkOnlyRussian, TtsVoiceMode.OFFLINE),
        )

        // Item 3: Online mode allows the Russian network voice.
        val onlineSelected = StreamingTtsManager.selectRussianVoice(networkOnlyRussian, TtsVoiceMode.ONLINE)
        assertTrue(onlineSelected is VoiceSelectionResult.Selected)
        val voice = (onlineSelected as VoiceSelectionResult.Selected).voice
        assertEquals("ru-ru-net", voice.name)
        assertTrue(voice.requiresNetwork)

        // Still refuses English-only even in Online mode.
        val englishOnly = listOf(
            TtsVoiceInfo("en-us-local", "en-US", requiresNetwork = false, dataInstalled = true, quality = 500),
        )
        assertEquals(
            VoiceSelectionResult.Missing(hasOnlyNetworkOrUninstalledRussian = false),
            StreamingTtsManager.selectRussianVoice(englishOnly, TtsVoiceMode.ONLINE),
        )
    }

    @Test
    fun onlineModeDetectsMissingNetworkExplicitly() {
        assertEquals(
            "NO_NETWORK",
            StreamingTtsManager.evaluateOnlineNetworkAvailability(
                mode = TtsVoiceMode.ONLINE,
                selectedVoiceRequiresNetwork = true,
                networkConnected = false,
            ),
        )
        assertEquals(
            null,
            StreamingTtsManager.evaluateOnlineNetworkAvailability(
                mode = TtsVoiceMode.ONLINE,
                selectedVoiceRequiresNetwork = true,
                networkConnected = true,
            ),
        )
        assertEquals(
            null,
            StreamingTtsManager.evaluateOnlineNetworkAvailability(
                mode = TtsVoiceMode.ONLINE,
                selectedVoiceRequiresNetwork = false,
                networkConnected = false,
            ),
        )
    }
}
