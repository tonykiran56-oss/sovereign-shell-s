package com.example.audio

/**
 * Pure Kotlin Markdown sanitizer for TTS output.
 * Strips formatting markers (**, *, _, #, `, list bullets, code fences, link URLs)
 * while preserving readable text and arithmetic expressions such as 2*3 or (1+2)*3.
 */
object MarkdownCleaner {

    private const val ARITHMETIC_STAR_SENTINEL = "\uE000"

    private val CODE_FENCE_LINE_REGEX = Regex("(?m)^\\s*```[a-zA-Z0-9_+-]*\\s*$")
    private val INLINE_FENCE_REGEX = Regex("```[a-zA-Z0-9_+-]*")
    private val IMAGE_REGEX = Regex("!\\[([^\\]]*)\\]\\([^)]*\\)")
    private val LINK_REGEX = Regex("\\[([^\\]]+)\\]\\([^)]*\\)")
    private val HEADING_PREFIX_REGEX = Regex("(?m)^\\s*#{1,6}\\s*")
    private val INLINE_HASH_MARKER_REGEX = Regex("(?<=^|\\s)#{1,6}(?=\\s|$)")
    private val UNORDERED_LIST_REGEX = Regex("(?m)^\\s*[-*+•▪◦–—]\\s+")
    private val ORDERED_LIST_REGEX = Regex("(?m)^\\s*\\d+[.)]\\s+")
    private val BLOCKQUOTE_REGEX = Regex("(?m)^\\s*>+\\s?")
    private val HORIZONTAL_RULE_REGEX = Regex("(?m)^\\s*[-–—]{3,}\\s*$")
    private val MULTI_STAR_REGEX = Regex("\\*{2,}")
    private val ARITHMETIC_STAR_REGEX = Regex("(?<=[\\d)])(\\s*)\\*(\\s*)(?=[\\d(])")
    private val INNER_UNDERSCORE_REGEX = Regex("(?<=[\\p{L}\\d])_(?=[\\p{L}\\d])")
    private val EXTRA_SPACES_REGEX = Regex("[\\t ]{2,}")
    private val MULTI_NEWLINES_REGEX = Regex("\\n{2,}")

    /**
     * Cleans Markdown syntax so TTS engines read natural prose instead of punctuation names.
     * Safe to invoke on full responses, single sentences, or streamed sentence fragments.
     */
    fun stripForTts(input: String): String {
        if (input.isEmpty()) return ""

        var text = input.replace("\r\n", "\n").replace('\r', '\n')

        // Remove code fence lines and inline fence tokens first.
        text = CODE_FENCE_LINE_REGEX.replace(text, "")
        text = INLINE_FENCE_REGEX.replace(text, "")

        // Remove horizontal rules.
        text = HORIZONTAL_RULE_REGEX.replace(text, "")

        // Convert Markdown images ![alt](url) -> alt and links [label](url) -> label.
        text = IMAGE_REGEX.replace(text) { it.groupValues[1] }
        text = LINK_REGEX.replace(text) { it.groupValues[1] }

        // Strip Markdown headings, blockquotes, and list markers.
        text = HEADING_PREFIX_REGEX.replace(text, "")
        text = BLOCKQUOTE_REGEX.replace(text, "")
        text = UNORDERED_LIST_REGEX.replace(text, "")
        text = ORDERED_LIST_REGEX.replace(text, "")
        text = INLINE_HASH_MARKER_REGEX.replace(text, "")

        // Remove inline backticks while keeping the code content.
        text = text.replace("`", "")

        // Remove ** / *** bold markers first, then protect arithmetic single '*', then remove remaining '*'.
        text = MULTI_STAR_REGEX.replace(text, "")
        text = ARITHMETIC_STAR_REGEX.replace(text) { match ->
            "${match.groupValues[1]}$ARITHMETIC_STAR_SENTINEL${match.groupValues[2]}"
        }
        text = text.replace("*", "")
        text = text.replace(ARITHMETIC_STAR_SENTINEL, "*")

        // Remove emphasis underscores; keep word separation inside snake_case identifiers.
        text = INNER_UNDERSCORE_REGEX.replace(text, " ")
        text = text.replace("_", "")

        // Normalize whitespace without losing sentence boundaries.
        text = text.lines()
            .map { line -> EXTRA_SPACES_REGEX.replace(line, " ").trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" ")

        text = MULTI_NEWLINES_REGEX.replace(text, " ")
        text = EXTRA_SPACES_REGEX.replace(text, " ")
        return text.trim()
    }
}
