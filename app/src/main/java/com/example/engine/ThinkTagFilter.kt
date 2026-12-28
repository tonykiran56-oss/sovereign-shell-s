package com.example.engine

/**
 * Streaming filter that strips inline reasoning blocks (`<think>...</think>` and
 * `<|channel>thought...<channel|>`) across chunk boundaries so reasoning text
 * never mixes into the visible answer or TTS output.
 */
class ThinkTagFilter {
  private val pending = StringBuilder()
  private var activeCloseTag: String? = null
  private var trimLeadingWhitespace = false
  private var hasEmittedAnswer = false

  fun process(chunk: String): String {
    if (chunk.isEmpty()) return ""
    pending.append(chunk)
    val output = StringBuilder()

    while (pending.isNotEmpty()) {
      val closeTag = activeCloseTag
      if (closeTag != null) {
        val closeIdx = indexOfIgnoreCase(pending, closeTag)
        if (closeIdx >= 0) {
          pending.delete(0, closeIdx + closeTag.length)
          activeCloseTag = null
          if (!hasEmittedAnswer) {
            trimLeadingWhitespace = true
          }
          continue
        }
        // Keep only a possible partial closing tag suffix.
        val keep = longestSuffixMatchingPrefix(pending, closeTag)
        pending.delete(0, (pending.length - keep).coerceAtLeast(0))
        break
      }

      if (trimLeadingWhitespace) {
        var idx = 0
        while (idx < pending.length && pending[idx].isWhitespace()) {
          idx++
        }
        if (idx > 0) {
          pending.delete(0, idx)
        }
        if (pending.isEmpty()) break
        trimLeadingWhitespace = false
      }

      val earliestOpen = findEarliestOpenTag(pending)
      if (earliestOpen != null) {
        if (earliestOpen.index > 0) {
          appendAnswer(output, pending.substring(0, earliestOpen.index))
        }
        pending.delete(0, earliestOpen.index + earliestOpen.openTag.length)
        activeCloseTag = earliestOpen.closeTag
        continue
      }

      val keep = TAG_PAIRS.maxOf { pair -> longestSuffixMatchingPrefix(pending, pair.openTag) }
      val emitEnd = (pending.length - keep).coerceAtLeast(0)
      if (emitEnd > 0) {
        appendAnswer(output, pending.substring(0, emitEnd))
        pending.delete(0, emitEnd)
      }
      break
    }

    return output.toString()
  }

  /**
   * Flushes any trailing buffered non-tag text at end of stream.
   * Unclosed reasoning blocks are intentionally discarded.
   */
  fun flush(): String {
    val tail = if (activeCloseTag != null) {
      pending.setLength(0)
      ""
    } else {
      val raw = pending.toString()
      pending.setLength(0)
      if (trimLeadingWhitespace) raw.trimStart() else raw
    }
    trimLeadingWhitespace = false
    if (tail.isNotEmpty()) {
      hasEmittedAnswer = true
    }
    return tail
  }

  private fun appendAnswer(out: StringBuilder, text: String) {
    if (text.isNotEmpty()) {
      out.append(text)
      hasEmittedAnswer = true
    }
  }

  private fun findEarliestOpenTag(buffer: CharSequence): OpenMatch? {
    var best: OpenMatch? = null
    for (pair in TAG_PAIRS) {
      val idx = indexOfIgnoreCase(buffer, pair.openTag)
      if (idx >= 0 && (best == null || idx < best.index)) {
        best = OpenMatch(index = idx, openTag = pair.openTag, closeTag = pair.closeTag)
      }
    }
    return best
  }

  private fun indexOfIgnoreCase(haystack: CharSequence, needle: String): Int {
    val maxStart = haystack.length - needle.length
    if (maxStart < 0) return -1
    for (i in 0..maxStart) {
      var matched = true
      for (j in needle.indices) {
        if (!haystack[i + j].equals(needle[j], ignoreCase = true)) {
          matched = false
          break
        }
      }
      if (matched) return i
    }
    return -1
  }

  private fun longestSuffixMatchingPrefix(buffer: CharSequence, tag: String): Int {
    val maxLen = minOf(buffer.length, tag.length - 1)
    for (len in maxLen downTo 1) {
      val start = buffer.length - len
      var matched = true
      for (i in 0 until len) {
        if (!buffer[start + i].equals(tag[i], ignoreCase = true)) {
          matched = false
          break
        }
      }
      if (matched) return len
    }
    return 0
  }

  private data class TagPair(val openTag: String, val closeTag: String)
  private data class OpenMatch(val index: Int, val openTag: String, val closeTag: String)

  companion object {
    private val TAG_PAIRS = listOf(
      TagPair(openTag = "<think>", closeTag = "</think>"),
      TagPair(openTag = "<|channel>thought", closeTag = "<channel|>"),
    )
  }
}
