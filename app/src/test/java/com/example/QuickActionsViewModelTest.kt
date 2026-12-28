package com.example

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.data.MemoryDatabaseHelper
import com.example.model.MemoryEntry
import com.example.ui.BenchmarkViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class QuickActionsViewModelTest {

    @Test
    fun quickNotePersistsToMemoryDbWithoutLoadedModel() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val dbFile = app.getDatabasePath(MemoryDatabaseHelper.DB_NAME)
        if (dbFile.exists()) dbFile.delete()

        val vm = BenchmarkViewModel(app)
        try {
            assertFalse("LLM engine should not be loaded", vm.uiState.value.isEngineLoaded)
            vm.updatePrompt("Заметка: проверить быструю команду")
            vm.sendPrompt()

            // Pump main looper and wait briefly for Dispatchers.IO write + UI state update.
            val deadline = System.currentTimeMillis() + 3_000L
            var found: MemoryEntry? = null
            val db = MemoryDatabaseHelper(app as Context)
            try {
                while (System.currentTimeMillis() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle()
                    found = db.getAllEntries().firstOrNull {
                        it.content == "проверить быструю команду" && it.source == "note"
                    }
                    if (found != null && vm.uiState.value.lastResponseFromQuickAction) break
                    Thread.sleep(25L)
                }
            } finally {
                db.close()
            }

            assertTrue("Expected quick note saved in memory.db", found != null)
            assertEquals(MemoryEntry.STATUS_VERIFIED, found!!.status)
            assertTrue(vm.uiState.value.lastResponseFromQuickAction)
        } finally {
            vm.updatePrompt("")
        }
    }

    @Test
    fun timeCommandExecutesWithoutLoadedModel() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = BenchmarkViewModel(app)
        assertFalse(vm.uiState.value.isEngineLoaded)

        val handled = vm.tryHandleQuickCommand("который час?")
        assertTrue(handled)
        assertTrue(vm.uiState.value.lastResponseFromQuickAction)
        assertTrue(vm.uiState.value.responseText.startsWith("Сейчас "))
    }
}
