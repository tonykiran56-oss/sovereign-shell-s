package com.example.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.example.ui.theme.BioluminescentCyan
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianCodeBg

private val HEADING_LINE_REGEX = Regex("^\\s*#{1,6}\\s+(.*)$")
private val UNORDERED_LIST_LINE_REGEX = Regex("^(\\s*)[-*+]\\s+(.*)$")
private val ORDERED_LIST_LINE_REGEX = Regex("^(\\s*)(\\d+[.)])\\s+(.*)$")
private val CODE_FENCE_LINE_REGEX = Regex("^\\s*```.*$")
private val HORIZONTAL_RULE_LINE_REGEX = Regex("^\\s*[-–—]{3,}\\s*$")

/**
 * Formats Markdown responses cleanly for Compose Text display in MinimalResponseCard and dialog sheet:
 * - Renders **bold** and __bold__ without raw asterisks/underscores.
 * - Renders headings without '#'.
 * - Renders unordered list items with '• ' bullets without '*'/'-'.
 * - Renders inline `code` in monospace without backticks.
 * - Renders [label](url) as underlined cyan label without raw URL/brackets.
 * - Leaves arithmetic like 2*3 and (1+2)*3 untouched.
 */
fun formatMarkdownForDisplay(
    raw: String,
    linkColor: Color = BioluminescentCyan,
    codeBgColor: Color = ObsidianCodeBg,
    monoFont: FontFamily = JetBrainsMonoFamily,
): AnnotatedString = buildAnnotatedString {
    if (raw.isEmpty()) return@buildAnnotatedString
    val lines = raw.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    var emittedAnyLine = false

    for (line in lines) {
        if (CODE_FENCE_LINE_REGEX.matches(line) || HORIZONTAL_RULE_LINE_REGEX.matches(line)) {
            continue
        }
        if (emittedAnyLine) append('\n')
        emittedAnyLine = true

        val headingMatch = HEADING_LINE_REGEX.matchEntire(line)
        val unorderedMatch = UNORDERED_LIST_LINE_REGEX.matchEntire(line)
        val orderedMatch = ORDERED_LIST_LINE_REGEX.matchEntire(line)

        when {
            headingMatch != null -> {
                val start = length
                appendInlineMarkdown(
                    text = headingMatch.groupValues[1],
                    linkColor = linkColor,
                    codeBgColor = codeBgColor,
                    monoFont = monoFont,
                )
                addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), start, length)
            }
            unorderedMatch != null -> {
                val indent = unorderedMatch.groupValues[1]
                append(indent)
                append("• ")
                appendInlineMarkdown(
                    text = unorderedMatch.groupValues[2],
                    linkColor = linkColor,
                    codeBgColor = codeBgColor,
                    monoFont = monoFont,
                )
            }
            orderedMatch != null -> {
                append(orderedMatch.groupValues[1])
                val numStart = length
                append(orderedMatch.groupValues[2])
                addStyle(SpanStyle(fontWeight = FontWeight.Medium), numStart, length)
                append(' ')
                appendInlineMarkdown(
                    text = orderedMatch.groupValues[3],
                    linkColor = linkColor,
                    codeBgColor = codeBgColor,
                    monoFont = monoFont,
                )
            }
            else -> {
                appendInlineMarkdown(
                    text = line,
                    linkColor = linkColor,
                    codeBgColor = codeBgColor,
                    monoFont = monoFont,
                )
            }
        }
    }
}

