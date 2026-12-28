package com.example

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.engine.ThinkTagFilter
import com.example.model.BenchmarkMetrics
import com.example.model.BenchmarkReportFormatter
import com.example.model.ChatMode
import com.example.model.ComputeBackend
import com.example.model.DeviceInfo
import com.example.model.LocalModelInfo
import com.example.model.ModelVerificationStatus
import com.example.ui.BenchmarkViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ThinkingConfigAndFilterTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("sovereign_shell_s_mode_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun modeGenerationConfigsMatchSpec() {
        val chatCfg = ChatMode.CHAT.generationConfig
        assertFalse(chatCfg.enableThinking)
        assertEquals(0, chatCfg.thinkingTokenBudget)
        assertEquals(384, chatCfg.maxOutputToken)

        val codeCfg = ChatMode.CODE.generationConfig
        assertFalse(codeCfg.enableThinking)
        assertEquals(0, codeCfg.thinkingTokenBudget)
        assertEquals(512, codeCfg.maxOutputToken)

        val reasoningCfg = ChatMode.REASONING.generationConfig
        assertTrue(reasoningCfg.enableThinking)
        assertEquals(512, reasoningCfg.thinkingTokenBudget)
        assertTrue(reasoningCfg.maxOutputToken > reasoningCfg.thinkingTokenBudget)
        assertEquals(768, reasoningCfg.maxOutputToken)
    }

    @Test
    fun thinkTagFilterStripsQwenAndGemmaReasoningAcrossChunks() {
        val filter = ThinkTagFilter()
        val chunks = listOf(
            "<thi",
            "nk>Внутреннее ",
            "рассуждение</th",
            "ink>\n\n",
            "Готовый ",
            "ответ.",
        )
        val out = buildString {
            chunks.forEach { append(filter.process(it)) }
            append(filter.flush())
        }
        assertEquals("Готовый ответ.", out)

        val gemmaFilter = ThinkTagFilter()
        val gemmaChunks = listOf(
            "<|chan",
            "nel>thought\nstep 1\nstep 2",
            "<chan",
            "nel|>\nИтог: 42.",
        )
        val gemmaOut = buildString {
            gemmaChunks.forEach { append(gemmaFilter.process(it)) }
            append(gemmaFilter.flush())
        }
        assertEquals("Итог: 42.", gemmaOut)
    }

    @Test
    fun thinkTagFilterHandlesMixedCaseMultipleBlocksUnclosedAndCodeAngles() {
        val multi = ThinkTagFilter()
        val multiOut = multi.process("A <THINK>x</Think> B <think>y</think> C") + multi.flush()
        assertEquals("A  B  C", multiOut)

        val unclosed = ThinkTagFilter()
        val unclosedOut = unclosed.process("Начало <think>незавершённая мысль") + unclosed.flush()
        assertEquals("Начало ", unclosedOut)

        val code = ThinkTagFilter()
        val codeChunks = listOf("if (a < b && c <", "d) return x<", "t")
        val codeOut = buildString {
            codeChunks.forEach { append(code.process(it)) }
            append(code.flush())
        }
        assertEquals("if (a < b && c <d) return x<t", codeOut)
    }

    @Test
    fun reportFormatterIncludesModeModelThinkingAndTimings() {
        val report = BenchmarkReportFormatter.buildReport(
            deviceInfo = DeviceInfo(
                manufacturer = "Brand",
                model = "Phone",
                androidRelease = "15",
                sdkInt = 35,
                supportedAbis = "arm64-v8a",
                appVersion = "1.0.0 (1)",
            ),
            modelInfo = LocalModelInfo(
                fileName = "Qwen3.5-0.8B_mixed48_h1024.litertlm",
                sizeBytes = 486_539_264L,
                verificationStatus = ModelVerificationStatus.VERIFIED,
            ),
            requestedBackend = ComputeBackend.CPU,
            metrics = BenchmarkMetrics(
                chatModeLabel = "Чат",
                modelDisplayName = "Qwen 3.5 0.8B",
                thinkingEnabled = false,
                thinkingTokenBudget = 0,
                maxOutputToken = 384,
                timeToFirstTokenMs = 180L,
                totalGenerationMs = 950L,
            ),
            errorText = null,
        )

        assertTrue(report.contains("Режим: Чат"))
        assertTrue(report.contains("Модель: Qwen 3.5 0.8B (Qwen3.5-0.8B_mixed48_h1024.litertlm)"))
        assertTrue(report.contains("Рассуждения: выкл (бюджет 0 ток.)"))
        assertTrue(report.contains("Лимит токенов ответа: 384"))
        assertTrue(report.contains("Время до первого фрагмента: 180 мс"))
        assertTrue(report.contains("Общее время ответа: 950 мс"))
    }

    @Test
    fun viewModelReportReflectsActiveModeThinkingState() {
        val vm = BenchmarkViewModel(app)
        val chatReport = vm.buildDiagnosticReport()
        assertTrue(chatReport.contains("Режим: Чат"))
        assertTrue(chatReport.contains("Qwen 3.5 0.8B"))
        assertTrue(chatReport.contains("Рассуждения: выкл (бюджет 0 ток.)"))

        vm.selectChatMode(ChatMode.REASONING)
        val reasoningReport = vm.buildDiagnosticReport()
        assertTrue(reasoningReport.contains("Режим: Рассуждения"))
        assertTrue(reasoningReport.contains("Gemma 4 E2B IT"))
        assertTrue(reasoningReport.contains("Рассуждения: вкл (бюджет 512 ток.)"))

        vm.selectChatMode(ChatMode.CODE)
        val codeReport = vm.buildDiagnosticReport()
        assertTrue(codeReport.contains("Режим: Код"))
        assertTrue(codeReport.contains("Рассуждения: выкл (бюджет 0 ток.)"))
    }
}
