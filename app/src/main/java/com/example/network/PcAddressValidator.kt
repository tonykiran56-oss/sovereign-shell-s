package com.example.network

import java.net.URI
import java.util.Locale

/**
 * Pure-Kotlin URL guard for PC Agent connections.
 *
 * Cleartext `http://` is allowed ONLY for loopback, private LAN (RFC1918),
 * Tailscale CGNAT (`100.64.0.0/10`), and IPv6 loopback/ULA/link-local addresses.
 * All other `http://` targets (public IPs, public hostnames, link-local metadata
 * `169.254.0.0/16`, invalid ports, embedded credentials) are rejected explicitly.
 *
 * No DNS lookups are performed, keeping checks deterministic, offline-safe,
 * and free of DNS-rebinding ambiguity.
 */
object PcAddressValidator {

  private const val COMMAND_SUFFIX = "/api/v1/command"

  fun validateBaseUrl(rawHost: String): Result<String> {
    val trimmed = rawHost.trim()
    if (trimmed.isEmpty()) {
      return Result.failure(IllegalArgumentException("Укажите адрес PC Agent (например, 192.168.1.100:8765 или 100.x.y.z:8765)."))
    }
    if (trimmed.any { it.isWhitespace() || it.code < 0x20 }) {
      return Result.failure(IllegalArgumentException("Адрес PC Agent содержит недопустимые пробелы или управляющие символы."))
    }

    val withScheme = when {
      trimmed.contains("://") -> trimmed
      else -> "http://$trimmed"
    }

    val uri = runCatching { URI(withScheme) }.getOrElse {
      return Result.failure(IllegalArgumentException("Некорректный формат адреса PC Agent."))
    }

    val scheme = uri.scheme?.lowercase(Locale.ROOT)
      ?: return Result.failure(IllegalArgumentException("Не указана схема адреса (http или https)."))

    if (scheme != "http" && scheme != "https") {
      return Result.failure(IllegalArgumentException("Поддерживаются только http:// и https:// (получено: $scheme://)."))
    }

    if (!uri.rawUserInfo.isNullOrEmpty()) {
      return Result.failure(IllegalArgumentException("Учётные данные в адресе (user@host) запрещены. Используйте поле токена."))
    }

    if (!uri.rawQuery.isNullOrEmpty() || !uri.rawFragment.isNullOrEmpty()) {
      return Result.failure(IllegalArgumentException("Параметры запроса (?...) и фрагменты (#...) в адресе PC Agent не поддерживаются."))
    }

    val rawHostPart = uri.host
    if (rawHostPart.isNullOrBlank()) {
      return Result.failure(IllegalArgumentException("Не удалось определить хост в адресе PC Agent."))
    }

    // Reject explicit port overflow/zero (URI sets -1 when omitted, or throws on non-numeric).
    val authority = uri.rawAuthority.orEmpty()
    val port = uri.port
    if (port == 0 || port > 65535 || port < -1) {
      return Result.failure(IllegalArgumentException("Некорректный порт в адресе PC Agent (допустимо 1..65535)."))
    }
    if (hasExplicitInvalidPort(authority)) {
      return Result.failure(IllegalArgumentException("Некорректный порт в адресе PC Agent (допустимо 1..65535)."))
    }

    val normalizedHost = rawHostPart.removePrefix("[").removeSuffix("]").lowercase(Locale.ROOT)
    val rawPath = uri.rawPath.orEmpty().trimEnd('/')
    if (rawPath.isNotEmpty() && !rawPath.equals(COMMAND_SUFFIX, ignoreCase = true)) {
      return Result.failure(IllegalArgumentException("Укажите базовый адрес PC Agent без лишнего пути (например, 192.168.1.100:8765)."))
    }

    if (scheme == "http" && !isAllowedHttpHost(normalizedHost)) {
      return Result.failure(
        IllegalArgumentException(
          "HTTP разрешён только для локальной сети (10.0.0.0/8, 172.16.0.0/12, 192.168.0.0/16, 127.0.0.0/8, localhost, ::1, fc00::/7, fe80::/10) и Tailscale (100.64.0.0/10). Для «$normalizedHost» используйте HTTPS.",
        ),
      )
    }

    val hostForUrl = if (normalizedHost.contains(':') && !rawHostPart.startsWith("[")) {
      "[$normalizedHost]"
    } else if (rawHostPart.startsWith("[")) {
      "[$normalizedHost]"
    } else {
      normalizedHost
    }
    val portSuffix = if (port > 0) ":$port" else ""
    return Result.success("$scheme://$hostForUrl$portSuffix")
  }

  /**
   * Returns `true` iff [host] (without scheme, brackets, or port) is permitted over cleartext HTTP.
   */
  fun isAllowedHttpHost(host: String): Boolean {
    val clean = host.trim().removePrefix("[").removeSuffix("]").lowercase(Locale.ROOT)
    if (clean.isEmpty()) return false
    if (clean == "localhost") return true

    val ipv4 = parseIpv4(clean)
    if (ipv4 != null) {
      return isAllowedIpv4ForHttp(ipv4)
    }

    val ipv6 = parseIpv6FirstHextetAndLoopback(clean)
    if (ipv6 != null) {
      return ipv6.isLoopback || isAllowedIpv6PrefixForHttp(ipv6.firstHextet)
    }

    return false
  }