private fun AnnotatedString.Builder.appendInlineMarkdown(
    text: String,
    linkColor: Color,
    codeBgColor: Color,
    monoFont: FontFamily,
) {
    var i = 0
    val len = text.length
    while (i < len) {
        // Inline image ![alt](url) -> alt
        if (text[i] == '!' && i + 1 < len && text[i + 1] == '[') {
            val closeBracket = text.indexOf(']', startIndex = i + 2)
            if (closeBracket > i + 1 && closeBracket + 1 < len && text[closeBracket + 1] == '(') {
                val closeParen = text.indexOf(')', startIndex = closeBracket + 2)
                if (closeParen > closeBracket + 1) {
                    val alt = text.substring(i + 2, closeBracket)
                    if (alt.isNotEmpty()) append(alt)
                    i = closeParen + 1
                    continue
                }
            }
        }

        // Inline link [label](url) -> styled label
        if (text[i] == '[') {
            val closeBracket = text.indexOf(']', startIndex = i + 1)
            if (closeBracket > i + 1 && closeBracket + 1 < len && text[closeBracket + 1] == '(') {
                val closeParen = text.indexOf(')', startIndex = closeBracket + 2)
                if (closeParen > closeBracket + 1) {
                    val label = text.substring(i + 1, closeBracket)
                    val start = length
                    append(label)
                    addStyle(
                        SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
                        start,
                        length,
                    )
                    i = closeParen + 1
                    continue
                }
            }
        }

        // Inline code `code`
        if (text[i] == '`') {
            val close = text.indexOf('`', startIndex = i + 1)
            if (close > i + 1) {
                val start = length
                append(text.substring(i + 1, close))
                addStyle(
                    SpanStyle(fontFamily = monoFont, background = codeBgColor),
                    start,
                    length,
                )
                i = close + 1
                continue
            } else {
                // Streaming unclosed backtick: hide marker without breaking text.
                i += 1
                continue
            }
        }

        // Bold **text**
        if (text.startsWith("**", startIndex = i)) {
            val close = text.indexOf("**", startIndex = i + 2)
            if (close > i + 2) {
                val start = length
                appendInlineMarkdown(text.substring(i + 2, close), linkColor, codeBgColor, monoFont)
                addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, length)
                i = close + 2
                continue
            } else {
                // Unclosed ** while streaming: drop raw marker and keep trailing text readable.
                i += 2
                continue
            }
        }

        // Bold __text__
        if (text.startsWith("__", startIndex = i)) {
            val close = text.indexOf("__", startIndex = i + 2)
            if (close > i + 2) {
                val start = length
                appendInlineMarkdown(text.substring(i + 2, close), linkColor, codeBgColor, monoFont)
                addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, length)
                i = close + 2
                continue
            } else {
                i += 2
                continue
            }
        }

        // Italic *text* — do NOT touch arithmetic stars like 2*3 or (1+2)*3
        if (text[i] == '*') {
            val isArithmetic = isArithmeticStar(text, i)
            if (!isArithmetic) {
                val close = findClosingSingleMarker(text, '*', startIndex = i + 1)
                if (close > i + 1) {
                    val start = length
                    appendInlineMarkdown(text.substring(i + 1, close), linkColor, codeBgColor, monoFont)
                    addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, length)
                    i = close + 1
                    continue
                }
            }
            append('*')
            i += 1
            continue
        }

        // Italic _text_ (avoid touching snake_case identifiers)
        if (text[i] == '_') {
            val prevIsWord = i > 0 && (text[i - 1].isLetterOrDigit())
            if (!prevIsWord) {
                val close = findClosingUnderscore(text, startIndex = i + 1)
                if (close > i + 1) {
                    val start = length
                    appendInlineMarkdown(text.substring(i + 1, close), linkColor, codeBgColor, monoFont)
                    addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, length)
                    i = close + 1
                    continue
                }
            }
            append('_')
            i += 1
            continue
        }

        append(text[i])
        i += 1
    }
}

private fun isArithmeticStar(text: String, starIndex: Int): Boolean {
    var left = starIndex - 1
    while (left >= 0 && text[left] == ' ') left -= 1
    var right = starIndex + 1
    while (right < text.length && text[right] == ' ') right += 1
    if (left < 0 || right >= text.length) return false
    val l = text[left]
    val r = text[right]
    return (l.isDigit() || l == ')') && (r.isDigit() || r == '(')
}

private fun findClosingSingleMarker(text: String, marker: Char, startIndex: Int): Int {
    if (startIndex >= text.length || text[startIndex].isWhitespace()) return -1
    var idx = startIndex
    while (idx < text.length) {
        if (text[idx] == marker) {
            val prevIsSpace = text[idx - 1].isWhitespace()
            val doubled = (idx + 1 < text.length && text[idx + 1] == marker) || text[idx - 1] == marker
            if (!prevIsSpace && !doubled && !isArithmeticStar(text, idx)) {
                return idx
            }
        }
        idx += 1
    }
    return -1
}

private fun findClosingUnderscore(text: String, startIndex: Int): Int {
    if (startIndex >= text.length || text[startIndex].isWhitespace()) return -1
    var idx = startIndex
    while (idx < text.length) {
        if (text[idx] == '_') {
            val prevIsSpace = text[idx - 1].isWhitespace()
            val nextIsWord = idx + 1 < text.length && text[idx + 1].isLetterOrDigit()
            if (!prevIsSpace && !nextIsWord) {
                return idx
            }
        }
        idx += 1
    }
    return -1
}
