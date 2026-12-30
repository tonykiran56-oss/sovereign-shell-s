package com.example

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import com.example.data.ModelCatalog
import com.example.data.ModelManager
import com.example.data.ModelsFolderScanner
import com.example.data.RawFolderDocument
import com.example.data.Sha256Calculator
import com.example.data.TransferEvent
import com.example.model.BackendPolicy
import com.example.model.ChatMode
import com.example.model.ComputeBackend
import com.example.model.LocalModelInfo
import com.example.model.ModelSpec
import com.example.model.ModelTransferState
import com.example.model.ModelVerificationStatus
import com.example.ui.BenchmarkViewModel
import java.io.File
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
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
class BackendPolicyAndFolderImportTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("sovereign_shell_s_mode_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        app.getSharedPreferences("sovereign_shell_s_model_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        File(app.filesDir, "models").deleteRecursively()
    }

    @Test
    fun catalogAssetMarksQwenCpuOnlyAndGemmaCpuAndGpu() {
        val catalog = ModelCatalog.loadFromAssets(app)
        assertEquals(4, catalog.size)

        val gemma = catalog.first { it.id == ModelSpec.GEMMA_4_E2B_IT.id }
        val qwen = catalog.first { it.id == ModelSpec.QWEN_3_5_0_8B.id }

        assertEquals(listOf(ComputeBackend.CPU, ComputeBackend.GPU), gemma.supportedBackends)
        assertEquals(listOf(ComputeBackend.CPU), qwen.supportedBackends)
    }

    @Test
    fun savedGpuForQwenSwitchesToCpuWithMessage() {
        app.getSharedPreferences("sovereign_shell_s_mode_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("active_chat_mode", ChatMode.CHAT.name)
            .putString("selected_backend", ComputeBackend.GPU.name)
            .commit()

        val vm = BenchmarkViewModel(app)
        val state = vm.uiState.value

        assertEquals(ModelSpec.QWEN_3_5_0_8B.id, state.modelSpec.id)
        assertEquals(ComputeBackend.CPU, state.selectedBackend)
        assertEquals(listOf(ComputeBackend.CPU), state.allowedBackends)
        assertNotNull(state.backendRestrictionNote)
        assertTrue(state.transientMessage?.contains("CPU") == true)
        assertTrue(state.transientMessage?.contains("Qwen") == true)

        val persistedBackend = app.getSharedPreferences("sovereign_shell_s_mode_prefs", Context.MODE_PRIVATE)
            .getString("selected_backend", null)
        assertEquals(ComputeBackend.CPU.name, persistedBackend)

        // Attempting to pick GPU on Qwen is refused.
        vm.consumeTransientMessage()
        vm.selectBackend(ComputeBackend.GPU)
        assertEquals(ComputeBackend.CPU, vm.uiState.value.selectedBackend)
        assertTrue(vm.uiState.value.transientMessage?.contains("CPU") == true)
    }

    @Test
    fun gemmaKeepsGpuAndSwitchingToQwenSwitchesToCpuWithNotice() {
        val vm = BenchmarkViewModel(app)

        vm.selectChatMode(ChatMode.REASONING)
        assertEquals(ModelSpec.GEMMA_4_E2B_IT.id, vm.uiState.value.modelSpec.id)
        assertEquals(listOf(ComputeBackend.CPU, ComputeBackend.GPU), vm.uiState.value.allowedBackends)
        assertNull(vm.uiState.value.backendRestrictionNote)

        vm.selectBackend(ComputeBackend.GPU)
        assertEquals(ComputeBackend.GPU, vm.uiState.value.selectedBackend)

        // Recreating ViewModel while on Gemma preserves GPU.
        val vmReloaded = BenchmarkViewModel(app)
        assertEquals(ModelSpec.GEMMA_4_E2B_IT.id, vmReloaded.uiState.value.modelSpec.id)
        assertEquals(ComputeBackend.GPU, vmReloaded.uiState.value.selectedBackend)
        assertNull(vmReloaded.uiState.value.transientMessage)

        // Switching to Chat (Qwen) forces CPU and notifies user.
        vmReloaded.selectChatMode(ChatMode.CHAT)
        assertEquals(ModelSpec.QWEN_3_5_0_8B.id, vmReloaded.uiState.value.modelSpec.id)
        assertEquals(ComputeBackend.CPU, vmReloaded.uiState.value.selectedBackend)
        assertTrue(vmReloaded.uiState.value.transientMessage?.contains("GPU") == true)
        assertTrue(vmReloaded.uiState.value.transientMessage?.contains("CPU") == true)
    }

    @Test
    fun nonCatalogModelInGemmaSlotForcesCpuOnly() {
        val modelsDir = File(app.filesDir, "models").apply { mkdirs() }
        val customFile = File(modelsDir, "my_custom_model.litertlm")
        customFile.writeText("custom-unverified-bytes")
        val customHash = Sha256Calculator.computeFileSha256(customFile)

        app.getSharedPreferences("sovereign_shell_s_model_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("model_${ModelSpec.GEMMA_4_E2B_IT.id}_path", customFile.absolutePath)
            .putString("model_${ModelSpec.GEMMA_4_E2B_IT.id}_sha256", customHash)
            .putBoolean("model_${ModelSpec.GEMMA_4_E2B_IT.id}_imported", true)
            .commit()
        app.getSharedPreferences("sovereign_shell_s_mode_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("active_chat_mode", ChatMode.REASONING.name)
            .putString("selected_backend", ComputeBackend.GPU.name)
            .commit()

        val vm = BenchmarkViewModel(app)
        val state = vm.uiState.value

        assertEquals(ModelVerificationStatus.CUSTOM_HASH_COMPUTED, state.localModel.verificationStatus)
        assertEquals(listOf(ComputeBackend.CPU), state.allowedBackends)
        assertEquals(ComputeBackend.CPU, state.selectedBackend)
        assertTrue(state.backendRestrictionNote?.contains("Не из каталога", ignoreCase = true) == true)
        assertTrue(state.transientMessage?.contains("CPU") == true)
    }

    @Test
    fun catalogMatchRequiresBothExactSizeAndSha256() {
        val catalog = ModelSpec.DEFAULT_CATALOG
        val qwen = ModelSpec.QWEN_3_5_0_8B

        assertEquals(
            qwen.id,
            ModelManager.matchCatalogSpec(qwen.expectedSizeBytes, qwen.expectedSha256, catalog)?.id,
        )
        // Wrong size with matching hash must NOT match.
        assertNull(ModelManager.matchCatalogSpec(qwen.expectedSizeBytes + 1L, qwen.expectedSha256, catalog))
        // Right size with wrong hash must NOT match.
        assertNull(ModelManager.matchCatalogSpec(qwen.expectedSizeBytes, "0".repeat(64), catalog))

        // BackendPolicy checks non-catalog status accurately.
        val unverified = LocalModelInfo(
            fileName = "other.litertlm",
            absolutePath = "/tmp/other.litertlm",
            sizeBytes = 123L,
            verificationStatus = ModelVerificationStatus.CUSTOM_HASH_COMPUTED,
            isImported = true,
        )
        assertEquals(listOf(ComputeBackend.CPU), BackendPolicy.allowedBackends(ModelSpec.GEMMA_4_E2B_IT, unverified))
    }

    @Test
    fun folderScannerFiltersLitertlmAndMarksInstalledStatus() {
        val docs = listOf(
            RawFolderDocument("content://tree/dir", "subdir.litertlm", 0L, DocumentsContract.Document.MIME_TYPE_DIR),
            RawFolderDocument("content://tree/txt", "readme.txt", 1024L, "text/plain"),
            RawFolderDocument("content://tree/qwen", ModelSpec.QWEN_3_5_0_8B.fileName, ModelSpec.QWEN_3_5_0_8B.expectedSizeBytes, "application/octet-stream"),
            RawFolderDocument("content://tree/custom", "alpha.litertlm", 4096L, "application/octet-stream"),
            RawFolderDocument("content://tree/gemma", ModelSpec.GEMMA_4_E2B_IT.fileName, ModelSpec.GEMMA_4_E2B_IT.expectedSizeBytes, "application/octet-stream"),
        )
        val installed = listOf(
            LocalModelInfo(
                fileName = ModelSpec.QWEN_3_5_0_8B.fileName,
                absolutePath = "/data/files/models/${ModelSpec.QWEN_3_5_0_8B.fileName}",
                sizeBytes = ModelSpec.QWEN_3_5_0_8B.expectedSizeBytes,
                verificationStatus = ModelVerificationStatus.VERIFIED,
            ),
        )

        val entries = ModelsFolderScanner.filterAndMarkFiles(
            rawDocs = docs,
            installedModels = installed,
            catalog = ModelSpec.DEFAULT_CATALOG,
        )

        assertEquals(3, entries.size)
        assertEquals("alpha.litertlm", entries[0].displayName)
        assertFalse(entries[0].isInstalled)
        assertNull(entries[0].matchedCatalogName)

        assertEquals(ModelSpec.GEMMA_4_E2B_IT.fileName, entries[1].displayName)
        assertFalse(entries[1].isInstalled)
        assertEquals("Gemma 4 E2B IT", entries[1].matchedCatalogName)

        assertEquals(ModelSpec.QWEN_3_5_0_8B.fileName, entries[2].displayName)
        assertTrue(entries[2].isInstalled)
        assertEquals("Qwen 3.5 0.8B", entries[2].matchedCatalogName)
    }

    @Test
    fun importCopiesSafelyAndLeavesNoTempFileAndKeepsOriginalIntact() {
        runBlocking {
            val sourceDir = File(app.cacheDir, "fake_user_folder").apply { mkdirs() }
            val sourceFile = File(sourceDir, "external_test.litertlm")
            val payload = "hello-litertlm-payload".toByteArray(Charsets.UTF_8)
            sourceFile.writeBytes(payload)

            val manager = ModelManager(app, ModelSpec.QWEN_3_5_0_8B)
            val events = manager.importModelFromUri(
                uri = Uri.fromFile(sourceFile),
                catalogSpecs = ModelSpec.DEFAULT_CATALOG,
                knownDisplayName = sourceFile.name,
                knownSizeBytes = payload.size.toLong(),
            ).toList()

            // Original in source folder is untouched.
            assertTrue(sourceFile.exists())
            assertEquals(payload.size.toLong(), sourceFile.length())

            val completed = events.filterIsInstance<TransferEvent.Completed>().firstOrNull()
            assertNotNull(completed)
            assertNull(completed!!.matchedSpecId)
            assertEquals(ModelVerificationStatus.CUSTOM_HASH_COMPUTED, completed.info.verificationStatus)
            assertEquals("external_test.litertlm", completed.info.fileName)

            val tempFile = File(app.filesDir, "models/external_test.litertlm.import.tmp")
            assertFalse(tempFile.exists())
            assertTrue(events.any { it is TransferEvent.StateChanged && it.state is ModelTransferState.Importing })

            sourceDir.deleteRecursively()
        }
    }

    @Test
    fun manifestDoesNotRequestManageExternalStorage() {
        val manifestFile = File("src/main/AndroidManifest.xml")
        if (manifestFile.exists()) {
            val content = manifestFile.readText(Charsets.UTF_8)
            assertFalse(content.contains("MANAGE_EXTERNAL_STORAGE"))
        }
    }
}
