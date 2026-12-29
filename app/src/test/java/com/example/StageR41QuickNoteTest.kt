package com.example

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.data.ChatHistoryDatabaseHelper
import com.example.data.MemoryDatabaseHelper
import com.example.engine.LlmEngine
import com.example.model.ComputeBackend
import com.example.model.GenerationConfig
import com.example.ui.BenchmarkViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StageR41QuickNoteTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getDatabasePath(MemoryDatabaseHelper.DB_NAME).delete()
        app.getDatabasePath(ChatHistoryDatabaseHelper.DB_NAME).delete()
    }

    @After
    fun tearDown() {
        app.getDatabasePath(MemoryDatabaseHelper.DB_NAME).delete()
        app.getDatabasePath(ChatHistoryDatabaseHelper.DB_NAME).delete()
    }

    private class SingleReplyFakeEngine(private val reply: String) : LlmEngine {
        override val isInitialized: Boolean = true
        override val activeBackend: ComputeBackend = ComputeBackend.CPU
        override val isGenerating: Boolean = false
        override suspend fun load(modelPath: String, backend: ComputeBackend): Long = 1L
        override fun generate(prompt: String, generationConfig: GenerationConfig): Flow<String> = flowOf(reply)
        override fun cancel() {}
        override suspend fun close() {}
    }

    private fun readNotes(): List<String> {
        val db = MemoryDatabaseHelper(app)
        return try {
            db.getAllEntries().filter { it.source == "note" }.map { it.content }
        } finally {
            db.close()
        }
    }

    private fun waitUntil(timeoutMs: Long = 3_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline && !condition()) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(15L)
        }
        assertTrue("Timed out waiting for condition", condition())
    }

    @Test
    fun saveThis_withNoPreviousReply_savesNothingAndShowsNothingToSave() {
        val vm = BenchmarkViewModel(app)
        vm.updatePrompt("запиши это в заметки")
        vm.sendPrompt()

        waitUntil { vm.uiState.value.responseText == "Нечего записать" }
        assertTrue(readNotes().isEmpty())
    }

    @Test
    fun saveThis_savesPreviousAssistantReply_andConfirmsSavedText() {
        val vm = BenchmarkViewModel(app)
        val assistantReply = "Вылет в четверг в 18:40, терминал C"
        vm.setLlmEngineForTest(SingleReplyFakeEngine(assistantReply))
        if (vm.uiState.value.injectRagContext) vm.toggleInjectRagContext()

        vm.updatePrompt("Когда вылет?")
        vm.sendPrompt()
        waitUntil { vm.uiState.value.sessionHistory.size == 1 && !vm.uiState.value.sessionHistory[0].isStreaming }

        vm.updatePrompt("запиши это в заметки")
        vm.sendPrompt()
        waitUntil { vm.uiState.value.responseText.contains("Заметка сохранена") }

        assertEquals(listOf(assistantReply), readNotes())
        assertTrue(vm.uiState.value.responseText.contains("«$assistantReply»"))
    }

    @Test
    fun saveThat_stripsLeadingChto_andConfirmsSavedText() {
        val vm = BenchmarkViewModel(app)
        vm.updatePrompt("Запиши что купить фильтр для воды")
        vm.sendPrompt()

        waitUntil { vm.uiState.value.responseText.contains("купить фильтр для воды") }
        assertEquals(listOf("купить фильтр для воды"), readNotes())
        assertTrue(vm.uiState.value.responseText.contains("«купить фильтр для воды»"))
        assertTrue(!vm.uiState.value.responseText.contains("«что "))
    }
}