  private fun hasExplicitInvalidPort(authority: String): Boolean {
    val colonIdx = if (authority.startsWith("[")) {
      val closeIdx = authority.indexOf(']')
      if (closeIdx < 0) return true
      val after = authority.substring(closeIdx + 1)
      if (after.isEmpty()) return false
      if (!after.startsWith(":")) return true
      closeIdx + 1
    } else {
      authority.indexOf(':')
    }
    if (colonIdx < 0) return false
    val portStr = authority.substring(colonIdx + 1)
    if (portStr.isEmpty()) return true
    val value = portStr.toIntOrNull() ?: return true
    return value !in 1..65535
  }

  private fun parseIpv4(host: String): IntArray? {
    val parts = host.split('.')
    if (parts.size != 4) return null
    val octets = IntArray(4)
    for (i in 0..3) {
      val p = parts[i]
      if (p.isEmpty() || p.length > 3 || !p.all { it.isDigit() }) return null
      // Reject leading zeros (e.g. "010") to prevent octal ambiguity across HTTP stacks.
      if (p.length > 1 && p.startsWith("0")) return null
      val value = p.toIntOrNull() ?: return null
      if (value !in 0..255) return null
      octets[i] = value
    }
    return octets
  }

  private fun isAllowedIpv4ForHttp(o: IntArray): Boolean {
    val a = o[0]
    val b = o[1]
    return when {
      // Loopback 127.0.0.0/8
      a == 127 -> true
      // RFC1918 Private LAN: 10.0.0.0/8
      a == 10 -> true
      // RFC1918 Private LAN: 172.16.0.0/12 (172.16.0.0 - 172.31.255.255)
      a == 172 && b in 16..31 -> true
      // RFC1918 Private LAN: 192.168.0.0/16
      a == 192 && b == 168 -> true
      // Tailscale CGNAT: 100.64.0.0/10 (100.64.0.0 - 100.127.255.255)
      a == 100 && b in 64..127 -> true
      else -> false
    }
  }

  private data class ParsedIpv6Info(val firstHextet: Int, val isLoopback: Boolean)

  private fun parseIpv6FirstHextetAndLoopback(raw: String): ParsedIpv6Info? {
    // Strip optional zone id (e.g. fe80::1%wlan0) for prefix inspection.
    val addr = raw.substringBefore('%')
    if (!addr.contains(':')) return null
    val doubleColonCount = addr.split("::").size - 1
    if (doubleColonCount > 1) return null

    // Handle IPv4-mapped IPv6 addresses like ::ffff:192.168.1.10 safely by rejecting unless loopback/ULA/link-local.
    if (addr.contains('.')) {
      val mapped = addr.lowercase(Locale.ROOT)
      if (mapped.startsWith("::ffff:")) {
        val ipv4Tail = parseIpv4(mapped.removePrefix("::ffff:")) ?: return null
        return if (isAllowedIpv4ForHttp(ipv4Tail)) {
          // Treat allowed mapped IPv4 as ULA-permitted via sentinel loopback=true check.
          ParsedIpv6Info(firstHextet = 0, isLoopback = true)
        } else {
          ParsedIpv6Info(firstHextet = 0, isLoopback = false)
        }
      }
      return null
    }

    val hextets: List<Int> = if (doubleColonCount == 1) {
      val sides = addr.split("::")
      val left = if (sides[0].isEmpty()) emptyList() else sides[0].split(':')
      val right = if (sides[1].isEmpty()) emptyList() else sides[1].split(':')
      if (left.size + right.size >= 8) return null
      val leftNums = left.map { parseHextet(it) ?: return null }
      val rightNums = right.map { parseHextet(it) ?: return null }
      val zeros = List(8 - leftNums.size - rightNums.size) { 0 }
      leftNums + zeros + rightNums
    } else {
      val parts = addr.split(':')
      if (parts.size != 8) return null
      parts.map { parseHextet(it) ?: return null }
    }

    val isLoopback = hextets.subList(0, 7).all { it == 0 } && hextets[7] == 1
    return ParsedIpv6Info(firstHextet = hextets[0], isLoopback = isLoopback)
  }

  private fun parseHextet(part: String): Int? {
    if (part.isEmpty() || part.length > 4) return null
    return part.toIntOrNull(16)?.takeIf { it in 0..0xFFFF }
  }

  private fun isAllowedIpv6PrefixForHttp(firstHextet: Int): Boolean {
    // ULA fc00::/7 => 0xFC00..0xFDFF
    val isUla = (firstHextet and 0xFE00) == 0xFC00
    // Link-local fe80::/10 => 0xFE80..0xFEBF
    val isLinkLocal = (firstHextet and 0xFFC0) == 0xFE80
    return isUla || isLinkLocal
  }
}
