package com.example

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.AgentsMdLoadResult
import com.example.data.AgentsMdLoader
import com.example.data.ChatHistoryDatabaseHelper
import com.example.data.MemoryDatabaseHelper
import com.example.data.ReadmeRagIndexer
import com.example.engine.LlmEngine
import com.example.model.ChatContextBudgetHelper
import com.example.model.ChatMessageSource
import com.example.model.ChatMode
import com.example.model.ChatSessionTurn
import com.example.model.ChatTarget
import com.example.model.ComputeBackend
import com.example.model.GenerationConfig
import com.example.model.MemoryEntry
import com.example.network.PcCommandResponse
import com.example.ui.BenchmarkUiState
import com.example.ui.BenchmarkViewModel
import com.example.ui.components.MemorySettingsSectionBody
import com.example.ui.components.OrbDialogSheet
import com.example.ui.components.PromptSettingsSectionBody
import com.example.ui.theme.SovereignShellSTheme
import com.example.viewmodel.MemoryUiState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class StageR51ContextTest {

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

    private class FakeEngine(
        private val shouldFail: Boolean = false,
        private val gate: CompletableDeferred<Unit>? = null,
    ) : LlmEngine {
        override var isInitialized: Boolean = true
        override var activeBackend: ComputeBackend? = ComputeBackend.CPU
        override val isGenerating: Boolean = false
        var lastPrompt: String? = null
        var resetCount: Int = 0

        override suspend fun load(modelPath: String, backend: ComputeBackend): Long = 1L

        override fun generate(prompt: String, generationConfig: GenerationConfig): Flow<String> = flow {
            lastPrompt = prompt
            if (shouldFail) {
                throw IllegalStateException("Test failure")
            }
            emit("Часть 1")
            gate?.await()
            emit(" — готово.")
        }

        override fun cancel() {}

        override fun resetConversation() {
            resetCount++
        }

        override suspend fun close() {}
    }

    private fun drainMain(rounds: Int = 8, sleepMs: Long = 40L) {
        repeat(rounds) {
            Thread.sleep(sleepMs)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun agentsMd_truncatesAt4000Chars_andBuildsClearHints() {
        val raw = "A".repeat(4500)
        val truncated = AgentsMdLoader.truncateContent(raw)
        assertTrue(truncated.truncated)
        assertEquals(4000, truncated.text.length)
        assertEquals(4500, truncated.originalLength)

        val truncMsg = AgentsMdLoader.buildStatusMessage(
            AgentsMdLoadResult.Loaded(
                content = truncated.text,
                originalLength = truncated.originalLength,
                truncated = true,
                folderName = "my_rules",
            )
        )
        assertNotNull(truncMsg)
        assertTrue(truncMsg!!.contains("обрезан"))
        assertTrue(truncMsg.contains("4000"))

        val missingMsg = AgentsMdLoader.buildStatusMessage(AgentsMdLoadResult.MissingFile("docs"))
        assertTrue(missingMsg!!.contains("не найден"))
        assertTrue(missingMsg.contains("docs"))

        val accessMsg = AgentsMdLoader.buildStatusMessage(
            AgentsMdLoadResult.AccessError("Нет доступа к папке.")
        )
        assertTrue(accessMsg!!.contains("Нет доступа"))
    }

    @Test
    fun agentsMd_appliedInPhoneMode_neverInPcMode() {
        val vm = BenchmarkViewModel(app)
        val engine = FakeEngine()
        var capturedPcCommand: String? = null
        vm.setLlmEngineForTest(engine)
        vm.setPcCommandSenderForTest { _, command, _, _ ->
            capturedPcCommand = command
            flowOf(PcCommandResponse(text = "ok"))
        }

        vm.setAgentsMdForTest(
            enabled = true,
            content = "Всегда отвечай кратко на русском.",
            folderName = "rules",
        )
        vm.updatePrompt("Привет")
        vm.sendPrompt()
        drainMain()

        val phonePrompt = engine.lastPrompt.orEmpty()
        assertTrue("Phone prompt must include AGENTS.md rules", phonePrompt.contains("Всегда отвечай кратко на русском."))

        // Switch to PC mode: AGENTS.md must NEVER be appended to PC command
        vm.selectChatTarget(ChatTarget.PC)
        vm.updatePrompt("открой браузер")
        vm.sendPrompt()
        drainMain()

        assertEquals("открой браузер", capturedPcCommand)
    }

    @Test
    fun readmeIndexing_toggleControlsSearch_andLeavesUserMemoryIntact() {
        val db = MemoryDatabaseHelper(app)
        try {
            db.ensureReadmeUpToDate()
            db.upsertEntry(
                MemoryEntry(
                    id = "user_fact_1",
                    title = "Имя пользователя",
                    content = "Меня зовут Алексей и я работаю на Android.",
                    source = "note",
                    timestamp = 1_000L,
                    updatedAt = 1_000L,
                    status = MemoryEntry.STATUS_VERIFIED,
                    confidence = 1.0,
                    expiresAt = 0L,
                )
            )

            // README describes only real features
            val readme = ReadmeRagIndexer.SOVEREIGN_SHELL_S_HELP_MD
            assertTrue(readme.contains("Gemma 4 E2B IT"))
            assertTrue(readme.contains("Qwen 3.5 0.8B"))
            assertTrue(readme.contains("AGENTS.md"))
            assertTrue(readme.contains("chat_history.db"))
            assertTrue(readme.contains("PC Agent"))
            assertTrue(readme.contains("Vosk"))
            assertTrue(readme.contains("запиши это"))

            // Enabled: README chunks are returned for "как ты работаешь"
            val enabledHits = db.searchRagContext(
                query = "как ты работаешь",
                maxUserFacts = 3,
                maxReadmeChunks = 3,
                includeReadme = true,
            )
            assertTrue(
                "README chunks should be returned when includeReadme=true",
                enabledHits.any { it.source == ReadmeRagIndexer.README_SOURCE },
            )

            // Disabled: README chunks excluded, user fact still intact in DB and search
            val disabledHits = db.searchRagContext(
                query = "как ты работаешь Алексей",
                maxUserFacts = 5,
                maxReadmeChunks = 3,
                includeReadme = false,
            )
            assertFalse(
                "README chunks must be excluded when includeReadme=false",
                disabledHits.any { it.source == ReadmeRagIndexer.README_SOURCE },
            )
            assertTrue(
                "User memory must remain untouched",
                disabledHits.any { it.id == "user_fact_1" },
            )
            assertTrue(db.getAllEntries().any { it.id == "user_fact_1" })
        } finally {
            db.close()
        }
    }

    @Test
    fun autoCompression_at75Percent_summarizesOlderAndKeepsLast4Verbatim() {
        val longChunk = "описание задачи проекта ".repeat(35)
        val turns = listOf(
            ChatSessionTurn(id = 1, prompt = "Старый вопрос 1: $longChunk", response = "Старый ответ 1: $longChunk", source = ChatMessageSource.PHONE),
            ChatSessionTurn(id = 2, prompt = "Старый вопрос 2: $longChunk", response = "Старый ответ 2: $longChunk", source = ChatMessageSource.PHONE),
            ChatSessionTurn(id = 3, prompt = "Предпоследний вопрос", response = "Предпоследний ответ", source = ChatMessageSource.PHONE),
            ChatSessionTurn(id = 4, prompt = "Последний вопрос", response = "Последний ответ", source = ChatMessageSource.PHONE),
        )

        val planOn = ChatContextBudgetHelper.planCompression(
            nCtx = 1024,
            systemPrompt = "",
            historyTurns = turns,
            newUserPrompt = "Новый вопрос",
            autoCompressEnabled = true,
            injectRagContext = false,
        )
        assertTrue(planOn.didCompress)
        assertEquals(4, planOn.recentVerbatimMessages.size)
        assertEquals("Предпоследний вопрос", planOn.recentVerbatimMessages[0].content)
        assertEquals("Предпоследний ответ", planOn.recentVerbatimMessages[1].content)
        assertEquals("Последний вопрос", planOn.recentVerbatimMessages[2].content)
        assertEquals("Последний ответ", planOn.recentVerbatimMessages[3].content)
        assertTrue(planOn.summaryText.contains("Старый вопрос 1"))
        val prefix = planOn.formatPrefix()
        assertTrue(prefix.contains("Сводка ранней части диалога:"))
        assertTrue(prefix.contains("Последние сообщения (дословно):"))

        // When OFF: no compression summary
        val planOff = ChatContextBudgetHelper.planCompression(
            nCtx = 1024,
            systemPrompt = "",
            historyTurns = turns,
            newUserPrompt = "Новый вопрос",
            autoCompressEnabled = false,
            injectRagContext = false,
        )
        assertFalse(planOff.didCompress)
    }

    private fun awaitCondition(timeoutMs: Long = 3_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return
            Thread.sleep(25L)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun autoCompression_commitsOnSuccess_rollsBackOnErrorAndStop_keepsUiHistoryUnchanged() {
        val bigText = "контекст диалога для проверки сжатия ".repeat(110)

        // Seed separate chats in chat_history.db with 4 turns each (>75% of model context)
        val db = ChatHistoryDatabaseHelper(app)
        val chatErr = "compress_test_err"
        val chatStop = "compress_test_stop"
        val chatOk = "compress_test_ok"
        try {
            listOf(chatErr to 100L, chatStop to 200L, chatOk to 300L).forEach { (id, base) ->
                db.upsertTurn(id, ChatSessionTurn(id = base + 1, prompt = "Первый $bigText", response = "Ответ1 $bigText", source = ChatMessageSource.PHONE, timestampMs = 1L))
                db.upsertTurn(id, ChatSessionTurn(id = base + 2, prompt = "Второй $bigText", response = "Ответ2 $bigText", source = ChatMessageSource.PHONE, timestampMs = 2L))
                db.upsertTurn(id, ChatSessionTurn(id = base + 3, prompt = "Третий вопрос", response = "Третий ответ", source = ChatMessageSource.PHONE, timestampMs = 3L))
                db.upsertTurn(id, ChatSessionTurn(id = base + 4, prompt = "Четвёртый вопрос", response = "Четвёртый ответ", source = ChatMessageSource.PHONE, timestampMs = 4L))
            }
        } finally {
            db.close()
        }

        // 1) Error case: must NOT commit summary or show "Контекст сжат"
        val vmErr = BenchmarkViewModel(app)
        vmErr.setLlmEngineForTest(FakeEngine(shouldFail = true))
        vmErr.openChat(chatErr)
        awaitCondition { vmErr.uiState.value.sessionHistory.size == 4 }
        assertEquals(4, vmErr.uiState.value.sessionHistory.size)
        vmErr.updatePrompt("Пятый вопрос")
        vmErr.sendPrompt()
        awaitCondition { vmErr.uiState.value.sessionHistory.size == 5 && !vmErr.uiState.value.isGenerating }
        assertEquals("", vmErr.getActiveCompressedSummaryForTest())
        assertFalse(vmErr.uiState.value.lastContextCompressed)
        assertFalse((vmErr.uiState.value.transientMessage ?: "").contains("Контекст сжат"))

        // 2) Stop case: must NOT commit summary
        val gate = CompletableDeferred<Unit>()
        val vmStop = BenchmarkViewModel(app)
        vmStop.setLlmEngineForTest(FakeEngine(gate = gate))
        vmStop.openChat(chatStop)
        awaitCondition { vmStop.uiState.value.sessionHistory.size == 4 }
        vmStop.updatePrompt("Пятый вопрос")
        vmStop.sendPrompt()
        awaitCondition { vmStop.uiState.value.isGenerating }
        vmStop.stopGeneration()
        gate.complete(Unit)
        awaitCondition { !vmStop.uiState.value.isGenerating && vmStop.uiState.value.sessionHistory.size == 5 }
        assertEquals("", vmStop.getActiveCompressedSummaryForTest())
        assertFalse(vmStop.uiState.value.lastContextCompressed)

        // 3) Success case: commits summary, keeps UI history intact, shows "Контекст сжат"
        val vmOk = BenchmarkViewModel(app)
        val okEngine = FakeEngine()
        vmOk.setLlmEngineForTest(okEngine)
        vmOk.openChat(chatOk)
        awaitCondition { vmOk.uiState.value.sessionHistory.size == 4 }
        vmOk.updatePrompt("Пятый вопрос")
        vmOk.sendPrompt()
        awaitCondition { vmOk.uiState.value.sessionHistory.size == 5 && !vmOk.uiState.value.isGenerating && vmOk.uiState.value.transientMessage == "Контекст сжат" }
        assertTrue(vmOk.getActiveCompressedSummaryForTest().isNotBlank())
        assertTrue(vmOk.uiState.value.lastContextCompressed)
        assertEquals("Контекст сжат", vmOk.uiState.value.transientMessage)
        assertTrue(okEngine.lastPrompt.orEmpty().contains("Сводка ранней части диалога:"))
        assertTrue(okEngine.lastPrompt.orEmpty().contains("Третий вопрос"))
        assertTrue(okEngine.lastPrompt.orEmpty().contains("Четвёртый ответ"))
        // Original 4 turns remain verbatim in UI history (+ 1 new turn = 5)
        assertEquals(5, vmOk.uiState.value.sessionHistory.size)
        assertTrue(vmOk.uiState.value.sessionHistory[0].prompt.startsWith("Первый"))
    }

    @Test
    fun orbDialogSheet_showsAgentsBadgeOnlyWhenActiveInPhoneMode() {
        val stateActive = BenchmarkUiState(
            chatTarget = ChatTarget.PHONE,
            agentsMdEnabled = true,
            agentsMdContent = "Правило",
            lastContextCompressed = true,
        )
        composeTestRule.setContent {
            SovereignShellSTheme {
                Box(modifier = Modifier.height(600.dp)) {
                    OrbDialogSheet(
                        uiState = stateActive,
                        batteryTempCelsius = 34.5f,
                        modelLabel = "Qwen 3.5",
                        isSheetOpen = true,
                        headerDragModifier = Modifier,
                        onClose = {},
                        onNewChat = {},
                        onClearChat = {},
                        onOpenChat = {},
                        onDeleteChat = {},
                        onDeleteAllChats = {},
                        onRefreshHistory = {},
                        onCopiedMessage = {},
                        bottomCapsule = @Composable {},
                    )
                }
            }
        }
        composeTestRule.onNodeWithTag("dialog_sheet_agents_badge").assertIsDisplayed()
        composeTestRule.onNodeWithText("AGENTS").assertIsDisplayed()
    }

    @Test
    fun settingsBodies_renderR51ContextControls() {
        composeTestRule.setContent {
            SovereignShellSTheme {
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                ) {
                    PromptSettingsSectionBody(
                        activeMode = ChatMode.CHAT,
                        systemPrompt = "",
                        injectRagContext = true,
                        lastRagChunkCount = 0,
                        isGenerating = false,
                        agentsMdEnabled = true,
                        agentsMdFolderName = "rules",
                        agentsMdContentLength = 4000,
                        agentsMdTruncated = true,
                        agentsMdStatusMessage = "AGENTS.md загружен, но обрезан до 4000 симв. (было 4500).",
                        autoCompressEnabled = true,
                        onSystemPromptChange = {},
                        onClearSystemPrompt = {},
                    )
                    MemorySettingsSectionBody(
                        memoryState = MemoryUiState(fts5Ready = true),
                        injectRagContext = true,
                        readmeIndexingEnabled = true,
                        onToggleInjectRag = {},
                        onToggleReadmeIndexing = {},
                        onSelectConflictMode = {},
                        onSyncMemory = {},
                        onReindexHelp = {},
                        onOpenMemoryScreen = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("settings_agents_md_toggle").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_agents_md_pick_folder_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_agents_md_status").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_auto_compress_toggle").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_readme_indexing_toggle").performScrollTo().assertIsDisplayed()
    }
}
