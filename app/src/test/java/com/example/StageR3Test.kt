package com.example

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.MemoryDatabaseHelper
import com.example.engine.LlmEngine
import com.example.model.ChatMode
import com.example.model.ChatTarget
import com.example.model.ComputeBackend
import com.example.model.GenerationConfig
import com.example.model.MemoryEntry
import com.example.model.ModelSpec
import com.example.network.PcCommandResponse
import com.example.ui.BenchmarkViewModel
import com.example.ui.screens.MainOrbScreen
import com.example.ui.screens.SettingsAccordionScreen
import com.example.ui.screens.SettingsSection
import com.example.ui.theme.SovereignShellSTheme
import com.example.viewmodel.MemoryViewModel
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
class StageR3Test {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("sovereign_shell_s_mode_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()
        app.getSharedPreferences("sovereign_shell_s_model_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()
        val modelsDir = File(app.filesDir, "models")
        if (modelsDir.exists()) modelsDir.deleteRecursively()
        val dbFile = app.getDatabasePath(MemoryDatabaseHelper.DB_NAME)
        if (dbFile.exists()) dbFile.delete()
    }

    private class TrackingFakeLlmEngine(
        private val gate: CompletableDeferred<Unit>? = null,
    ) : LlmEngine {
        override var isInitialized: Boolean = false
        override var activeBackend: ComputeBackend? = null
        override val isGenerating: Boolean = false
        val loadedPaths = mutableListOf<String>()
        var lastPrompt: String? = null
        var closeCount: Int = 0

        override suspend fun load(modelPath: String, backend: ComputeBackend): Long {
            loadedPaths += modelPath
            isInitialized = true
            activeBackend = backend
            return 12L
        }

        override fun generate(prompt: String, generationConfig: GenerationConfig): Flow<String> = flow {
            lastPrompt = prompt
            emit("part1")
            gate?.await()
            emit("part2")
        }

        override fun cancel() {}

        override suspend fun close() {
            closeCount++
            isInitialized = false
            activeBackend = null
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

    private fun pumpFrames(totalMs: Long = 300L, stepMs: Long = 16L) {
        var elapsed = 0L
        while (elapsed < totalMs) {
            composeTestRule.mainClock.advanceTimeBy(stepMs)
            composeTestRule.waitForIdle()
            elapsed += stepMs
        }
    }

    private fun createDummyModelFile(spec: ModelSpec): File {
        val dir = File(app.filesDir, "models").apply { mkdirs() }
        return File(dir, spec.fileName).apply { writeText("dummy-${spec.id}") }
    }

    @Test
    fun switchingModes_autoLoadsDownloadedModel_andShowsMissingHintWhenNotDownloaded() {
        val qwenFile = createDummyModelFile(ModelSpec.QWEN_3_5_0_8B)
        val gemmaFile = createDummyModelFile(ModelSpec.GEMMA_4_E2B_IT)

        val vm = BenchmarkViewModel(app)
        val fakeEngine = TrackingFakeLlmEngine()
        vm.setLlmEngineForTest(fakeEngine)

        // Start in CHAT (Qwen downloaded), load Qwen first.
        vm.loadEngine()
        waitUntil { vm.uiState.value.loadedModelId == ModelSpec.QWEN_3_5_0_8B.id }
        assertEquals(listOf(qwenFile.absolutePath), fakeEngine.loadedPaths)

        // Switch to CODE (Gemma IS downloaded) -> should auto-load Gemma automatically.
        vm.selectChatMode(ChatMode.CODE)
        waitUntil { vm.uiState.value.loadedModelId == ModelSpec.GEMMA_4_E2B_IT.id }
        assertEquals(ChatMode.CODE, vm.uiState.value.activeMode)
        assertNull(vm.uiState.value.missingModelNoticeSpec)
        assertEquals(gemmaFile.absolutePath, fakeEngine.loadedPaths.last())

        // Remove Gemma file, switch back to CHAT then REASONING -> missing model hint must appear and engine unloads.
        vm.selectChatMode(ChatMode.CHAT)
        waitUntil { vm.uiState.value.loadedModelId == ModelSpec.QWEN_3_5_0_8B.id }

        gemmaFile.delete()
        vm.selectChatMode(ChatMode.REASONING)
        waitUntil { vm.uiState.value.loadedModelId == null }

        assertEquals(ChatMode.REASONING, vm.uiState.value.activeMode)
        assertNotNull(vm.uiState.value.missingModelNoticeSpec)
        assertEquals(ModelSpec.GEMMA_4_E2B_IT.id, vm.uiState.value.missingModelNoticeSpec?.id)
        assertTrue(vm.uiState.value.transientMessage.orEmpty().contains("не скачана"))
    }

    @Test
    fun switchingModes_isLockedWhileGenerating() {
        createDummyModelFile(ModelSpec.QWEN_3_5_0_8B)
        createDummyModelFile(ModelSpec.GEMMA_4_E2B_IT)

        val gate = CompletableDeferred<Unit>()
        val vm = BenchmarkViewModel(app)
        val fakeEngine = TrackingFakeLlmEngine(gate = gate)
        vm.setLlmEngineForTest(fakeEngine)
        if (vm.uiState.value.injectRagContext) vm.toggleInjectRagContext()

        vm.loadEngine()
        waitUntil { vm.uiState.value.isEngineLoaded }
        val loadCountBefore = fakeEngine.loadedPaths.size

        vm.updatePrompt("Привет")
        vm.sendPrompt()
        waitUntil { vm.uiState.value.isGenerating }

        vm.selectChatMode(ChatMode.CODE)
        assertEquals(ChatMode.CHAT, vm.uiState.value.activeMode)
        assertEquals(ModelSpec.QWEN_3_5_0_8B.id, vm.uiState.value.modelSpec.id)
        assertEquals(loadCountBefore, fakeEngine.loadedPaths.size)

        gate.complete(Unit)
        waitUntil { !vm.uiState.value.isGenerating }
    }

    @Test
    fun aboutDiagnosticReport_containsRequiredFields_andExcludesAllSecretsAndPrivateData() {
        val secretToken = "sk-super-secret-token-XYZ-999"
        val secretHost = "http://100.88.77.66:8765"
        val secretPrompt = "секретный вопрос про пароль"
        val secretMemory = "личная заметка код сейфа 4242"

        val db = MemoryDatabaseHelper(app)
        try {
            db.upsertEntry(
                MemoryEntry(
                    id = "mem_priv",
                    title = "Секрет",
                    content = secretMemory,
                    source = "note",
                    timestamp = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis(),
                    status = MemoryEntry.STATUS_VERIFIED,
                    confidence = 0.9,
                    expiresAt = 0L,
                ),
            )
        } finally {
            db.close()
        }

        val vm = BenchmarkViewModel(app)
        val fakeEngine = TrackingFakeLlmEngine()
        vm.setLlmEngineForTest(fakeEngine)
        vm.updatePcHost(secretHost)
        vm.updatePcTokenDraft(secretToken)
        vm.savePcToken()

        createDummyModelFile(ModelSpec.QWEN_3_5_0_8B)
        vm.refreshStorageAndModel()
        vm.loadEngine()
        waitUntil { vm.uiState.value.isEngineLoaded }
        vm.updatePrompt(secretPrompt)
        vm.sendPrompt()
        waitUntil { !vm.uiState.value.isGenerating && vm.uiState.value.responseText.isNotEmpty() }

        val report = vm.buildAboutDiagnosticReport()
        assertTrue("Report must contain app version", report.contains(BuildConfig.VERSION_NAME))
        assertTrue("Report must contain device label", report.contains("Устройство:"))
        assertTrue("Report must contain Android label", report.contains("Android:"))
        assertTrue("Report must contain model name", report.contains(ModelSpec.QWEN_3_5_0_8B.displayName))
        assertTrue("Report must contain CPU/GPU", report.contains("CPU") || report.contains("GPU"))

        assertFalse("Report must NOT contain auth token", report.contains(secretToken))
        assertFalse("Report must NOT contain PC host", report.contains(secretHost))
        assertFalse("Report must NOT contain PC IP", report.contains("100.88.77.66"))
        assertFalse("Report must NOT contain prompt/chat", report.contains(secretPrompt))
        assertFalse("Report must NOT contain response", report.contains("part1"))
        assertFalse("Report must NOT contain memory entry", report.contains(secretMemory))
    }

    @Test
    fun customSystemPrompt_appliesOnlyInPhoneMode_neverInPcMode() {
        createDummyModelFile(ModelSpec.QWEN_3_5_0_8B)
        val vm = BenchmarkViewModel(app)
        val fakeEngine = TrackingFakeLlmEngine()
        vm.setLlmEngineForTest(fakeEngine)
        if (vm.uiState.value.injectRagContext) vm.toggleInjectRagContext()

        vm.updateSystemPrompt("Отвечай в одном предложении.")
        vm.loadEngine()
        waitUntil { vm.uiState.value.isEngineLoaded }

        vm.updatePrompt("Что такое Kotlin?")
        vm.sendPrompt()
        waitUntil { !vm.uiState.value.isGenerating && vm.uiState.value.responseText.isNotEmpty() }
        assertTrue(fakeEngine.lastPrompt.orEmpty().startsWith("Отвечай в одном предложении."))
        assertTrue(fakeEngine.lastPrompt.orEmpty().contains("Что такое Kotlin?"))

        val capturedPcCommands = mutableListOf<String>()
        vm.setPcCommandSenderForTest { _, command, _, _ ->
            capturedPcCommands += command
            flowOf(PcCommandResponse(text = "ok", badge = "PC AGENT", isStdout = false))
        }
        vm.selectChatTarget(ChatTarget.PC)
        vm.updatePcHost("http://192.168.1.50:8765")
        vm.updatePrompt("статус")
        vm.sendPrompt()
        waitUntil { capturedPcCommands.isNotEmpty() }
        assertEquals(listOf("статус"), capturedPcCommands)
    }

    @Test
    fun plusMenu_showsOrderedModesAndMemory_marksActive_andOpensMemory() {
        val vm = BenchmarkViewModel(app)
        var memoryOpened = false
        var modelsSettingsOpened = false

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            SovereignShellSTheme {
                MainOrbScreen(
                    viewModel = vm,
                    onOpenSettings = {},
                    onOpenModelsSettings = { modelsSettingsOpened = true },
                    onOpenMemory = { memoryOpened = true },
                )
            }
        }
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.waitForIdle()

        // Open '+' menu and verify items & active marker on Диалог (CHAT).
        composeTestRule.onNodeWithTag("dock_plus_button").performClick()
        pumpFrames(200L)

        composeTestRule.onNodeWithTag("plus_mode_chat").assertIsDisplayed()
        composeTestRule.onNodeWithTag("plus_mode_code").assertIsDisplayed()
        composeTestRule.onNodeWithTag("plus_mode_reasoning").assertIsDisplayed()
        composeTestRule.onNodeWithTag("plus_open_memory").assertIsDisplayed()
        composeTestRule.onNodeWithText("Диалог").assertIsDisplayed()
        composeTestRule.onNodeWithText("Код").assertIsDisplayed()
        composeTestRule.onNodeWithText("Рассуждения").assertIsDisplayed()
        composeTestRule.onNodeWithText("Память").assertIsDisplayed()
        composeTestRule.onNodeWithTag("plus_mode_active_chat", useUnmergedTree = true).assertExists()

        // Switch to Код (Gemma not downloaded -> missing model notice appears with К моделям button).
        composeTestRule.onNodeWithTag("plus_mode_code").performClick()
        pumpFrames(300L)
        assertEquals(ChatMode.CODE, vm.uiState.value.activeMode)
        composeTestRule.onNodeWithTag("notice_missing_model_goto_models").assertIsDisplayed()
        composeTestRule.onNodeWithTag("notice_missing_model_goto_models").performClick()
        pumpFrames(200L)
        assertTrue(modelsSettingsOpened)

        // Open '+' menu again: Код is now active, then open Память.
        composeTestRule.onNodeWithTag("dock_plus_button").performClick()
        pumpFrames(200L)
        composeTestRule.onNodeWithTag("plus_mode_active_code", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithTag("plus_open_memory").performClick()
        pumpFrames(200L)
        assertTrue(memoryOpened)
    }

    @Test
    fun settingsAccordion_hasAll7Sections_andKeepsOnlyOneOpenAtATime() {
        val benchmarkVm = BenchmarkViewModel(app)
        val memoryVm = MemoryViewModel(app)

        composeTestRule.setContent {
            SovereignShellSTheme {
                SettingsAccordionScreen(
                    benchmarkViewModel = benchmarkVm,
                    memoryViewModel = memoryVm,
                    onOpenMemory = {},
                    initialSection = SettingsSection.MODEL,
                )
            }
        }
        composeTestRule.waitForIdle()

        // Verify all 7 section headers exist.
        SettingsSection.entries.forEach { section ->
            composeTestRule.onNodeWithTag("settings_section_${section.name.lowercase()}")
                .performScrollTo()
                .assertIsDisplayed()
        }

        // Initially only MODEL is expanded.
        composeTestRule.onNodeWithTag("settings_section_content_model").assertExists()
        composeTestRule.onNodeWithTag("settings_section_content_about").assertDoesNotExist()

        // Opening ABOUT must close MODEL.
        composeTestRule.onNodeWithTag("settings_section_about")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_section_content_about").assertExists()
        composeTestRule.onNodeWithTag("settings_section_content_model").assertDoesNotExist()
        composeTestRule.onNodeWithTag("about_copy_report_button")
            .performScrollTo()
            .assertIsDisplayed()
    }
}
