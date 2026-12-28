package com.example

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.audio.TtsVoiceMode
import com.example.ui.BenchmarkViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TtsModeViewModelTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("sovereign_shell_s_tts_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun defaultModeIsOfflineAndFirstOnlineSwitchRequiresConsent() {
        val vm = BenchmarkViewModel(app)
        assertEquals(TtsVoiceMode.OFFLINE, vm.uiState.value.ttsState.voiceMode)
        assertFalse(vm.uiState.value.ttsState.onlineConsentAccepted)
        assertFalse(vm.uiState.value.showOnlineTtsConsentDialog)

        // First switch asks for consent and keeps OFFLINE active.
        vm.requestTtsVoiceMode(TtsVoiceMode.ONLINE)
        assertTrue(vm.uiState.value.showOnlineTtsConsentDialog)
        assertEquals(TtsVoiceMode.OFFLINE, vm.uiState.value.ttsState.voiceMode)

        // Cancel leaves mode strictly OFFLINE.
        vm.cancelEnableOnlineTts()
        assertFalse(vm.uiState.value.showOnlineTtsConsentDialog)
        assertEquals(TtsVoiceMode.OFFLINE, vm.uiState.value.ttsState.voiceMode)
        assertFalse(vm.uiState.value.ttsState.onlineConsentAccepted)
    }

    @Test
    fun confirmingOnlineModePersistsAcrossRestartsAndErrorsNeverSwitchModes() {
        val vm = BenchmarkViewModel(app)
        vm.requestTtsVoiceMode(TtsVoiceMode.ONLINE)
        assertTrue(vm.uiState.value.showOnlineTtsConsentDialog)

        vm.confirmEnableOnlineTts()
        assertFalse(vm.uiState.value.showOnlineTtsConsentDialog)
        assertEquals(TtsVoiceMode.ONLINE, vm.uiState.value.ttsState.voiceMode)
        assertTrue(vm.uiState.value.ttsState.onlineConsentAccepted)

        // Even after refresh/failure in Robolectric without a real TTS engine, mode stays ONLINE.
        vm.refreshTtsIfUnavailable()
        assertEquals(TtsVoiceMode.ONLINE, vm.uiState.value.ttsState.voiceMode)

        // Reloaded ViewModel preserves both ONLINE mode and accepted consent.
        val vmReloaded = BenchmarkViewModel(app)
        assertEquals(TtsVoiceMode.ONLINE, vmReloaded.uiState.value.ttsState.voiceMode)
        assertTrue(vmReloaded.uiState.value.ttsState.onlineConsentAccepted)

        // Switching back to OFFLINE persists immediately without dialog.
        vmReloaded.requestTtsVoiceMode(TtsVoiceMode.OFFLINE)
        assertEquals(TtsVoiceMode.OFFLINE, vmReloaded.uiState.value.ttsState.voiceMode)
        assertFalse(vmReloaded.uiState.value.showOnlineTtsConsentDialog)

        val vmAfterOffline = BenchmarkViewModel(app)
        assertEquals(TtsVoiceMode.OFFLINE, vmAfterOffline.uiState.value.ttsState.voiceMode)
    }

    @Test
    fun offlineWarningStringsMentionRhVoiceAndOnlineToggle() {
        val missing = app.getString(R.string.tts_status_ru_missing)
        val networkOnly = app.getString(R.string.tts_status_ru_offline_only_network)
        assertTrue(missing.contains("RHVoice"))
        assertTrue(missing.contains("Онлайн"))
        assertTrue(networkOnly.contains("RHVoice"))
        assertTrue(networkOnly.contains("Онлайн"))
    }
}
