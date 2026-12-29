package com.example

import com.example.audio.MarkdownCleaner
import com.example.audio.StreamSentenceBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class MarkdownCleanerTest {

    @Test
    fun stripsBoldItalicUnderscoreHashBackticksListsAndLinks() {
        val raw = """
            # Заголовок
            ## Подзаголовок
            Это **жирный**, *курсив*, __подчёркнутый__ и _наклонный_ текст.
            Используй `val x = 1` в коде.
            - Первый пункт
            * Второй пункт
            1. Третий пункт
            > Цитата
            Открой [документацию](https://example.com/docs) и ![схему](https://example.com/img.png).
        """.trimIndent()

        val cleaned = MarkdownCleaner.stripForTts(raw)

        assertFalse(cleaned.contains("**"))
        assertFalse(cleaned.contains('*'))
        assertFalse(cleaned.contains('_'))
        assertFalse(cleaned.contains('#'))
        assertFalse(cleaned.contains('`'))
        assertFalse(cleaned.contains("https://"))
        assertFalse(cleaned.contains("["))
        assertFalse(cleaned.contains("]("))
        assertEquals(
            "Заголовок Подзаголовок Это жирный, курсив, подчёркнутый и наклонный текст. " +
                "Используй val x = 1 в коде. Первый пункт Второй пункт Третий пункт " +
                "Цитата Открой документацию и схему.",
            cleaned,
        )
    }

    @Test
    fun preservesArithmeticExpressions() {
        assertEquals("2*3", MarkdownCleaner.stripForTts("2*3"))
        assertEquals("2 * 3 = 6", MarkdownCleaner.stripForTts("2 * 3 = 6"))
        assertEquals("Ответ: (1+2)*3 = 9", MarkdownCleaner.stripForTts("Ответ: **(1+2)*3 = 9**"))
        assertEquals("3*4*5", MarkdownCleaner.stripForTts("3*4*5"))
        assertEquals("Сравни 2*3 и важный вывод", MarkdownCleaner.stripForTts("Сравни 2*3 и *важный* вывод"))
    }

    @Test
    fun stripsCodeFencesAndHandlesSnakeCase() {
        val raw = "```kotlin\nval user_id = 42\n```"
        assertEquals("val user id = 42", MarkdownCleaner.stripForTts(raw))
    }

    @Test
    fun streamingSentenceBufferCleansSplitMarkdownAndLinks() {
        val buf = StreamSentenceBuffer()
        val out = mutableListOf<String>()

        out += buf.append("# За")
        out += buf.append("головок\n- **Жир")
        out += buf.append("ный** пункт с [Ссыл")
        out += buf.append("кой](https://example.com/path). ")
        out += buf.append("Проверка 2*3 = 6! ")
        out += buf.append("Смотри ![икон")
        out += buf.append("ка](https://a.b/i.png).")
        buf.flush()?.let { out += it }

        assertEquals(
            listOf(
                "Заголовок",
                "Жирный пункт с Ссылкой.",
                "Проверка 2*3 = 6!",
                "Смотри иконка.",
            ),
            out,
        )
    }
}
