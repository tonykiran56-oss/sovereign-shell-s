package com.example

import android.app.Application
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import android.os.Looper
import com.example.data.MemoryDatabaseHelper
import com.example.model.ChatTarget
import com.example.model.MemoryEntry
import com.example.network.PcCommandResponse
import com.example.network.LlmNetworkClient
import com.example.network.PcAddressValidator
import com.example.ui.BenchmarkViewModel
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PcAgentValidationAndStateTest {

  @Test
  fun allowedHttpAddresses_passAndNormalize() {
    val cases = listOf(
      "localhost" to "http://localhost",
      "localhost:8000" to "http://localhost:8000",
      "http://LOCALHOST:8765/" to "http://localhost:8765",
      "127.0.0.1:8765" to "http://127.0.0.1:8765",
      "127.255.255.254" to "http://127.255.255.254",
      "10.0.0.1:8000" to "http://10.0.0.1:8000",
      "172.16.0.1:8765" to "http://172.16.0.1:8765",
      "172.31.255.254:8765" to "http://172.31.255.254:8765",
      "192.168.0.1" to "http://192.168.0.1",
      "http://192.168.1.100:8765/api/v1/command" to "http://192.168.1.100:8765",
      "100.64.0.0:8765" to "http://100.64.0.0:8765",
      "100.64.0.1:8765" to "http://100.64.0.1:8765",
      "100.100.100.100:8765" to "http://100.100.100.100:8765",
      "100.127.255.254:8765" to "http://100.127.255.254:8765",
      "http://[::1]:8765" to "http://[::1]:8765",
      "http://[fd7a:115c:a1e0::1]:8765" to "http://[fd7a:115c:a1e0::1]:8765",
      "http://[fe80::1]:8765" to "http://[fe80::1]:8765",
      "http://[::ffff:192.168.1.10]:8765" to "http://[::ffff:192.168.1.10]:8765",
    )
    for ((input, expected) in cases) {
      val result = PcAddressValidator.validateBaseUrl(input)
      assertTrue("Expected allowed for '$input', got ${result.exceptionOrNull()}", result.isSuccess)
      assertEquals(expected, result.getOrNull())
    }
  }

  @Test
  fun disallowedHttpAddresses_areRejected() {
    val rejected = listOf(
      "",
      "   ",
      "8.8.8.8",
      "http://8.8.8.8:8765",
      "http://1.1.1.1",
      "http://93.184.216.34:8000",
      // Tailscale 100.64.0.0/10 boundaries
      "http://100.63.255.255:8765",
      "http://100.128.0.0:8765",
      // RFC1918 172.16.0.0/12 and 192.168.0.0/16 boundaries
      "http://172.15.255.255:8765",
      "http://172.32.0.0:8765",
      "http://192.169.0.1:8765",
      "http://11.0.0.1:8765",
      // Link-local metadata & IPv4-mapped public
      "http://169.254.169.254",
      "http://169.254.1.1:8765",
      "http://[::ffff:8.8.8.8]:8765",
      // Public IPv6 & public domains
      "http://[2001:4860:4860::8888]:8765",
      "http://example.com",
      "example.com:8765",
      "http://my-pc.ts.net:8765",
      // Leading-zero octal IPv4 ambiguity
      "http://010.0.0.1:8765",
      // Userinfo, query, fragment, extra path
      "http://user:pass@192.168.1.10:8765",
      "http://192.168.1.10:8765?token=abc",
      "http://192.168.1.10:8765#frag",
      "http://192.168.1.10:8765/unexpected",
      // Invalid ports & schemes & whitespace
      "http://192.168.1.10:0",
      "http://192.168.1.10:65536",
      "http://192.168.1.10:abc",
      "http://192.168.1.10:",
      "ftp://192.168.1.10:8765",
      "file:///etc/passwd",
      "http://192.168.1.10 :8765",
    )
    for (input in rejected) {
      val result = PcAddressValidator.validateBaseUrl(input)
      assertTrue("Expected rejection for '$input', got ${result.getOrNull()}", result.isFailure)
    }
  }

  @Test
  fun httpsAddresses_allowedForValidHosts() {
    assertEquals(
      "https://my-pc.ts.net:8443",
      PcAddressValidator.validateBaseUrl("https://my-pc.ts.net:8443/").getOrNull(),
    )
    assertEquals(
      "https://api.example.com",
      PcAddressValidator.validateBaseUrl("https://api.example.com/api/v1/command").getOrNull(),
    )
    assertTrue(PcAddressValidator.validateBaseUrl("https://user@example.com").isFailure)
  }

  @Test
  fun networkClient_rejectsDisallowedHttpBeforeConnecting() {
    runBlocking {
      val client = LlmNetworkClient()
      val pingResult = client.testPcConnection("http://8.8.8.8:8765", "secret-token")
      assertTrue(pingResult.isFailure)
      assertTrue(pingResult.exceptionOrNull()?.message.orEmpty().contains("Tailscale"))

      val streamFailure = runCatching {
        client.sendPcCommandStream("http://100.128.0.1:8765", "привет", "secret-token").toList()
      }
      assertTrue(streamFailure.isFailure)
      assertTrue(streamFailure.exceptionOrNull()?.message.orEmpty().contains("Tailscale"))
    }
  }

  @Test
  fun networkClient_parsesHealthAndSseAndScrubsToken() {
    val health = LlmNetworkClient.parsePcHealthInfo(
      httpCode = 200,
      rawBody = """{"agent_version":"1.0.9","protocol_version":"1.1"}""",
    )
    assertTrue(health.reachable)
    assertTrue(health.supportsWhitelist)
    assertEquals("1.0.9", health.agentVersion)
    assertEquals("1.1", health.protocolVersion)

    val oldHealth = LlmNetworkClient.parsePcHealthInfo(
      httpCode = 200,
      rawBody = """{"version":"1.0.5"}""",
    )
    assertFalse(oldHealth.supportsWhitelist)

    val sse = """
      data: {"choices":[{"delta":{"content":"Привет, "}}]}
      data: {"delta":"мир!"}
      data: [DONE]
    """.trimIndent()
    assertEquals("Привет, мир!", LlmNetworkClient.extractSseText(sse))

    val parsed = LlmNetworkClient.parsePcAgentStructured("""{"reply_text":"Ответ от ПК","model":"qwen-27b"}""")
    assertEquals("Ответ от ПК", parsed.text)
    assertEquals("PC AGENT • 27B", parsed.badge)

    val scrubbed = LlmNetworkClient.scrubSecret("bad token super_secret_123", "super_secret_123")
    assertFalse(scrubbed.contains("super_secret_123"))
    assertTrue(scrubbed.contains("[REDACTED]"))
  }

  @Test
  fun viewModel_defaultsToPhone_rejectsBadPcHostWithoutSwitching_andNeverLogsTokenInReport() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vm = BenchmarkViewModel(app)
    assertEquals(ChatTarget.PHONE, vm.uiState.value.chatTarget)

    val testToken = "sk-test-secret-do-not-leak-98765"
    vm.selectChatTarget(ChatTarget.PC)
    vm.updatePcTokenDraft(testToken)
    vm.updatePcHost("http://8.8.8.8:8765")
    vm.testPcConnection()

    val stateAfterCheck = vm.uiState.value
    assertEquals(ChatTarget.PC, stateAfterCheck.chatTarget)
    assertFalse(stateAfterCheck.pcState.isReachable)
    assertTrue(stateAfterCheck.pcState.errorMessage.orEmpty().contains("Tailscale"))

    val report = vm.buildDiagnosticReport()
    assertFalse("Token must never appear in diagnostic report", report.contains(testToken))
  }

  @Test
  fun manifest_hasNoTermuxCameraOrManageExternalStorage() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val info = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
    val perms = info.requestedPermissions?.toSet().orEmpty()
    assertFalse(perms.contains("com.termux.permission.RUN_COMMAND"))
    assertFalse(perms.contains("android.permission.CAMERA"))
    assertFalse(perms.contains("android.permission.MANAGE_EXTERNAL_STORAGE"))
  }

  @Test
  fun pcMode_sendsOnlyRawUserTextEvenWhenMemoryIsNonEmpty() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val dbFile = app.getDatabasePath(MemoryDatabaseHelper.DB_NAME)
    if (dbFile.exists()) dbFile.delete()

    val db = MemoryDatabaseHelper(app)
    try {
      db.upsertEntry(
        MemoryEntry(
          id = "mem_secret_ctx",
          title = "проект альфа",
          content = "секретный контекст памяти проект альфа для проверки RAG",
          source = "note",
          timestamp = System.currentTimeMillis(),
          updatedAt = System.currentTimeMillis(),
          status = MemoryEntry.STATUS_VERIFIED,
        ),
      )
    } finally {
      db.close()
    }

    val vm = BenchmarkViewModel(app)
    var capturedCommand: String? = null
    vm.setPcCommandSenderForTest { _, command, _, _ ->
      capturedCommand = command
      flow { emit(PcCommandResponse(text = "ok", badge = "PC AGENT", isStdout = false)) }
    }

    vm.selectChatTarget(ChatTarget.PC)
    vm.updatePcHost("http://192.168.1.100:8765")
    vm.updatePrompt("проект альфа")
    vm.sendPrompt()

    // Cleared immediately upon accepted send and recorded as lastSentPrompt.
    assertEquals("", vm.uiState.value.promptText)
    assertEquals("проект альфа", vm.uiState.value.lastSentPrompt)

    val deadline = System.currentTimeMillis() + 3_000L
    while (System.currentTimeMillis() < deadline && capturedCommand == null) {
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      Thread.sleep(20L)
    }

    assertEquals("проект альфа", capturedCommand)
    assertEquals(0, vm.uiState.value.lastRagChunkCount)
  }

  @Test
  fun pcMode_rejectsCommandsLongerThan80CharsAndDoesNotSend() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vm = BenchmarkViewModel(app)
    var sendCalled = false
    vm.setPcCommandSenderForTest { _, _, _, _ ->
      sendCalled = true
      flow { emit(PcCommandResponse(text = "ok", badge = "PC AGENT", isStdout = false)) }
    }

    val tooLong = "а".repeat(81)
    vm.selectChatTarget(ChatTarget.PC)
    vm.updatePcHost("http://192.168.1.100:8765")
    vm.updatePrompt(tooLong)
    vm.sendPrompt()

    assertFalse(sendCalled)
    assertEquals(tooLong, vm.uiState.value.promptText)
    assertEquals(LlmNetworkClient.ERROR_PC_COMMAND_TOO_LONG, vm.uiState.value.lastErrorText)
    assertEquals(LlmNetworkClient.ERROR_PC_COMMAND_TOO_LONG, vm.uiState.value.transientMessage)

    runBlocking {
      val directErr = runCatching {
        LlmNetworkClient().sendPcCommandStream("http://192.168.1.100:8765", tooLong, "").toList()
      }
      assertTrue(directErr.isFailure)
      assertEquals(LlmNetworkClient.ERROR_PC_COMMAND_TOO_LONG, directErr.exceptionOrNull()?.message)
    }
  }

  @Test
  fun pcMode_restoresPromptOnErrorOnlyWhenUserDidNotTypeNewText() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vm = BenchmarkViewModel(app)
    val firstErrorGate = kotlinx.coroutines.CompletableDeferred<Unit>()
    vm.setPcCommandSenderForTest { _, _, _, _ ->
      flow {
        firstErrorGate.await()
        throw IllegalStateException("нет связи с ПК")
      }
    }

    vm.selectChatTarget(ChatTarget.PC)
    vm.updatePcHost("http://192.168.1.100:8765")
    vm.updatePrompt("статус сервера")
    vm.sendPrompt()
    assertEquals("", vm.uiState.value.promptText)
    assertEquals("статус сервера", vm.uiState.value.lastSentPrompt)

    firstErrorGate.complete(Unit)
    val deadline1 = System.currentTimeMillis() + 3_000L
    while (System.currentTimeMillis() < deadline1 && vm.uiState.value.promptText.isEmpty()) {
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      Thread.sleep(20L)
    }
    assertEquals("статус сервера", vm.uiState.value.promptText)

    // If user starts typing a new prompt before error arrives, do not overwrite it.
    vm.updatePrompt("новый вопрос")
    val blocker = kotlinx.coroutines.CompletableDeferred<Unit>()
    vm.setPcCommandSenderForTest { _, _, _, _ ->
      flow {
        blocker.await()
        throw IllegalStateException("сеть недоступна")
      }
    }
    vm.sendPrompt()
    assertEquals("", vm.uiState.value.promptText)
    vm.updatePrompt("следующий черновик")
    blocker.complete(Unit)

    val deadline2 = System.currentTimeMillis() + 3_000L
    while (System.currentTimeMillis() < deadline2 && vm.uiState.value.pcState.isStreaming) {
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      Thread.sleep(20L)
    }
    assertEquals("следующий черновик", vm.uiState.value.promptText)
  }
}
