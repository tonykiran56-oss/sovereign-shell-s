package com.example

import com.example.data.Sha256Calculator
import com.example.model.BenchmarkMetrics
import com.example.model.BenchmarkReportFormatter
import com.example.model.ByteFormatter
import com.example.model.ComputeBackend
import com.example.model.DeviceInfo
import com.example.model.LocalModelInfo
import com.example.model.ModelSpec
import com.example.model.ModelVerificationStatus
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BenchmarkUnitTest {

  @Test
  fun gemmaSpecMatchesReferenceConstants() {
    val spec = ModelSpec.GEMMA_4_E2B_IT
    assertEquals("Gemma 4 E2B IT", spec.displayName)
    assertEquals("gemma-4-E2B-it.litertlm", spec.fileName)
    assertEquals(2_588_147_712L, spec.expectedSizeBytes)
    assertEquals("181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c", spec.expectedSha256)
    assertEquals("Apache-2.0", spec.license)
  }

  @Test
  fun sha256CalculatorMatchesKnownDigest() {
    val digest = Sha256Calculator.computeBytesSha256("abc".toByteArray(Charsets.UTF_8))
    assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", digest)
  }

  @Test
  fun sha256CalculatorMatchesKnownFileDigest() {
    val tempFile = File.createTempFile("sha_test", ".bin")
    try {
      tempFile.writeBytes("Sovereign Shell S".toByteArray(Charsets.UTF_8))
      val fileHash = Sha256Calculator.computeFileSha256(tempFile)
      val memHash = Sha256Calculator.computeBytesSha256("Sovereign Shell S".toByteArray(Charsets.UTF_8))
      assertEquals(memHash, fileHash)
    } finally {
      tempFile.delete()
    }
  }

  @Test
  fun byteFormatterFormatsExpectedUnits() {
    assertEquals("0 Б", ByteFormatter.formatBytes(0))
    assertEquals("512 Б", ByteFormatter.formatBytes(512))
    assertEquals("1 КБ", ByteFormatter.formatBytes(1024))
    assertEquals("1.0 МБ", ByteFormatter.formatBytes(1024L * 1024L))
    assertEquals("2.41 ГБ", ByteFormatter.formatBytes(2_588_147_712L))
    assertEquals("420 мс", ByteFormatter.formatDurationMs(420))
    assertEquals("1.50 с", ByteFormatter.formatDurationMs(1500))
    assertEquals("—", ByteFormatter.formatDurationMs(null))
  }

  @Test
  fun reportFormatterIncludesAllRequiredDiagnosticFields() {
    val report = BenchmarkReportFormatter.buildReport(
      deviceInfo = DeviceInfo(
        manufacturer = "TestBrand",
        model = "TestModel",
        androidRelease = "15",
        sdkInt = 35,
        supportedAbis = "arm64-v8a",
        appVersion = "1.0.0 (1)",
      ),
      modelInfo = LocalModelInfo(
        fileName = "gemma-4-E2B-it.litertlm",
        sizeBytes = 2_588_147_712L,
        sha256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c",
        verificationStatus = ModelVerificationStatus.VERIFIED,
      ),
      requestedBackend = ComputeBackend.GPU,
      metrics = BenchmarkMetrics(
        engineLoadMs = 1234L,
        timeToFirstTokenMs = 250L,
        totalGenerationMs = 3400L,
        promptCharCount = 412,
        responseCharCount = 128,
        actualBackend = "GPU",
        wasStoppedByUser = false,
        ttsVoiceName = "ru-ru-x-ruf-local",
        ttsRequiresNetwork = false,
        ttsTimeToFirstAudioMs = 310L,
      ),
      errorText = "OpenCL init error",
    )

    assertTrue(report.contains("TestBrand TestModel"))
    assertTrue(report.contains("Android: 15 (API 35)"))
    assertTrue(report.contains("Фактический бэкенд: GPU"))
    assertTrue(report.contains("Загрузка движка: 1234 мс"))
    assertTrue(report.contains("Время до первого фрагмента: 250 мс"))
    assertTrue(report.contains("Общее время ответа: 3400 мс"))
    assertTrue(report.contains("Длина всего запроса: 412 симв."))
    assertTrue(report.contains("Символов ответа: 128"))
    assertTrue(report.contains("Голос TTS: ru-ru-x-ruf-local"))
    assertTrue(report.contains("Сеть для голоса TTS: нет"))
    assertTrue(report.contains("Время до первого звука TTS: 310 мс"))
    assertTrue(report.contains("OpenCL init error"))
  }
}
