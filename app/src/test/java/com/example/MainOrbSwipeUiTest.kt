package com.example

import android.app.Application
import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.engine.LlmEngine
import com.example.model.ComputeBackend
import com.example.model.GenerationConfig
import com.example.ui.BenchmarkViewModel
import com.example.ui.screens.MainOrbScreen
import com.example.ui.theme.SovereignShellSTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class MainOrbSwipeUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private class StaticFakeLlmEngine(private val output: String) : LlmEngine {
        override val isInitialized: Boolean = true
        override val activeBackend: ComputeBackend = ComputeBackend.CPU
        override val isGenerating: Boolean = false
        override suspend fun load(modelPath: String, backend: ComputeBackend): Long = 1L
        override fun generate(prompt: String, generationConfig: GenerationConfig): Flow<String> =
            flowOf(output)
        override fun cancel() {}
        override suspend fun close() {}
    }

    private fun pumpAnimation(totalMs: Long = 450L, stepMs: Long = 16L) {
        var elapsed = 0L
        while (elapsed < totalMs) {
            composeTestRule.mainClock.advanceTimeBy(stepMs)
            composeTestRule.waitForIdle()
            elapsed += stepMs
        }
    }

    private fun setMainOrbContent(vm: BenchmarkViewModel) {
        // CognitiveOrb runs a continuous withFrameNanos loop while RESUMED.
        // Disable autoAdvance before setContent so Compose waitForIdle() doesn't loop forever.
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
    }

    @Test
    fun swipeUpOnMainScreen_withEmptyHistory_opensDialogSheetAndCullsOrb() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = BenchmarkViewModel(app)
        assertTrue(vm.uiState.value.sessionHistory.isEmpty())

        setMainOrbContent(vm)

        composeTestRule.onNodeWithTag("cognitive_orb").assertExists()
        composeTestRule.onNodeWithTag("dialog_sheet_root").assertDoesNotExist()

        // Drag upward more than 60.dp (240.dp slowly so distance rule alone triggers open).
        composeTestRule.onNodeWithTag("main_orb_swipe_area").performTouchInput {
            val dragPx = with(this) { 240.dp.toPx() }
            val start = Offset(centerX, centerY + dragPx * 0.4f)
            val end = Offset(centerX, start.y - dragPx)
            swipe(start = start, end = end, durationMillis = 500L)
        }
        pumpAnimation(500L)

        composeTestRule.onNodeWithTag("dialog_sheet_root").assertIsDisplayed()
        composeTestRule.onNodeWithTag("cognitive_orb").assertDoesNotExist()
    }

    @Test
    fun horizontalSwipeOnMainScreen_doesNotOpenDialogSheet() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = BenchmarkViewModel(app)

        setMainOrbContent(vm)

        composeTestRule.onNodeWithTag("main_orb_swipe_area").performTouchInput {
            swipeLeft()
        }
        pumpAnimation(400L)
        composeTestRule.onNodeWithTag("dialog_sheet_root").assertDoesNotExist()

        composeTestRule.onNodeWithTag("main_orb_swipe_area").performTouchInput {
            swipeRight()
        }
        pumpAnimation(400L)
        composeTestRule.onNodeWithTag("dialog_sheet_root").assertDoesNotExist()
    }

    @Test
    fun swipeUpStartingOnBottomCapsule_doesNotOpenDialogSheet() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = BenchmarkViewModel(app)

        setMainOrbContent(vm)

        composeTestRule.onNodeWithTag("orb_prompt_input").performTouchInput {
            val dragPx = with(this) { 180.dp.toPx() }
            val start = center
            val end = Offset(center.x, center.y - dragPx)
            swipe(start = start, end = end, durationMillis = 300L)
        }
        pumpAnimation(400L)

        composeTestRule.onNodeWithTag("dialog_sheet_root").assertDoesNotExist()
    }

    @Test
    fun fastShortSwipeUp_opensDialogSheet_andCloseButtonClosesIt() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = BenchmarkViewModel(app)

        setMainOrbContent(vm)

        // Short 45.dp upward swipe (< 60.dp threshold), fast (40ms => ~1125 dp/s > 650 dp/s).
        composeTestRule.onNodeWithTag("main_orb_swipe_area").performTouchInput {
            val dragPx = with(this) { 45.dp.toPx() }
            val start = Offset(centerX, centerY)
            val end = Offset(centerX, centerY - dragPx)
            swipe(start = start, end = end, durationMillis = 40L)
        }
        pumpAnimation(500L)

        composeTestRule.onNodeWithTag("dialog_sheet_root").assertIsDisplayed()

        composeTestRule.onNodeWithTag("dialog_sheet_close_button").performClick()
        pumpAnimation(450L)

        composeTestRule.onNodeWithTag("dialog_sheet_root").assertDoesNotExist()
        composeTestRule.onNodeWithTag("cognitive_orb").assertExists()
    }

    @Test
    fun swipeUpOnScrollableResponseCard_scrollsTextFirstThenOpensSheet() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = BenchmarkViewModel(app)
        val longResponse = (1..30).joinToString("\n") {
            "Строка длинного ответа номер $it для проверки прокрутки."
        }
        vm.setLlmEngineForTest(StaticFakeLlmEngine(longResponse))
        if (vm.uiState.value.injectRagContext) vm.toggleInjectRagContext()

        vm.updatePrompt("Длинный текст")
        vm.sendPrompt()
        val deadline = System.currentTimeMillis() + 3_000L
        while (System.currentTimeMillis() < deadline && vm.uiState.value.responseText.isBlank()) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(15L)
        }
        assertTrue(vm.uiState.value.responseText.isNotBlank())

        setMainOrbContent(vm)
        composeTestRule.onNodeWithTag("response_output_text", useUnmergedTree = true).assertExists()

        // First gentle upward swipe inside the scrollable text should scroll text without opening the sheet.
        composeTestRule.onNodeWithTag("response_output_text", useUnmergedTree = true).performTouchInput {
            val dragPx = with(this) { 90.dp.toPx() }
            val start = Offset(centerX, bottom - 10f)
            val end = Offset(centerX, (bottom - 10f - dragPx).coerceAtLeast(top))
            swipe(start = start, end = end, durationMillis = 600L)
        }
        pumpAnimation(450L)
        composeTestRule.onNodeWithTag("dialog_sheet_root").assertDoesNotExist()

        // Continuing to swipe up past the bottom of the text should open the dialog sheet.
        repeat(6) {
            if (composeTestRule.onAllNodes(hasTestTag("dialog_sheet_root"))
                    .fetchSemanticsNodes().isNotEmpty()
            ) return@repeat
            composeTestRule.onNodeWithTag("response_output_text", useUnmergedTree = true).performTouchInput {
                val dragPx = with(this) { 140.dp.toPx() }
                val start = Offset(centerX, bottom - 8f)
                val end = Offset(centerX, start.y - dragPx)
                swipe(start = start, end = end, durationMillis = 350L)
            }
            pumpAnimation(450L)
        }

        composeTestRule.onNodeWithTag("dialog_sheet_root").assertIsDisplayed()
    }
}
