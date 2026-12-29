package com.example

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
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
class VoiceInputViewModelTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("sovereign_shell_s_stt_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun beginVoiceSessionClearsPromptAndAutoSendIsOnByDefault() {
        val vm = BenchmarkViewModel(app)
        assertTrue(vm.uiState.value.sttState.autoSendVoice)

        vm.updatePrompt("предыдущий текст")
        val sid = vm.beginVoiceSession()

        assertTrue(vm.isVoiceSessionActive(sid))
        assertEquals("", vm.uiState.value.promptText)
    }

    @Test
    fun autoSendRoutesQuickCommandThroughWhitelistExactlyOnce() {
        val vm = BenchmarkViewModel(app)
        val sid = vm.beginVoiceSession()
        vm.setListening(true)

        val sent = vm.completeVoiceSession(sid, "который час?")
        assertTrue(sent)
        assertFalse(vm.uiState.value.sttState.isListening)
        assertEquals("", vm.uiState.value.promptText)
        assertEquals("который час?", vm.uiState.value.lastSentPrompt)
        assertTrue(vm.uiState.value.lastResponseFromQuickAction)
        assertTrue(vm.uiState.value.responseText.startsWith("Сейчас "))

        val firstReply = vm.uiState.value.responseText
        val duplicateSent = vm.completeVoiceSession(sid, "Заметка: не должно сохраниться")
        assertFalse(duplicateSent)
        assertEquals("", vm.uiState.value.promptText)
        assertEquals("который час?", vm.uiState.value.lastSentPrompt)
        assertEquals(firstReply, vm.uiState.value.responseText)
    }

    @Test
    fun emptyVoiceResultDoesNotSendOrChangeState() {
        val vm = BenchmarkViewModel(app)
        val sid = vm.beginVoiceSession()
        vm.setListening(true)

        val sent = vm.completeVoiceSession(sid, "   ")
        assertFalse(sent)
        assertFalse(vm.uiState.value.sttState.isListening)
        assertEquals("", vm.uiState.value.promptText)
        assertEquals("", vm.uiState.value.responseText)
        assertFalse(vm.uiState.value.lastResponseFromQuickAction)
    }

    @Test
    fun stopDuringRecordingCancelsSessionSoNothingIsSent() {
        val vm = BenchmarkViewModel(app)
        val sid = vm.beginVoiceSession()
        vm.setListening(true)

        vm.stopGeneration()
        assertFalse(vm.uiState.value.sttState.isListening)
        assertFalse(vm.isVoiceSessionActive(sid))

        val sentAfterStop = vm.completeVoiceSession(sid, "который час?")
        assertFalse(sentAfterStop)
        assertEquals("", vm.uiState.value.promptText)
        assertEquals("", vm.uiState.value.responseText)
        assertFalse(vm.uiState.value.lastResponseFromQuickAction)
    }

    @Test
    fun disablingAutoSendPutsTextWithoutSendingAndPersists() {
        val vm = BenchmarkViewModel(app)
        vm.setAutoSendVoice(false)
        assertFalse(vm.uiState.value.sttState.autoSendVoice)

        val sid = vm.beginVoiceSession()
        val sent = vm.completeVoiceSession(sid, "который час?")
        assertFalse(sent)
        assertEquals("который час?", vm.uiState.value.promptText)
        assertFalse(vm.uiState.value.lastResponseFromQuickAction)

        val vmReloaded = BenchmarkViewModel(app)
        assertFalse(vmReloaded.uiState.value.sttState.autoSendVoice)
    }

    @Test
    fun diagnosticReportIncludesTtsFieldsForTextAndVoicePaths() {
        val vm = BenchmarkViewModel(app)
        val report = vm.buildDiagnosticReport()

        assertTrue(report.contains("Голос TTS:"))
        assertTrue(report.contains("Сеть для голоса TTS:"))
        assertTrue(report.contains("Время до первого звука TTS:"))

        // Voice auto-send quick command path when TTS is enabled
        val sid = vm.beginVoiceSession()
        val sent = vm.completeVoiceSession(sid, "который час?")
        assertTrue(sent)
        assertTrue(vm.uiState.value.lastResponseFromQuickAction)
        assertTrue(vm.uiState.value.responseText.startsWith("Сейчас "))

        // Text quick command path
        vm.updatePrompt("который час?")
        vm.sendPrompt()
        assertTrue(vm.uiState.value.lastResponseFromQuickAction)
    }
}
