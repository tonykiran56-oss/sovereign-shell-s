package com.example

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.ChatHistoryDatabaseHelper
import com.example.data.MemoryDatabaseHelper
import com.example.data.ModelCatalog
import com.example.engine.LlmEngine
import com.example.model.ChatMode
import com.example.model.ChatTarget
import com.example.model.ComputeBackend
import com.example.model.EngineState
import com.example.model.GenerationConfig
import com.example.model.GenerationParamsSettings
import com.example.model.ModelSpec
import com.example.model.VisionCapabilityHelper
import com.example.ui.BenchmarkViewModel
import com.example.ui.components.ChatModeSectionCard
import com.example.ui.components.GenerationParamsCard
import com.example.ui.theme.SovereignShellSTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class Stage63ParamsAndCatalogTest {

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

    private fun awaitCondition(timeoutMs: Long = 3_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            if (predicate()) return
            Thread.sleep(20L)
        }
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue("Condition not met within ${timeoutMs}ms", predicate())
    }

    private class TrackingLlmEngine : LlmEngine {
        override var isInitialized: Boolean = true
        override var activeBackend: ComputeBackend? = ComputeBackend.CPU
        override val isGenerating: Boolean = false

        var resetCount: Int = 0
        var lastSeedMessages: List<Pair<String, String>>? = null
        var closeCount: Int = 0
        var loadCount: Int = 0
        var lastLoadedMaxNumTokens: Int? = null
        var lastGenerationConfig: GenerationConfig? = null

        override suspend fun load(modelPath: String, backend: ComputeBackend): Long {
            loadCount += 1
            return 10L
        }

        override suspend fun load(
            modelPath: String,
            backend: ComputeBackend,
            enableVision: Boolean,
            maxNumTokens: Int?,
        ): Long {
            loadCount += 1
            lastLoadedMaxNumTokens = maxNumTokens
            return 10L
        }

        override fun generate(
            prompt: String,
            generationConfig: GenerationConfig,
        ): Flow<String> {
            lastGenerationConfig = generationConfig
            return flowOf("ok")
        }

        override fun cancel() {}
        override fun resetConversation() { resetCount += 1 }
        override fun resetConversation(initialMessages: List<Pair<String, String>>) {
            resetCount += 1
            lastSeedMessages = initialMessages
        }
        override suspend fun close() { closeCount += 1 }
    }

    @Test
    fun catalogAsset_containsGemma4E4BAndLfm25WithPinnedMetadata() {
        val catalog = ModelCatalog.loadFromAssets(app)
        assertEquals(4, catalog.size)

        val e4b = catalog.first { it.id == "gemma-4-e4b-it" }
        assertEquals("gemma-4-E4B-it.litertlm", e4b.fileName)
        assertEquals("b36a48015f01c40eb6f973fc4dd3b7e67d1f734e", e4b.revision)
        assertEquals(3_486_040_064L, e4b.expectedSizeBytes)
        assertEquals("5fe10535721076d52470ace26f54952b1648fbbaf5e56f707e5432a74dc5bd1d", e4b.expectedSha256)
        assertEquals("Apache-2.0", e4b.license)
        assertEquals(8, e4b.recommendedMinRamGb)
        assertTrue(e4b.isDownloadMetadataComplete)
        assertTrue(e4b.downloadUrl.contains(e4b.revision))

        val lfm = catalog.first { it.id == "lfm2.5-1.2b-instruct" }
        assertEquals("LFM2.5-1.2B-Instruct_int4.litertlm", lfm.fileName)
        assertEquals("67763498b4299e912a83984906c3a7f54e5256ef", lfm.revision)
        assertEquals(736_015_744L, lfm.expectedSizeBytes)
        assertEquals("e904729a8a8a0160658cb7cd22992e270a0547c05cc45b08c47ece5c0e29425b", lfm.expectedSha256)
        assertEquals("LFM Open License v1.0", lfm.license)
        assertEquals(listOf(ComputeBackend.CPU), lfm.supportedBackends)
        assertTrue(lfm.isDownloadMetadataComplete)
        assertTrue(lfm.downloadUrl.contains(lfm.revision))

        val qwen = catalog.first { it.id == "qwen-3.5-0.8b" }
        assertEquals("", qwen.revision) // Not fabricated since URL uses /main/
        assertFalse(qwen.isDownloadMetadataComplete)

        // Vision check: Gemma 4 E2B/E4B support vision; Qwen & LFM do not
        assertTrue(VisionCapabilityHelper.supportsVision(ModelSpec.GEMMA_4_E2B_IT))
        assertTrue(VisionCapabilityHelper.supportsVision(e4b))
        assertFalse(VisionCapabilityHelper.supportsVision(qwen))
        assertFalse(VisionCapabilityHelper.supportsVision(lfm))
    }

    @Test
    fun lowRamWarning_triggersOnlyForModelsAboveDeviceRam() {
        val e4b = ModelSpec.GEMMA_4_E4B_IT
        val warn6 = e4b.lowRamWarning(totalRamGb = 6)
        assertNotNull(warn6)
        assertTrue(warn6!!.contains("8 ГБ"))
        assertTrue(warn6.contains("6 ГБ"))
        assertNull(e4b.lowRamWarning(totalRamGb = 8))
        assertNull(e4b.lowRamWarning(totalRamGb = 12))

        assertNull(ModelSpec.LFM_2_5_1_2B.lowRamWarning(totalRamGb = 4))
        assertNull(ModelSpec.GEMMA_4_E2B_IT.lowRamWarning(totalRamGb = 4))
        assertNull(ModelSpec.QWEN_3_5_0_8B.lowRamWarning(totalRamGb = 4))
    }

    @Test
    fun generationParams_applyToConversationWithoutReloadingEngine_andPersist() {
        val clamped = GenerationParamsSettings(
            temperature = 9.9,
            topK = 0,
            topP = 2.0,
            maxOutputTokenOverride = 9999,
            contextWindowOverride = 777,
        ).normalized()
        assertEquals(GenerationParamsSettings.MAX_TEMPERATURE, clamped.temperature, 0.001)
        assertEquals(GenerationParamsSettings.MIN_TOP_K, clamped.topK)
        assertEquals(GenerationParamsSettings.MAX_TOP_P, clamped.topP, 0.001)
        assertEquals(GenerationParamsSettings.MAX_MAX_OUTPUT_TOKENS, clamped.maxOutputTokenOverride)
        assertNull(clamped.contextWindowOverride)

        val vm = BenchmarkViewModel(app)
        val engine = TrackingLlmEngine()
        vm.setLlmEngineForTest(engine)
        vm.selectChatTarget(ChatTarget.PHONE)

        // Changing maxOutputTokenOverride alone does NOT reset Conversation or reload Engine
        vm.updateGenerationParams(GenerationParamsSettings(maxOutputTokenOverride = 256))
        assertEquals(0, engine.resetCount)
        assertEquals(0, engine.closeCount)
        assertEquals(0, engine.loadCount)

        // Changing temperature/topK/topP resets Conversation ONLY (Engine untouched)
        vm.updateGenerationParams(
            GenerationParamsSettings(
                temperature = 0.25,
                topK = 15,
                topP = 0.8,
                maxOutputTokenOverride = 256,
            ),
        )
        assertEquals(1, engine.resetCount)
        assertEquals(0, engine.closeCount)
        assertEquals(0, engine.loadCount)

        vm.updatePrompt("Привет")
        vm.sendPrompt()
        awaitCondition { engine.lastGenerationConfig != null && !vm.uiState.value.isGenerating }

        val used = engine.lastGenerationConfig!!
        assertEquals(0.25, used.temperature, 0.001)
        assertEquals(15, used.topK)
        assertEquals(0.8, used.topP, 0.001)
        assertEquals(256, used.maxOutputToken)

        // Subsequent sampler change passes prior turn via initialMessages (preserves chat history!)
        vm.updateGenerationParams(
            GenerationParamsSettings(
                temperature = 0.5,
                topK = 15,
                topP = 0.8,
                maxOutputTokenOverride = 256,
                contextWindowOverride = 4096,
            ),
        )
        assertEquals(4096, vm.uiState.value.generationParams.contextWindowOverride)
        // Updating sampler without context change seeds prior chat history
        vm.updateGenerationParams(
            vm.uiState.value.generationParams.copy(topP = 0.85),
        )
        assertNotNull(engine.lastSeedMessages)
        assertEquals(1, engine.lastSeedMessages!!.size)
        assertEquals("Привет" to "ok", engine.lastSeedMessages!!.first())

        // Persisted in SharedPreferences
        val vm2 = BenchmarkViewModel(app)
        assertEquals(0.5, vm2.uiState.value.generationParams.temperature, 0.001)
        assertEquals(15, vm2.uiState.value.generationParams.topK)
        assertEquals(0.85, vm2.uiState.value.generationParams.topP, 0.001)
        assertEquals(256, vm2.uiState.value.generationParams.maxOutputTokenOverride)
        assertEquals(4096, vm2.uiState.value.generationParams.contextWindowOverride)

        // Reset restores defaults
        vm.resetGenerationParams()
        assertTrue(vm.uiState.value.generationParams.isDefault())
    }

    @Test
    fun generationParamsCard_rendersControlsApiNoteAndResetButton() {
        var resetClicked = false
        composeTestRule.setContent {
            SovereignShellSTheme {
                GenerationParamsCard(
                    params = GenerationParamsSettings(
                        temperature = 1.1,
                        topK = 20,
                        topP = 0.85,
                        maxOutputTokenOverride = 512,
                        contextWindowOverride = 2048,
                    ),
                    activeMode = ChatMode.CHAT,
                    isGenerating = false,
                    onUpdateParams = {},
                    onResetParams = { resetClicked = true },
                    autoContextTokens = 2048,
                )
            }
        }

        composeTestRule.onNodeWithTag("engine_param_temperature_slider").assertIsDisplayed()
        composeTestRule.onNodeWithTag("engine_param_topk_slider").assertIsDisplayed()
        composeTestRule.onNodeWithTag("engine_param_topp_slider").assertIsDisplayed()
        composeTestRule.onNodeWithTag("engine_param_max_tokens_slider").assertIsDisplayed()
        composeTestRule.onNodeWithTag("engine_param_context_section").assertIsDisplayed()
        composeTestRule.onNodeWithTag("engine_param_context_4096").assertIsDisplayed()
        composeTestRule.onNodeWithTag("engine_param_api_note").assertIsDisplayed()
        composeTestRule.onNodeWithTag("engine_param_reset_button")
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        assertTrue(resetClicked)
    }

    @Test
    fun chatModeSectionCard_showsAllFourModelsAndLowRamWarningForE4B() {
        composeTestRule.setContent {
            SovereignShellSTheme {
                ChatModeSectionCard(
                    catalog = ModelSpec.DEFAULT_CATALOG,
                    activeMode = ChatMode.CHAT,
                    modeModelAssignments = mapOf(ChatMode.CHAT to ModelSpec.GEMMA_4_E4B_IT.id),
                    localModelsById = emptyMap(),
                    engineState = EngineState.Unloaded,
                    isGenerating = false,
                    isTransferring = false,
                    onSelectMode = {},
                    onAssignModel = {},
                    onDownloadActiveModel = {},
                    totalRamGb = 6,
                )
            }
        }

        composeTestRule.onNodeWithTag("mode_model_gemma-4-e2b-it").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mode_model_gemma-4-e4b-it").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mode_model_qwen-3.5-0.8b").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mode_model_lfm2.5-1.2b-instruct").assertIsDisplayed()
        composeTestRule.onNodeWithTag("model_low_ram_warning").assertIsDisplayed()
    }
}
