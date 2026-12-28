package com.example.network

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

data class PcCommandResponse(
  val text: String,
  val badge: String = "PC AGENT",
  val isStdout: Boolean = false,
)

data class PcHealthInfo(
  val reachable: Boolean,
  val httpCode: Int,
  val agentVersion: String? = null,
  val protocolVersion: String? = null,
  val supportsWhitelist: Boolean = false,
)

/**
 * Network client for Stage 2 Part 5a (PC Agent health check + streaming chat ONLY).
 *
 * Termux, file upload, vision, and memory sync are intentionally excluded.
 * Every outbound request validates the target URL with [PcAddressValidator] before execution,
 * disables redirects so Bearer tokens cannot be forwarded to untrusted hosts, and never logs tokens.
 */
class LlmNetworkClient {

  private val pcStreamClient: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(12, TimeUnit.SECONDS)
    .readTimeout(60, TimeUnit.SECONDS)
    .writeTimeout(30, TimeUnit.SECONDS)
    .followRedirects(false)
    .followSslRedirects(false)
    .build()

  private val pingClient: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(5, TimeUnit.SECONDS)
    .readTimeout(10, TimeUnit.SECONDS)
    .followRedirects(false)
    .followSslRedirects(false)
    .build()

  private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

  @Volatile
  private var activeStreamCall: Call? = null

  fun cancelActiveStream() {
    activeStreamCall?.cancel()
    activeStreamCall = null
  }

  /**
   * Streams text deltas from PC Agent `POST /api/v1/command` using SSE (`text/event-stream`),
   * falling back cleanly to a single structured JSON response if the server ignores streaming.
   */
  fun sendPcCommandStream(
    pcHost: String,
    command: String,
    authToken: String,
    extraArgs: JSONObject? = null,
  ): Flow<PcCommandResponse> = flow {
    val baseUrl = PcAddressValidator.validateBaseUrl(pcHost).getOrThrow()
    val url = "$baseUrl/api/v1/command"
    val cleanToken = authToken.trim()
    val is27bOffload = extraArgs?.optString("route") == "offload_27b" ||
      extraArgs?.optString("model_hint")?.contains("27b", ignoreCase = true) == true
    val defaultBadge = if (is27bOffload) "PC AGENT • 27B" else "PC AGENT"

    val payload = JSONObject().apply {
      put("command", command)
      put("args", extraArgs ?: JSONObject())
      put("stream", true)
    }

    val builder = Request.Builder()
      .url(url)
      .post(payload.toString().toRequestBody(jsonMediaType))
      .header("Accept", "text/event-stream, application/json")
    if (cleanToken.isNotEmpty()) {
      builder.header("Authorization", "Bearer $cleanToken")
    }

    val call = pcStreamClient.newCall(builder.build())
    activeStreamCall = call
    try {
      call.execute().use { response ->
        if (response.isRedirect) {
          throw IllegalStateException("PC Agent вернул перенаправление (HTTP ${response.code}). Перенаправления отключены для защиты токена.")
        }
        if (!response.isSuccessful) {
          val bodyString = response.body?.string().orEmpty()
          val errMsg = scrubSecret(
            extractErrorMessage(bodyString) ?: "HTTP ${response.code} ${response.message}",
            cleanToken,
          )
          throw IllegalStateException("Ошибка PC Agent: $errMsg")
        }
        val contentType = response.header("Content-Type").orEmpty()
        val body = response.body ?: throw IllegalStateException("Пустой ответ от PC Agent")
        if (contentType.contains("text/event-stream", ignoreCase = true)) {
          body.charStream().buffered().useLines { lines ->
            for (rawLine in lines) {
              val line = rawLine.trim()
              if (!line.startsWith("data:")) continue
              val data = line.removePrefix("data:").trim()
              if (data == "[DONE]" || data.isEmpty()) break
              val delta = parseSseDeltaOrText(data)
              if (!delta.isNullOrEmpty()) {
                emit(PcCommandResponse(text = delta, badge = defaultBadge, isStdout = false))
              }
            }
          }
        } else {
          val raw = body.string()
          if (raw.trimStart().startsWith("data:")) {
            val collected = extractSseText(raw)
            if (collected.isNotEmpty()) {
              emit(PcCommandResponse(text = collected, badge = defaultBadge, isStdout = false))
            } else {
              emit(PcCommandResponse(text = "(пустой SSE-ответ от PC Agent)", badge = defaultBadge))
            }
          } else {
            emit(parsePcAgentStructured(raw, is27bOffload = is27bOffload))
          }
        }
      }
    } finally {
      if (activeStreamCall === call) {
        activeStreamCall = null
      }
    }
  }.flowOn(Dispatchers.IO)

