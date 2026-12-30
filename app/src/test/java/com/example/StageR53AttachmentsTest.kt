package com.example

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.AttachmentLoader
import com.example.data.ChatHistoryDatabaseHelper
import com.example.data.MemoryDatabaseHelper
import com.example.engine.LlmEngine
import com.example.model.ChatMode
import com.example.model.ChatTarget
import com.example.model.ComputeBackend
import com.example.model.GenerationConfig
import com.example.model.ModelSpec
import com.example.model.PendingAttachment
import com.example.model.VisionCapabilityHelper
import com.example.network.PcCommandResponse
import com.example.ui.BenchmarkViewModel
import com.example.ui.screens.MainOrbScreen
import com.example.ui.theme.SovereignShellSTheme
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertArrayEquals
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
class StageR53AttachmentsTest {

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

    private class RecordingLlmEngine : LlmEngine {
        override var isInitialized: Boolean = true
        override var activeBackend: ComputeBackend? = ComputeBackend.CPU
        override val isGenerating: Boolean = false

        var lastPrompt: String? = null
        var lastImageBytes: ByteArray? = null
        var lastEnableVision: Boolean? = null

        override suspend fun load(modelPath: String, backend: ComputeBackend): Long = 10L

        override suspend fun load(
            modelPath: String,
            backend: ComputeBackend,
            enableVision: Boolean,
        ): Long {
            lastEnableVision = enableVision
            isInitialized = true
            activeBackend = backend
            return 10L
        }

        override fun generate(
            prompt: String,
            generationConfig: GenerationConfig,
        ): Flow<String> = generate(prompt, generationConfig, null)

        override fun generate(
            prompt: String,
            generationConfig: GenerationConfig,
            imageBytes: ByteArray?,
        ): Flow<String> {
            lastPrompt = prompt
            lastImageBytes = imageBytes
            return flow { emit("Ответ получен.") }
        }

        override fun cancel() {}
        override suspend fun close() { isInitialized = false }
    }

    @Test
    fun visionCapabilityHelper_matchesVerifiedModelsAndPcMode() {
        val gemma = ModelSpec.GEMMA_4_E2B_IT
        val qwen = ModelSpec.QWEN_3_5_0_8B
        val custom = qwen.copy(
            id = "custom-text-model",
            displayName = "Custom LLM",
            fileName = "custom_text.litertlm",
        )

        assertTrue(VisionCapabilityHelper.supportsVision(gemma))
        assertNull(VisionCapabilityHelper.unavailableReason(gemma, ChatTarget.PHONE))

        assertFalse(VisionCapabilityHelper.supportsVision(qwen))
        val qwenReason = VisionCapabilityHelper.unavailableReason(qwen, ChatTarget.PHONE)
        assertNotNull(qwenReason)
        assertTrue(qwenReason!!.contains("Qwen"))
        assertTrue(qwenReason.contains("Gemma"))

        assertFalse(VisionCapabilityHelper.supportsVision(custom))
        assertNotNull(VisionCapabilityHelper.unavailableReason(custom, ChatTarget.PHONE))

        assertEquals(
            "Вложения недоступны в режиме ПК.",
            VisionCapabilityHelper.unavailableReason(gemma, ChatTarget.PC),
        )
    }

