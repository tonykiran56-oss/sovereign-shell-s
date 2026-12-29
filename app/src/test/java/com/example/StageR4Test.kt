package com.example

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.ChatHistoryDatabaseHelper
import com.example.data.MemoryDatabaseHelper
import com.example.engine.LlmEngine
import com.example.model.ChatContextBudgetHelper
import com.example.model.ChatMessageSource
import com.example.model.ChatSessionTurn
import com.example.model.ChatTarget
import com.example.model.ComputeBackend
import com.example.model.GenerationConfig
import com.example.model.MemoryEntry
import com.example.network.PcCommandResponse
import com.example.ui.BenchmarkUiState
import com.example.ui.BenchmarkViewModel
import com.example.ui.components.OrbDialogSheet
import com.example.ui.theme.SovereignShellSTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class StageR4Test {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("sovereign_shell_s_mode_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()
        app.getDatabasePath(ChatHistoryDatabaseHelper.DB_NAME).delete()
        app.getDatabasePath(MemoryDatabaseHelper.DB_NAME).delete()
    }

    @After
    fun tearDown() {
        app.getDatabasePath(ChatHistoryDatabaseHelper.DB_NAME).delete()
        app.getDatabasePath(MemoryDatabaseHelper.DB_NAME).delete()
    }

    private class ResetTrackingFakeEngine(
        private val gate: CompletableDeferred<Unit>? = null,
    ) : LlmEngine {
        override var isInitialized: Boolean = true
        override var activeBackend: ComputeBackend? = ComputeBackend.CPU
        override val isGenerating: Boolean = false
        var lastPrompt: String? = null
        var resetCount: Int = 0
        var cancelCount: Int = 0

        override suspend fun load(modelPath: String, backend: ComputeBackend): Long = 5L

        override fun generate(prompt: String, generationConfig: GenerationConfig): Flow<String> = flow {
            lastPrompt = prompt
            emit("Ответ")
            gate?.await()
            emit(" готов.")
        }

        override fun cancel() {
            cancelCount++
        }

        override fun resetConversation() {
            resetCount++
        }

        override suspend fun close() {}
    }

    private fun seedMemoryFact(content: String) {
        val db = MemoryDatabaseHelper(app)
        try {
            db.upsertEntry(
                MemoryEntry(
                    id = "mem_keep_1",
                    title = "Важный факт",
                    content = content,
                    source = "note",
                    timestamp = 1_000L,
                    updatedAt = 1_000L,
                    status = MemoryEntry.STATUS_VERIFIED,
                    confidence = 1.0,
                    expiresAt = 0L,
                )
            )
        } finally {
            db.close()
        }
    }

    private fun readMemoryCount(): Int {
        val db = MemoryDatabaseHelper(app)
        return try {
            db.getAllEntries().count { it.id == "mem_keep_1" }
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
    fun persistenceAcrossRestart_savesToSeparateDb_andExcludesFromAboutReport() {
        val vm1 = BenchmarkViewModel(app)
        val engine1 = ResetTrackingFakeEngine()
        vm1.setLlmEngineForTest(engine1)
        if (vm1.uiState.value.injectRagContext) vm1.toggleInjectRagContext()

        val secretFirstQuestion = "Секретный первый вопрос про отпуск"
        vm1.updatePrompt(secretFirstQuestion)
        vm1.sendPrompt()
        waitUntil {
            vm1.uiState.value.sessionHistory.firstOrNull()?.isStreaming == false &&
                vm1.uiState.value.chatThreads.any { it.title.contains("Секретный первый вопрос") }
        }

        val savedChatId = vm1.uiState.value.activeChatId
        val report = vm1.buildAboutDiagnosticReport()
        assertFalse(report.contains(secretFirstQuestion))
        assertFalse(report.contains("Ответ готов."))
        assertFalse(report.contains("chat_history"))

        // Simulate app restart with a brand-new ViewModel.
        val vm2 = BenchmarkViewModel(app)
        waitUntil { vm2.uiState.value.chatThreads.any { it.id == savedChatId } }
        assertTrue(vm2.uiState.value.sessionHistory.isEmpty())

        vm2.openChat(savedChatId)
        waitUntil { vm2.uiState.value.sessionHistory.size == 1 }
        assertEquals(secretFirstQuestion, vm2.uiState.value.sessionHistory.single().prompt)
        assertEquals("Ответ готов.", vm2.uiState.value.sessionHistory.single().response)
    }

    @Test
    fun deleteSingleAndDeleteAll_andClearChat_preserveMemoryDb() {
        val memoryFact = "Это должно остаться в memory.db"
        seedMemoryFact(memoryFact)

        val vm = BenchmarkViewModel(app)
        val engine = ResetTrackingFakeEngine()
        vm.setLlmEngineForTest(engine)
        if (vm.uiState.value.injectRagContext) vm.toggleInjectRagContext()

        // Create chat 1
        vm.updatePrompt("Первый чат")
        vm.sendPrompt()
        waitUntil { vm.uiState.value.sessionHistory.size == 1 && !vm.uiState.value.sessionHistory[0].isStreaming }
        val chat1Id = vm.uiState.value.activeChatId
        waitUntil { vm.uiState.value.chatThreads.any { it.id == chat1Id } }

        // Create chat 2
        vm.startNewChat()
        waitUntil { vm.uiState.value.activeChatId != chat1Id }
        vm.updatePrompt("Второй чат")
        vm.sendPrompt()
        waitUntil { vm.uiState.value.sessionHistory.size == 1 && !vm.uiState.value.sessionHistory[0].isStreaming }
        val chat2Id = vm.uiState.value.activeChatId
        waitUntil { vm.uiState.value.chatThreads.size == 2 }

        // Clear chat 2 -> resets engine conversation, clears messages, keeps memory.db and chat 1
        val resetsBeforeClear = engine.resetCount
        vm.clearCurrentChat()
        waitUntil { vm.uiState.value.sessionHistory.isEmpty() && vm.uiState.value.chatThreads.none { it.id == chat2Id } }
        assertTrue(engine.resetCount > resetsBeforeClear)
        assertTrue(vm.uiState.value.chatThreads.any { it.id == chat1Id })
        assertEquals(1, readMemoryCount())

        // Recreate chat 3, delete chat 1 specifically, then delete all
        vm.updatePrompt("Третий чат")
        vm.sendPrompt()
        waitUntil { vm.uiState.value.chatThreads.size == 2 && !vm.uiState.value.sessionHistory[0].isStreaming }
        vm.deleteChat(chat1Id)
        waitUntil { vm.uiState.value.chatThreads.none { it.id == chat1Id } }
        assertEquals(1, vm.uiState.value.chatThreads.size)
        assertEquals(1, readMemoryCount())

        vm.deleteAllChats()
        waitUntil { vm.uiState.value.chatThreads.isEmpty() && vm.uiState.value.sessionHistory.isEmpty() }
        assertEquals(1, readMemoryCount())
    }

    @Test
    fun newChat_resetsContextAndDoesNotLeakOldPrompt() {
        val vm = BenchmarkViewModel(app)
        val engine = ResetTrackingFakeEngine()
        vm.setLlmEngineForTest(engine)
        if (vm.uiState.value.injectRagContext) vm.toggleInjectRagContext()

        val oldSecret = "СТАРЫЙ_СЕКРЕТ_ЧАТА_1"
        vm.updatePrompt(oldSecret)
        vm.sendPrompt()
        waitUntil { vm.uiState.value.sessionHistory.size == 1 && !vm.uiState.value.sessionHistory[0].isStreaming }
        val prevChatId = vm.uiState.value.activeChatId

        vm.startNewChat()
        waitUntil { vm.uiState.value.activeChatId != prevChatId && vm.uiState.value.sessionHistory.isEmpty() }
        assertTrue(engine.resetCount >= 1)

        vm.updatePrompt("Новый вопрос")
        vm.sendPrompt()
        waitUntil { vm.uiState.value.sessionHistory.size == 1 && !vm.uiState.value.sessionHistory[0].isStreaming }
        assertEquals("Новый вопрос", engine.lastPrompt)
        assertFalse(engine.lastPrompt.orEmpty().contains(oldSecret))
    }

    @Test
    fun openingOldChat_replaysOnlyRecentMessagesWithinLimit_andNeverToPc() {
        val db = ChatHistoryDatabaseHelper(app)
        val oldChatId = "chat_old_long"
        try {
            val oldLongPrompt = "САМОЕ_СТАРОЕ_СООБЩЕНИЕ " + "абвгд ".repeat(400)
            db.upsertTurn(
                oldChatId,
                ChatSessionTurn(
                    id = 100L,
                    prompt = oldLongPrompt,
                    response = "старый ответ " + "xyz ".repeat(300),
                    source = ChatMessageSource.PHONE,
                    timestampMs = 1_000L,
                ),
            )
            db.upsertTurn(
                oldChatId,
                ChatSessionTurn(
                    id = 101L,
                    prompt = "НЕДАВНИЙ_ВОПРОС_ИЗ_ИСТОРИИ",
                    response = "НЕДАВНИЙ_ОТВЕТ",
                    source = ChatMessageSource.PHONE,
                    timestampMs = 2_000L,
                ),
            )
        } finally {
            db.close()
        }

        val vm = BenchmarkViewModel(app)
        val engine = ResetTrackingFakeEngine()
        vm.setLlmEngineForTest(engine)
        if (vm.uiState.value.injectRagContext) vm.toggleInjectRagContext()

        vm.openChat(oldChatId)
        waitUntil { vm.uiState.value.sessionHistory.size == 2 }
        assertTrue(engine.resetCount >= 1)

        vm.updatePrompt("Продолжи тему")
        vm.sendPrompt()
        waitUntil { vm.uiState.value.sessionHistory.size == 3 && !vm.uiState.value.sessionHistory.last().isStreaming }
        val sentPrompt = engine.lastPrompt.orEmpty()
        assertTrue(sentPrompt.contains("Продолжи тему"))
        assertTrue(sentPrompt.contains("НЕДАВНИЙ_ОТВЕТ"))
        assertFalse(sentPrompt.contains("САМОЕ_СТАРОЕ_СООБЩЕНИЕ"))

        // PC mode must NEVER include replayed history.
        val capturedPc = mutableListOf<String>()
        vm.setPcCommandSenderForTest { _, command, _, _ ->
            capturedPc += command
            flowOf(PcCommandResponse(text = "ok", badge = "PC AGENT", isStdout = false))
        }
        vm.selectChatTarget(ChatTarget.PC)
        vm.updatePcHost("http://192.168.1.50:8765")
        vm.openChat(oldChatId)
        waitUntil { vm.uiState.value.sessionHistory.size == 3 }
        vm.updatePrompt("пинг")
        vm.sendPrompt()
        waitUntil { capturedPc.isNotEmpty() }
        assertEquals(listOf("пинг"), capturedPc)
    }

    @Test
    fun stopRunsFirst_whenNewOrClearCalledDuringGeneration() {
        val gate = CompletableDeferred<Unit>()
        val vm = BenchmarkViewModel(app)
        val engine = ResetTrackingFakeEngine(gate = gate)
        vm.setLlmEngineForTest(engine)
        if (vm.uiState.value.injectRagContext) vm.toggleInjectRagContext()

        vm.updatePrompt("Долгая генерация")
        vm.sendPrompt()
        waitUntil { vm.uiState.value.isGenerating }

        vm.startNewChat()
        waitUntil { engine.cancelCount > 0 && !vm.uiState.value.isGenerating && vm.uiState.value.sessionHistory.isEmpty() }
        assertTrue(engine.resetCount >= 1)
    }

    @Test
    fun ctxEstimate_usesApproximatePrefix_andHeaderShowsTwoRowsAndDialogs() {
        val usage = ChatContextBudgetHelper.estimateUsage(
            nCtx = 2048,
            systemPrompt = "",
            turns = listOf(
                ChatSessionTurn(
                    id = 1L,
                    prompt = "Привет",
                    response = "Здравствуйте",
                    source = ChatMessageSource.PHONE,
                )
            ),
            currentPrompt = "",
            injectRagContext = false,
        )
        assertTrue(usage.percent in 1..100)

        var cleared = false
        composeTestRule.setContent {
            SovereignShellSTheme {
                OrbDialogSheet(
                    uiState = BenchmarkUiState(
                        activeChatId = "chat_ui",
                        sessionHistory = listOf(
                            ChatSessionTurn(
                                id = 1L,
                                prompt = "Тест",
                                response = "Готово",
                                source = ChatMessageSource.PHONE,
                            )
                        ),
                        ctxUsage = usage.copy(usedTokens = 1800, maxTokens = 2048),
                        ctxIsApproximate = true,
                    ),
                    batteryTempCelsius = 33.2f,
                    modelLabel = "Qwen 3.5 0.8B",
                    isSheetOpen = true,
                    headerDragModifier = Modifier,
                    onClose = {},
                    onNewChat = {},
                    onClearChat = { cleared = true },
                    onOpenChat = {},
                    onDeleteChat = {},
                    onDeleteAllChats = {},
                    onRefreshHistory = {},
                    onCopiedMessage = {},
                    bottomCapsule = { Box(Modifier.height(56.dp)) },
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("dialog_sheet_history_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dialog_sheet_model_title").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dialog_sheet_new_chat_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dialog_sheet_menu_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dialog_sheet_close_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dialog_sheet_telemetry_row").assertIsDisplayed()
        composeTestRule.onNodeWithText("CTX ≈ 88%", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("ОЗУ", substring = true).assertIsDisplayed()

        // Overflow menu -> Очистить чат -> confirm dialog
        composeTestRule.onNodeWithTag("dialog_sheet_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dialog_sheet_clear_chat_item").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("confirm_clear_chat_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(cleared)
    }
}