  suspend fun testPcConnection(
    pcHost: String,
    authToken: String,
  ): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
      val baseUrl = PcAddressValidator.validateBaseUrl(pcHost).getOrThrow()
      val cleanToken = authToken.trim()
      val checkUrl = "$baseUrl/health"

      val builder = Request.Builder().url(checkUrl).get()
      if (cleanToken.isNotEmpty()) {
        builder.header("Authorization", "Bearer $cleanToken")
      }

      pingClient.newCall(builder.build()).execute().use { response ->
        if (response.isRedirect) {
          throw IllegalStateException("Перенаправление (HTTP ${response.code}) заблокировано для защиты токена.")
        }
        val body = response.body?.string().orEmpty()
        if (response.isSuccessful) {
          val info = parsePcHealthInfo(response.code, body)
          val verLabel = info.agentVersion?.let { "v$it" } ?: "версия не указана"
          val protoLabel = info.protocolVersion?.let { " (proto $it)" }.orEmpty()
          val wlNote = if (!info.supportsWhitelist) {
            " • WARN: устаревший PC Agent (нет защиты whitelist)"
          } else {
            " • whitelist OK"
          }
          "HTTP ${response.code} • $verLabel$protoLabel$wlNote"
        } else {
          val detail = scrubSecret(extractErrorMessage(body).orEmpty(), cleanToken)
          val suffix = if (detail.isNotBlank()) " • $detail" else ""
          throw IllegalStateException("HTTP ${response.code}$suffix")
        }
      }
    }
  }

  suspend fun probePcHealthInfo(
    pcHost: String,
    authToken: String,
  ): Result<PcHealthInfo> = withContext(Dispatchers.IO) {
    runCatching {
      val baseUrl = PcAddressValidator.validateBaseUrl(pcHost).getOrThrow()
      val cleanToken = authToken.trim()
      val builder = Request.Builder().url("$baseUrl/health").get()
      if (cleanToken.isNotEmpty()) {
        builder.header("Authorization", "Bearer $cleanToken")
      }
      pingClient.newCall(builder.build()).execute().use { response ->
        if (response.isRedirect) {
          throw IllegalStateException("Перенаправление (HTTP ${response.code}) заблокировано для защиты токена.")
        }
        val body = response.body?.string().orEmpty()
        if (!response.isSuccessful) {
          throw IllegalStateException("HTTP ${response.code}")
        }
        parsePcHealthInfo(response.code, body)
      }
    }
  }

  companion object {
    const val MIN_PC_AGENT_VERSION = "1.0.8"

    fun buildPcCommandUrl(pcHost: String): Result<String> =
      PcAddressValidator.validateBaseUrl(pcHost).map { "$it/api/v1/command" }

    internal fun scrubSecret(message: String, secret: String): String {
      if (secret.isEmpty() || message.isEmpty()) return message
      return message.replace(secret, "[REDACTED]")
    }

    fun extractSseText(rawSse: String): String = buildString {
      for (rawLine in rawSse.lineSequence()) {
        val line = rawLine.trim()
        if (!line.startsWith("data:")) continue
        val data = line.removePrefix("data:").trim()
        if (data == "[DONE]" || data.isEmpty()) break
        parseSseDeltaOrText(data)?.let { append(it) }
      }
    }.trim()

    fun parseSseDeltaOrText(data: String): String? = runCatching {
      val obj = JSONObject(data)
      obj.optJSONArray("choices")
        ?.optJSONObject(0)
        ?.optJSONObject("delta")
        ?.optString("content", "")
        ?.takeIf { it.isNotEmpty() }
        ?: obj.optString("reply_text", "").takeIf { it.isNotEmpty() }
        ?: obj.optString("delta", "").takeIf { it.isNotEmpty() }
        ?: obj.optString("token", "").takeIf { it.isNotEmpty() }
        ?: obj.optString("stdout", "").takeIf { it.isNotEmpty() }
    }.getOrElse { data }

    fun extractErrorMessage(raw: String): String? {
      if (raw.isBlank()) return null
      return runCatching {
        val root = JSONObject(raw)
        val errorObj = root.optJSONObject("error")
        errorObj?.optString("message")?.takeIf { it.isNotBlank() }
          ?: root.optString("detail").takeIf { it.isNotBlank() }
          ?: root.optString("message").takeIf { it.isNotBlank() }
          ?: root.optString("error").takeIf { it.isNotBlank() }
      }.getOrNull() ?: raw.take(300)
    }

    fun parsePcAgentStructured(
      raw: String,
      is27bOffload: Boolean = false,
    ): PcCommandResponse {
      val defaultBadge = if (is27bOffload) "PC AGENT • 27B" else "PC AGENT"
      if (raw.isBlank()) return PcCommandResponse("(пустой ответ от PC Agent)", badge = defaultBadge)
      return runCatching {
        val root = JSONObject(raw)
        val modelHint = root.optString("model") + " " + root.optString("route")
        val resolvedBadge = if (is27bOffload || modelHint.contains("27b", ignoreCase = true)) {
          "PC AGENT • 27B"
        } else {
          "PC AGENT"
        }

        val replyText = root.optString("reply_text").ifBlank { root.optString("reply") }
        if (replyText.isNotBlank()) {
          return@runCatching PcCommandResponse(
            text = replyText.trim(),
            badge = resolvedBadge,
            isStdout = false,
          )
        }

        val stdout = root.optString("stdout")
        val stderr = root.optString("stderr")
        if (stdout.isNotBlank() || stderr.isNotBlank()) {
          val combined = buildString {
            if (stdout.isNotBlank()) append(stdout.trim())
            if (stderr.isNotBlank()) {
              if (isNotEmpty()) append("\n")
              append("[stderr] ").append(stderr.trim())
            }
          }
          return@runCatching PcCommandResponse(
            text = combined,
            badge = "PC STDOUT",
            isStdout = true,
          )
        }

        for (key in listOf("output", "result", "response", "message", "data", "status")) {
          val value = root.optString(key)
          if (value.isNotBlank()) {
            return@runCatching PcCommandResponse(
              text = value.trim(),
              badge = resolvedBadge,
              isStdout = false,
            )
          }
        }
        PcCommandResponse(root.toString(2), badge = resolvedBadge, isStdout = false)
      }.getOrElse {
        PcCommandResponse(raw.trim(), badge = defaultBadge, isStdout = false)
      }
    }

    fun parsePcHealthInfo(httpCode: Int, rawBody: String): PcHealthInfo {
      val reachable = httpCode in 200..299
      if (rawBody.isBlank()) {
        return PcHealthInfo(reachable = reachable, httpCode = httpCode, supportsWhitelist = false)
      }
      return runCatching {
        val root = JSONObject(rawBody)
        val agentVer = root.optString("agent_version")
          .ifBlank { root.optString("version") }
          .takeIf { it.isNotBlank() }
        val protoVer = root.optString("protocol_version")
          .ifBlank { root.optString("protocol") }
          .takeIf { it.isNotBlank() }
        val whitelistOk = agentVer != null && compareSemVer(agentVer, MIN_PC_AGENT_VERSION) >= 0
        PcHealthInfo(
          reachable = reachable,
          httpCode = httpCode,
          agentVersion = agentVer,
          protocolVersion = protoVer,
          supportsWhitelist = whitelistOk,
        )
      }.getOrElse {
        PcHealthInfo(reachable = reachable, httpCode = httpCode, supportsWhitelist = false)
      }
    }

    fun compareSemVer(a: String, b: String): Int {
      val pa = a.trim().removePrefix("v").removePrefix("V")
        .substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
      val pb = b.trim().removePrefix("v").removePrefix("V")
        .substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
      val maxLen = maxOf(pa.size, pb.size)
      for (i in 0 until maxLen) {
        val av = pa.getOrElse(i) { 0 }
        val bv = pb.getOrElse(i) { 0 }
        if (av != bv) return av.compareTo(bv)
      }
      return 0
    }
  }
}