    @Test
    fun attachmentLoader_filtersTypes_andTruncatesLongTextFiles() {
        assertTrue(AttachmentLoader.isAllowedTextFile("notes.txt", "text/plain"))
        assertTrue(AttachmentLoader.isAllowedTextFile("README.md", "text/markdown"))
        assertTrue(AttachmentLoader.isAllowedTextFile("data.json", "application/json"))
        assertTrue(AttachmentLoader.isAllowedTextFile("table.csv", "text/csv"))
        assertTrue(AttachmentLoader.isAllowedTextFile("Main.kt", "application/octet-stream"))
        assertTrue(AttachmentLoader.isAllowedTextFile("script.py", null))

        assertFalse(AttachmentLoader.isAllowedTextFile("photo.png", "image/png"))
        assertFalse(AttachmentLoader.isAllowedTextFile("movie.mp4", "video/mp4"))
        assertFalse(AttachmentLoader.isAllowedTextFile("doc.pdf", "application/pdf"))
        assertFalse(AttachmentLoader.isAllowedTextFile("archive.zip", "application/zip"))

        val max2048 = AttachmentLoader.maxCharsForContext(2048)
        assertTrue(max2048 in 800..12_000)

        val tempText = File.createTempFile("r53_long", ".txt", app.cacheDir)
        val longContent = "A".repeat(1500)
        tempText.writeText(longContent)
        try {
            val loaded = AttachmentLoader.loadTextFile(app, Uri.fromFile(tempText), maxChars = 600).getOrThrow()
            assertTrue(loaded.truncated)
            assertEquals(600, loaded.content.length)
            assertEquals(1500, loaded.originalLength)
        } finally {
            tempText.delete()
        }

        val tempBin = File.createTempFile("r53_bin", ".txt", app.cacheDir)
        tempBin.writeBytes(byteArrayOf(0x41, 0x00, 0x42))
        try {
            val failed = AttachmentLoader.loadTextFile(app, Uri.fromFile(tempBin), maxChars = 600)
            assertTrue(failed.isFailure)
        } finally {
            tempBin.delete()
        }
    }

    @Test
    fun textFileAndPhoto_stayOutOfMemoryDb_andOutOfPcMode() {
        val vm = BenchmarkViewModel(app)
        val fakeEngine = RecordingLlmEngine()
        vm.selectChatTarget(ChatTarget.PHONE)
        vm.assignModelToCurrentMode(ModelSpec.GEMMA_4_E2B_IT.id)
        // Assign fake engine AFTER model selection so syncEngineForSelectedModel doesn't close it
        // when the large Gemma weight file isn't present in the test sandbox.
        awaitCondition { !vm.uiState.value.isTransferring }
        vm.setLlmEngineForTest(fakeEngine)
        fakeEngine.isInitialized = true
        fakeEngine.activeBackend = ComputeBackend.CPU

        // 1. Text file goes ONLY to model prompt, never to memory.db or raw chat history
        val secretBody = "СЕКРЕТНОЕ_СОДЕРЖИМОЕ_ФАЙЛА_12345"
        vm.setPendingAttachmentForTest(
            PendingAttachment.TextFile(
                displayName = "secret.txt",
                content = secretBody,
                originalLength = secretBody.length,
                truncated = false,
                maxChars = 2000,
            ),
        )
        vm.updatePrompt("Сделай выжимку")
        vm.sendPrompt()
        awaitCondition { fakeEngine.lastPrompt != null && !vm.uiState.value.isGenerating }

        assertTrue(fakeEngine.lastPrompt!!.contains(secretBody))
        assertNull(fakeEngine.lastImageBytes)
        assertNull(vm.uiState.value.pendingAttachment)

        val lastTurn = vm.uiState.value.sessionHistory.last()
        assertTrue(lastTurn.prompt.contains("[Файл: secret.txt]"))
        assertFalse(lastTurn.prompt.contains(secretBody))

        val memoryDb = MemoryDatabaseHelper(app)
        assertTrue(memoryDb.searchRagContext(query = "СЕКРЕТНОЕ_СОДЕРЖИМОЕ_ФАЙЛА_12345").isEmpty())

        // 2. Photo bytes go ONLY to llmEngine.generate(..., imageBytes)
        val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02, 0xFF.toByte(), 0xD9.toByte())
        vm.setPendingAttachmentForTest(
            PendingAttachment.Photo(
                displayName = "cat.jpg",
                jpegBytes = fakeJpeg,
                width = 640,
                height = 480,
            ),
        )
        vm.updatePrompt("")
        vm.sendPrompt()
        awaitCondition { fakeEngine.lastImageBytes != null && !vm.uiState.value.isGenerating }

        assertArrayEquals(fakeJpeg, fakeEngine.lastImageBytes)
        assertNull(vm.uiState.value.pendingAttachment)
        assertTrue(vm.uiState.value.sessionHistory.last().prompt.contains("[Фото: cat.jpg]"))

