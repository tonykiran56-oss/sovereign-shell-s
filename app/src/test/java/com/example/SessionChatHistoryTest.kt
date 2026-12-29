package com.example

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.engine.LlmEngine
import com.example.model.ChatMessageSource
import com.example.model.ChatTarget
import com.example.model.ComputeBackend
import com.example.model.GenerationConfig
import com.example.model.SessionChatHistory
import com.example.network.PcCommandResponse
import com.example.ui.BenchmarkViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SessionChatHistoryTest {

  private class StreamingFakeLlmEngine(
    private val chunk1: String,
    private val chunk2: String,
    private val gateBeforeSecondChunk: CompletableDeferred<Unit>,
  ) : LlmEngine {
    override val isInitialized: Boolean = true
    override val activeBackend: ComputeBackend = ComputeBackend.CPU
    override val isGenerating: Boolean = false
    var lastPrompt: String? = null
    var cancelCalled: Boolean = false

    override suspend fun load(modelPath: String, backend: ComputeBackend): Long = 10L

    override fun generate(prompt: String, generationConfig: GenerationConfig): Flow<String> = flow {
      lastPrompt = prompt
      emit(chunk1)
      gateBeforeSecondChunk.await()
      emit(chunk2)
    }

    override fun cancel() {
      cancelCalled = true
    }

    override suspend fun close() {}
  }

  @Test
  fun helper_addsUpdatesAndFinishesTurns() {
    var list = SessionChatHistory.appendTurn(
      history = emptyList(),
      id = 1L,
      prompt = "Привет",
      source = ChatMessageSource.PHONE,
      badge = "Чат",
    )
    assertEquals(1, list.size)
    assertTrue(list[0].isStreaming)
    assertEquals("", list[0].response)
    assertEquals(ChatMessageSource.PHONE, list[0].source)

    list = SessionChatHistory.updateStreamingResponse(list, id = 1L, response = "Здрав")
    assertEquals("Здрав", list[0].response)
    assertTrue(list[0].isStreaming)

    list = SessionChatHistory.finishTurn(
      history = list,
      id = 1L,
      response = "Здравствуйте!",
      wasStopped = false,
      errorText = null,
    )
    assertEquals("Здравствуйте!", list[0].response)
    assertFalse(list[0].isStreaming)
    assertFalse(list[0].wasStopped)
    assertNull(list[0].errorText)
  }

  @Test
  fun viewModel_phoneStreamsChunksInHistoryAndDoesNotLeakHistoryIntoNextPrompt() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vm = BenchmarkViewModel(app)
    val gate = CompletableDeferred<Unit>()
    val fakeEngine = StreamingFakeLlmEngine(
      chunk1 = "Первая ",
      chunk2 = "часть.",
      gateBeforeSecondChunk = gate,
    )
    vm.setLlmEngineForTest(fakeEngine)
    if (vm.uiState.value.injectRagContext) vm.toggleInjectRagContext()

    vm.updatePrompt("Вопрос один")
    vm.sendPrompt()

    // While gated between chunk1 and chunk2, partial text is visible in sessionHistory.
    waitUntil { vm.uiState.value.sessionHistory.firstOrNull()?.response == "Первая " }
    val midTurn = vm.uiState.value.sessionHistory.single()
    assertEquals("Вопрос один", midTurn.prompt)
    assertEquals(ChatMessageSource.PHONE, midTurn.source)
    assertTrue(midTurn.isStreaming)
    assertFalse(midTurn.wasStopped)

    gate.complete(Unit)
    waitUntil { vm.uiState.value.sessionHistory.firstOrNull()?.isStreaming == false }
    val finished = vm.uiState.value.sessionHistory.single()
    assertEquals("Первая часть.", finished.response)
    assertFalse(finished.wasStopped)

    // Send a second question and verify history is NOT injected into prompt sent to the model.
    val gate2 = CompletableDeferred<Unit>().apply { complete(Unit) }
    val fakeEngine2 = StreamingFakeLlmEngine("Ок", "", gate2)
    vm.setLlmEngineForTest(fakeEngine2)
    vm.updatePrompt("Вопрос два")
    vm.sendPrompt()
    waitUntil { vm.uiState.value.sessionHistory.size == 2 && !vm.uiState.value.sessionHistory.last().isStreaming }
    assertEquals("Вопрос два", fakeEngine2.lastPrompt)
  }

  @Test
  fun viewModel_stopMarksCurrentHistoryTurnStoppedAndKeepsPartialResponse() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vm = BenchmarkViewModel(app)
    val gate = CompletableDeferred<Unit>()
    val fakeEngine = StreamingFakeLlmEngine(
      chunk1 = "Начало ответа...",
      chunk2 = " не должно появиться",
      gateBeforeSecondChunk = gate,
    )
    vm.setLlmEngineForTest(fakeEngine)
    if (vm.uiState.value.injectRagContext) vm.toggleInjectRagContext()

    vm.updatePrompt("Длинный вопрос")
    vm.sendPrompt()
    waitUntil { vm.uiState.value.sessionHistory.firstOrNull()?.response == "Начало ответа..." }

    vm.stopGeneration()
    waitUntil { vm.uiState.value.sessionHistory.firstOrNull()?.isStreaming == false }

    assertTrue(fakeEngine.cancelCalled)
    val turn = vm.uiState.value.sessionHistory.single()
    assertEquals("Начало ответа...", turn.response)
    assertTrue(turn.wasStopped)
    assertFalse(turn.isStreaming)
  }

  @Test
  fun viewModel_pcModeRecordsPcSourceStreamsChunksAndNeverPersistsToDisk() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vm = BenchmarkViewModel(app)
    val gate = CompletableDeferred<Unit>()
    val capturedCommands = mutableListOf<String>()

    vm.setPcCommandSenderForTest { _, command, _, _ ->
      capturedCommands += command
      flow {
        emit(PcCommandResponse(text = "Ответ ", badge = "PC AGENT • 27B", isStdout = false))
        gate.await()
        emit(PcCommandResponse(text = "с ПК.", badge = "PC AGENT • 27B", isStdout = false))
      }
    }

    vm.selectChatTarget(ChatTarget.PC)
    vm.updatePcHost("http://192.168.1.100:8765")
    vm.updatePrompt("статус")
    vm.sendPrompt()

    waitUntil { vm.uiState.value.sessionHistory.firstOrNull()?.response == "Ответ " }
    val streamingTurn = vm.uiState.value.sessionHistory.single()
    assertEquals(ChatMessageSource.PC, streamingTurn.source)
    assertEquals("PC AGENT • 27B", streamingTurn.badge)
    assertTrue(streamingTurn.isStreaming)

    gate.complete(Unit)
    waitUntil { vm.uiState.value.sessionHistory.firstOrNull()?.isStreaming == false }
    val completedTurn = vm.uiState.value.sessionHistory.single()
    assertEquals("Ответ с ПК.", completedTurn.response)
    assertEquals(ChatMessageSource.PC, completedTurn.source)
    assertFalse(completedTurn.wasStopped)
    assertEquals(listOf("статус"), capturedCommands)

    // Session history is strictly in-memory: a fresh ViewModel starts with an empty history.
    val freshVm = BenchmarkViewModel(app)
    assertTrue(freshVm.uiState.value.sessionHistory.isEmpty())
  }

  private fun waitUntil(timeoutMs: Long = 3_000L, condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline && !condition()) {
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      Thread.sleep(15L)
    }
    assertTrue("Timed out waiting for condition", condition())
  }
}
