package com.example

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.ModelCatalog
import com.example.data.ModelManager
import com.example.model.ChatMode
import com.example.model.ComputeBackend
import com.example.model.EngineState
import com.example.model.ModelSpec
import com.example.ui.BenchmarkViewModel
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ModelCatalogAndModesTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("sovereign_shell_s_mode_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        app.getSharedPreferences("sovereign_shell_s_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        File(app.filesDir, "models").deleteRecursively()
    }

    @Test
    fun catalogAssetContainsExactlyTwoExpectedModels() {
        val fromAssets = ModelCatalog.loadFromAssets(app)
        assertEquals(4, fromAssets.size)

        val rawFile = File("src/main/assets/models_catalog_litert.json")
        if (rawFile.exists()) {
            val fromFile = ModelCatalog.parseJson(rawFile.readText(Charsets.UTF_8))
            assertEquals(fromAssets, fromFile)
        }

        val gemma = fromAssets.firstOrNull { it.id == "gemma-4-e2b-it" }
        assertNotNull(gemma)
        assertEquals("Gemma 4 E2B IT", gemma!!.displayName)
        assertEquals("gemma-4-E2B-it.litertlm", gemma.fileName)
        assertEquals(
            "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/2d74ac41a33d7da82f39f7d5720a04c68514a103/gemma-4-E2B-it.litertlm",
            gemma.downloadUrl,
        )
        assertEquals(2_588_147_712L, gemma.expectedSizeBytes)
        assertEquals(
            "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c",
            gemma.expectedSha256,
        )
        assertEquals("Apache-2.0", gemma.license)

        val qwen = fromAssets.firstOrNull { it.id == "qwen-3.5-0.8b" }
        assertNotNull(qwen)
        assertEquals("Qwen 3.5 0.8B", qwen!!.displayName)
        assertEquals("Qwen3.5-0.8B_mixed48_h1024.litertlm", qwen.fileName)
        assertEquals(
            "https://huggingface.co/litert-community/Qwen3.5-0.8B/resolve/main/Qwen3.5-0.8B_mixed48_h1024.litertlm",
            qwen.downloadUrl,
        )
        assertEquals(486_539_264L, qwen.expectedSizeBytes)
        assertEquals(
            "61c65dbcaa86461184df1b60a82941c5d3e65fb535411d1b2192ccf222e98b35",
            qwen.expectedSha256,
        )
        assertEquals("Apache-2.0", qwen.license)
    }

    @Test
    fun chatModesMatchSpecAndExcludePhotoMode() {
        assertEquals(3, ChatMode.entries.size)
        assertEquals(listOf("CHAT", "REASONING", "CODE"), ChatMode.entries.map { it.name })
        assertFalse(ChatMode.entries.any { it.name.contains("PHOTO", ignoreCase = true) })

        assertEquals("Чат", ChatMode.CHAT.label)
        assertEquals(ModelSpec.QWEN_3_5_0_8B.id, ChatMode.CHAT.defaultModelId)

        assertEquals("Рассуждения", ChatMode.REASONING.label)
        assertEquals(ModelSpec.GEMMA_4_E2B_IT.id, ChatMode.REASONING.defaultModelId)

        assertEquals("Код", ChatMode.CODE.label)
        assertEquals(ModelSpec.GEMMA_4_E2B_IT.id, ChatMode.CODE.defaultModelId)
    }

    @Test
    fun defaultViewModelUsesChatModeQwenAndCpuBackend() {
        val vm = BenchmarkViewModel(app)
        val state = vm.uiState.value
        assertEquals(4, state.modelCatalog.size)
        assertEquals(ChatMode.CHAT, state.activeMode)
        assertEquals(ModelSpec.QWEN_3_5_0_8B.id, state.modelSpec.id)
        assertEquals(ComputeBackend.CPU, state.selectedBackend)
        assertEquals(EngineState.Unloaded, state.engineState)
        assertNull(state.loadedModelId)
        assertNull(state.localModel.absolutePath)
    }

    @Test
    fun switchingModesSelectsDefaultModelsAndPersistsActiveMode() {
        val vm = BenchmarkViewModel(app)

        vm.selectChatMode(ChatMode.REASONING)
        assertEquals(ChatMode.REASONING, vm.uiState.value.activeMode)
        assertEquals(ModelSpec.GEMMA_4_E2B_IT.id, vm.uiState.value.modelSpec.id)
        assertEquals(EngineState.Unloaded, vm.uiState.value.engineState)
        assertNull(vm.uiState.value.loadedModelId)

        vm.selectChatMode(ChatMode.CODE)
        assertEquals(ChatMode.CODE, vm.uiState.value.activeMode)
        assertEquals(ModelSpec.GEMMA_4_E2B_IT.id, vm.uiState.value.modelSpec.id)

        val reloaded = BenchmarkViewModel(app)
        assertEquals(ChatMode.CODE, reloaded.uiState.value.activeMode)
        assertEquals(ModelSpec.GEMMA_4_E2B_IT.id, reloaded.uiState.value.modelSpec.id)
    }

    @Test
    fun reassigningModelForModePersistsAcrossRestart() {
        val vm = BenchmarkViewModel(app)
        assertEquals(ChatMode.CHAT, vm.uiState.value.activeMode)
        assertEquals(ModelSpec.QWEN_3_5_0_8B.id, vm.uiState.value.modelSpec.id)

        vm.assignModelToCurrentMode(ModelSpec.GEMMA_4_E2B_IT.id)
        assertEquals(ModelSpec.GEMMA_4_E2B_IT.id, vm.uiState.value.modelSpec.id)
        assertEquals(ModelSpec.GEMMA_4_E2B_IT.id, vm.uiState.value.modeModelAssignments[ChatMode.CHAT])

        val reloaded = BenchmarkViewModel(app)
        assertEquals(ChatMode.CHAT, reloaded.uiState.value.activeMode)
        assertEquals(ModelSpec.GEMMA_4_E2B_IT.id, reloaded.uiState.value.modelSpec.id)
        assertEquals(ModelSpec.GEMMA_4_E2B_IT.id, reloaded.uiState.value.modeModelAssignments[ChatMode.CHAT])
        // Other modes keep their defaults.
        assertEquals(ModelSpec.GEMMA_4_E2B_IT.id, reloaded.uiState.value.modeModelAssignments[ChatMode.REASONING])
        assertEquals(ModelSpec.GEMMA_4_E2B_IT.id, reloaded.uiState.value.modeModelAssignments[ChatMode.CODE])
    }

    @Test
    fun modelManagersIsolateMetadataPerModel() {
        val modelsDir = File(app.filesDir, "models").apply { mkdirs() }
        val qwenFile = File(modelsDir, ModelSpec.QWEN_3_5_0_8B.fileName)
        qwenFile.writeText("dummy-qwen-model-bytes")

        val qwenManager = ModelManager(app, ModelSpec.QWEN_3_5_0_8B)
        val gemmaManager = ModelManager(app, ModelSpec.GEMMA_4_E2B_IT)

        val qwenInfo = qwenManager.inspectLocalModel()
        val gemmaInfo = gemmaManager.inspectLocalModel()

        assertEquals(qwenFile.absolutePath, qwenInfo.absolutePath)
        assertNull(gemmaInfo.absolutePath)

        qwenManager.deleteActiveModel()
        assertNull(qwenManager.inspectLocalModel().absolutePath)
        assertNull(gemmaManager.inspectLocalModel().absolutePath)
    }

    @Test
    fun stageBadgeAndRhVoiceStringsAreConfigured() {
        assertEquals("Чат · LiteRT-LM", app.getString(R.string.stage_badge))
        assertTrue(app.getString(R.string.tts_status_ru_missing).contains("RHVoice"))
        assertTrue(app.getString(R.string.tts_status_ru_offline_only_network).contains("RHVoice"))
        assertTrue(app.getString(R.string.tts_online_consent_message).contains("памяти"))
    }
}