        // 3. Switching to non-vision model drops pending photo
        vm.setPendingAttachmentForTest(
            PendingAttachment.Photo(
                displayName = "drop_me.jpg",
                jpegBytes = fakeJpeg,
                width = 320,
                height = 240,
            ),
        )
        vm.assignModelToCurrentMode(ModelSpec.QWEN_3_5_0_8B.id)
        assertNull(vm.uiState.value.pendingAttachment)

        // 4. Switching to PC mode drops pending attachment and PC Agent gets raw text only
        var capturedPcCommand: String? = null
        vm.setPcCommandSenderForTest { _, cmd, _, _ ->
            capturedPcCommand = cmd
            flowOf(PcCommandResponse(text = "ok"))
        }
        vm.setPendingAttachmentForTest(
            PendingAttachment.TextFile(
                displayName = "pc_blocked.txt",
                content = "НЕЛЬЗЯ_НА_ПК",
                originalLength = 12,
                truncated = false,
                maxChars = 2000,
            ),
        )
        vm.selectChatTarget(ChatTarget.PC)
        assertNull(vm.uiState.value.pendingAttachment)
        vm.updatePrompt("Статус ПК")
        vm.sendPrompt()
        awaitCondition { capturedPcCommand != null }
        assertEquals("Статус ПК", capturedPcCommand)
        assertFalse(capturedPcCommand!!.contains("НЕЛЬЗЯ_НА_ПК"))
    }

    @Test
    fun plusMenuAndPreviewChip_followModelVisionAndPcModeRules() {
        val vm = BenchmarkViewModel(app)
        vm.selectChatTarget(ChatTarget.PHONE)
        vm.assignModelToCurrentMode(ModelSpec.QWEN_3_5_0_8B.id)

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            SovereignShellSTheme {
                MainOrbScreen(
                    viewModel = vm,
                    onOpenSettings = {},
                    onOpenMemory = {},
                )
            }
        }
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.waitForIdle()

        // Qwen 3.5 0.8B: File visible, Photo hidden + explanation shown
        composeTestRule.onNodeWithTag("dock_plus_button").performClick()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("plus_attach_file").assertIsDisplayed()
        composeTestRule.onNodeWithTag("plus_attach_photo").assertDoesNotExist()
        composeTestRule.onNodeWithTag("plus_photo_unavailable_reason").assertIsDisplayed()

        // Switch to Gemma 4 E2B IT: both Photo & File visible
        vm.assignModelToCurrentMode(ModelSpec.GEMMA_4_E2B_IT.id)
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("plus_attach_photo").assertIsDisplayed()
        composeTestRule.onNodeWithTag("plus_attach_file").assertIsDisplayed()
        composeTestRule.onNodeWithTag("plus_photo_unavailable_reason").assertDoesNotExist()

        // Switch to PC mode: both hidden + PC notice shown
        vm.selectChatTarget(ChatTarget.PC)
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("plus_attach_photo").assertDoesNotExist()
        composeTestRule.onNodeWithTag("plus_attach_file").assertDoesNotExist()
        composeTestRule.onNodeWithTag("plus_attachments_pc_unavailable").assertIsDisplayed()

        // Dismiss the modal DropdownMenu popup before interacting with the preview chip.
        composeTestRule.onNodeWithTag("plus_mode_chat").performClick()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.waitForIdle()

        // Back to Phone mode: preview chip renders filename and removes on click
        vm.selectChatTarget(ChatTarget.PHONE)
        vm.setPendingAttachmentForTest(
            PendingAttachment.TextFile(
                displayName = "report.md",
                content = "Hello",
                originalLength = 5,
                truncated = false,
                maxChars = 2000,
            ),
        )
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pending_attachment_chip").assertIsDisplayed()
        composeTestRule.onNodeWithTag("pending_attachment_name").assertIsDisplayed()
        composeTestRule.onNodeWithTag("attachment_remove_button").performClick()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pending_attachment_chip").assertDoesNotExist()
        assertNull(vm.uiState.value.pendingAttachment)
    }
}
