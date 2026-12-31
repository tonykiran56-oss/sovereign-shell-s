package com.example.data

import com.example.model.MemoryEntry
import java.util.Locale

/**
 * Splits Markdown, plain text, and code into concise, searchable chunks for SQLite `memory.db`:
 *  - Splits Markdown on headings (`^#+ `) first, keeping fenced code blocks intact (`source = "code"`).
 *  - Splits regular prose paragraphs on blank lines (`\n\n`).
 *  - Supports per-document sources: `"readme"`, `"commands"`, `"notes"`, `"code"`, `"file:<name>"`.
 */
object ReadmeRagIndexer {

    const val README_SOURCE = "readme"
    const val COMMANDS_SOURCE = "commands"
    const val NOTES_SOURCE = "notes"
    const val CODE_SOURCE = "code"
    const val FILE_SOURCE_PREFIX = "file:"

    const val README_VERSION = "4"

    /**
     * Built-in reference strictly describing features actually implemented in Sovereign Shell S.
     */
    const val SOVEREIGN_SHELL_S_HELP_MD = """
# Sovereign Shell S

## Как работает Sovereign Shell S

Sovereign Shell S — локальное Android-приложение на движке LiteRT-LM (0.20.0), которое работает офлайн по умолчанию. Сеть используется только по явному действию пользователя: скачивание моделей, загрузка офлайн-голоса Vosk, онлайн-TTS после подтверждения, ручная синхронизация памяти или отправка команды в режиме PC Agent.

## Модели и загрузка

Каталог включает 4 чат-модели: Gemma 4 E2B IT (CPU/GPU, vision), Gemma 4 E4B IT (CPU/GPU, vision, предупреждение при ОЗУ < 8 ГБ), LFM2.5 1.2B (CPU, только текст, LFM Open License v1.0) и Qwen 3.5 0.8B (CPU, только текст; ревизия TODO — скачивание отключено до фиксации, доступен ручной импорт). Отдельно для гибридного RAG доступна EmbeddingGemma 2 Text 270M (CPU, 256 измерений, 157 МБ, rev 9be6e8b, Apache-2.0). Для моделей с зафиксированной ревизией доступны докачка и проверка SHA-256; импорт и выбор папки работают через системный SAF без разрешений на всё хранилище.

## Движок и параметры генерации

В настройках «Движок» параметры разделены по уровню API LiteRT-LM 0.20.0. Temperature (0.00–1.50), Top-K (1–100) и Top-P (0.10–1.00) относятся к SamplerConfig на уровне Conversation: при смене пересоздаётся только Conversation с сохранением истории (initialMessages), без перезагрузки Engine. Лимит токенов ответа (maxOutputToken, 64–2048) передаётся на каждый запрос. Размер окна контекста (EngineConfig.maxNumTokens: Авто, 1024, 2048, 4096) — отдельный параметр уровня Engine, его смена перезагружает модель. Кнопка «Сбросить» возвращает все значения по умолчанию. В шапке шторки диалога показаны бэкенд, симв./с, `CTX ≈ %`, свободное ОЗУ, температура АКБ и метка «AGENTS».

## Фото и файлы

В меню «+» в режиме «Телефон» доступны вложения через системные Photo Picker и SAF (OpenDocument) без разрешений на всё хранилище. Файл: только текстовые форматы (txt, md, json, csv, код), проверка на бинарные данные и ограничение по доле контекста модели (об обрезке сообщается). Фото поддерживается только для Gemma 4 E2B IT и Gemma 4 E4B IT (сжимается в JPEG в оперативной памяти); для Qwen 3.5 0.8B и LFM2.5 1.2B кнопка «Фото» скрыта с пояснением причины. Перед отправкой показывается карточка вложения с кнопкой удаления. Файлы и фото не копируются в memory.db, chat_history.db или на диск и недоступны в режиме ПК.

## Чаты и история

Шторка диалога открывается свайпом вверх на главном экране или тапом по карточке ответа, закрывается свайпом вниз или кнопкой «Назад». Переписка хранится в отдельной локальной базе SQLite `chat_history.db` (изолированно от `memory.db`, без резервного копирования). Доступны список чатов, создание нового, очистка текущего и удаление одного или всех чатов с подтверждением.

## Контекст: AGENTS.md, README и сжатие

В разделе настроек «Промт» можно включить `AGENTS.md` и выбрать папку через SAF: правила из файла добавляются в системный промпт только в режиме «Телефон» с лимитом 4000 символов (об обрезке, отсутствии файла или доступе выводится подсказка, а в шапке шторки появляется метка «AGENTS»). Тумблер «Индексация README» включает или исключает справку из поиска без затрагивания остальных записей памяти. Тумблер «Авто при 75%» при заполнении контекста от 75% заменяет для модели старые сообщения краткой сводкой, оставляя последние 4 сообщения дословно; история на экране не меняется, показывается «Контекст сжат», а при ошибке или «Стоп» состояние остаётся прежним.

## Память SQLite и гибридный RAG (RRF)

Локальная база `memory.db` (схема v4) использует SQLite FTS5 + BM25, а если FTS5 недоступен — встроенный Okapi BM25 на Kotlin (`k1 = 1.2`, `b = 0.75`, IDF, приоритет заголовка 2.0x). При скачанной модели EmbeddingGemma 2 Text 270M строятся 256-мерные L2-нормализованные векторы (BLOB в `fact_embeddings` с версией модели, размерностью и хешем текста). Используются официальные префиксы `google/embeddinggemma-2`: `task: search result | query: ` и `title: ... | text: ...`. Выдача объединяется через Reciprocal Rank Fusion (RRF, k = 60) с порогом косинусной близости (`0.30`). Без модели эмбеддингов работает BM25. Записи `staging` исключены из поиска, индексации и синхронизации; векторы на ПК не отправляются.

## Про-актив

В разделе «Движок» доступен главный тумблер «Про-актив» (по умолчанию выключен). Работает только пока приложение открыто на экране, без фоновых служб; при выключении таймеры, приёмники и мониторинг полностью остановлены. Триггеры: температура АКБ выше 42 °C, заряд ниже 15–25% (по умолчанию 20%, только без зарядки), зарядка до 75–80% (по умолчанию 80%) и возвращение после перерыва более 3–6 часов (по умолчанию 4 ч) со сводкой. Поддерживаются тихие часы (по умолчанию 23:00–08:00), пауза между повторами 30 минут и пропуск во время генерации.

## Голос, быстрые действия и Tool Calling

Поддерживается озвучка ответов (TTS): офлайн-голос и онлайн-голос после явного согласия, с очисткой markdown перед чтением. Для голосового ввода доступны Android STT и офлайн-распознавание Vosk с авто-отправкой. Команды обрабатываются в 2 уровня: сначала мгновенный парсер `VoiceCommandInterceptor` без LLM (время, фонарик, таймер, будильник, громкость, заметки — «запиши что ...», «запиши это»); если он не распознал команду, на моделях Gemma 4 E2B/E4B вызывается изолированный tool calling LiteRT-LM (`automaticToolCalling = false`) только по прямому тексту пользователя (без файлов, фото, RAG, AGENTS.md и истории) для белого списка из 5 инструментов (`set_flashlight`, `set_timer`, `set_alarm`, `adjust_volume`, `save_note`) со строгой проверкой аргументов. Предложенное моделью действие выполняется только после подтверждения на карточке «Выполнить / Отмена».

## Режим ПК (PC Agent)

При выборе цели «ПК» на адрес агента в POST `/api/v1/command` отправляется только введённый текст пользователя (до 80 символов). Системный промпт, правила `AGENTS.md`, память, RAG, векторы, история диалога, вложения и телефонный tool calling в режиме ПК не используются.

## О программе

В разделе «О программе» отображаются версия приложения, лицензии компонентов (Sovereign Shell S: Apache-2.0; LiteRT-LM, AndroidX, Material 3, Coroutines, OkHttp, Vosk: Apache-2.0; Inter, JetBrains Mono, Space Grotesk: SIL OFL 1.1) и моделей (Apache-2.0; LFM2.5 1.2B: LFM Open License v1.0), а также кнопка «Копировать отчёт» (версия, устройство, Android, модель, CPU/GPU) без токена и адреса ПК.
"""

    fun buildDefaultHelpChunks(nowMs: Long = System.currentTimeMillis()): List<MemoryEntry> {
        return chunkMarkdown(
            markdown = SOVEREIGN_SHELL_S_HELP_MD,
            nowMs = nowMs,
            source = README_SOURCE
        )
    }

    fun isRagSource(source: String): Boolean {
        val lower = source.trim().lowercase(Locale.ROOT)
        return lower == README_SOURCE ||
            lower == COMMANDS_SOURCE ||
            lower == NOTES_SOURCE ||
            lower == CODE_SOURCE ||
            lower.startsWith(FILE_SOURCE_PREFIX)
    }

    fun sourceDisplayName(source: String): String {
        val clean = source.trim()
        val lower = clean.lowercase(Locale.ROOT)
        return when {
            lower == README_SOURCE -> "README.md"
            lower == COMMANDS_SOURCE -> "commands"
            lower == NOTES_SOURCE -> "notes"
            lower == CODE_SOURCE -> "Блоки кода (```)"
            lower.startsWith(FILE_SOURCE_PREFIX) -> clean.substring(FILE_SOURCE_PREFIX.length).ifBlank { clean }
            else -> clean
        }
    }

    fun sourceSortOrder(source: String): Int {
        val lower = source.trim().lowercase(Locale.ROOT)
        return when {
            lower == README_SOURCE -> 0
            lower == COMMANDS_SOURCE -> 1
            lower == NOTES_SOURCE -> 2
            lower == CODE_SOURCE -> 3
            lower.startsWith(FILE_SOURCE_PREFIX) -> 4
            else -> 5
        }
    }

    fun chunkIdPrefixForSource(source: String): String {
        val safe = source.trim().lowercase(Locale.ROOT)
            .replace(Regex("[^a-zа-яё0-9]+"), "_")
            .trim('_')
            .ifBlank { "doc" }
        return safe.take(40)
    }

    /**
     * Smart Markdown chunking:
     *  1. Strips large ` ```text ` directory trees (preserves prompt budget).
     *  2. Splits by Markdown headings (`^#+ `) and horizontal rules (`---`).
     *  3. Extracts fenced code blocks intact as separate chunks (`source = "code"`).
     *  4. Splits prose sections by blank lines (`\n\n`) under the given [source].
     */
    fun chunkMarkdown(
        markdown: String,
        maxChunkChars: Int = 520,
        nowMs: Long = System.currentTimeMillis(),
        source: String = README_SOURCE,
        idPrefix: String = chunkIdPrefixForSource(source),
        maxCodeChunkChars: Int = 1100
    ): List<MemoryEntry> {
        if (markdown.isBlank()) return emptyList()

        val normalized = markdown
            .replace("\r\n", "\n")
            .replace(Regex("```text[\\s\\S]*?```"), "")

        val headingRegex = Regex("^#{1,6}\\s+.*$")
        val fenceOpenRegex = Regex("^```([a-zA-Z0-9_+-]*).*$")

        val entries = mutableListOf<MemoryEntry>()
        var textChunkIndex = 0
        var codeChunkIndex = 0

        var currentHeading = sourceDisplayName(source)
        val textBuf = StringBuilder()
        val codeBuf = StringBuilder()
        var inCodeBlock = false
        var currentCodeLang = ""

        fun flushTextSection() {
            val rawSection = textBuf.toString().trim()
            textBuf.setLength(0)
            if (rawSection.length < 24) return

            val paragraphs = rawSection
                .split(Regex("\n\\s*\n"))
                .map { cleanParagraph(it) }
                .filter { it.length >= 20 }

            val acc = StringBuilder()
            fun emitAcc() {
                val text = acc.toString().trim()
                acc.setLength(0)
                if (text.length < 20) return
                textChunkIndex += 1
                entries.add(
                    MemoryEntry(
                        id = "${idPrefix}_${textChunkIndex.toString().padStart(3, '0')}",
                        title = currentHeading.take(64),
                        content = text,
                        source = source,
                        timestamp = nowMs,
                        updatedAt = nowMs
                    )
                )
            }

            for (para in paragraphs) {
                if (acc.isNotEmpty() && acc.length + para.length + 1 > maxChunkChars) {
                    emitAcc()
                }
                if (para.length > maxChunkChars) {
                    val pieces = splitByLinesOrSize(para, maxChunkChars)
                    for (piece in pieces) {
                        if (acc.isNotEmpty()) emitAcc()
                        acc.append(piece.trim())
                        emitAcc()
                    }
                } else {
                    if (acc.isNotEmpty()) acc.append('\n')
                    acc.append(para)
                }
            }
            emitAcc()
        }

        fun flushCodeBlock() {
            val rawCode = codeBuf.toString().trim()
            codeBuf.setLength(0)
            val lang = currentCodeLang
            currentCodeLang = ""
            if (rawCode.length < 12) return

            val label = if (lang.isNotBlank()) "$currentHeading [$lang]" else "$currentHeading [code]"
            val pieces = if (rawCode.length > maxCodeChunkChars) {
                splitByLinesOrSize(rawCode, maxCodeChunkChars)
            } else {
                listOf(rawCode)
            }
            for (piece in pieces) {
                codeChunkIndex += 1
                val wrapped = if (lang.isNotBlank()) "```$lang\n$piece\n```" else "```\n$piece\n```"
                entries.add(
                    MemoryEntry(
                        id = "${idPrefix}_code_${codeChunkIndex.toString().padStart(3, '0')}",
                        title = label.take(64),
                        content = wrapped,
                        source = CODE_SOURCE,
                        timestamp = nowMs,
                        updatedAt = nowMs
                    )
                )
            }
        }

        for (rawLine in normalized.lineSequence()) {
            val line = rawLine.trimEnd()
            val trimmed = line.trim()

            if (!inCodeBlock) {
                val fenceMatch = fenceOpenRegex.matchEntire(trimmed)
                if (fenceMatch != null) {
                    flushTextSection()
                    inCodeBlock = true
                    currentCodeLang = fenceMatch.groupValues[1].trim()
                    continue
                }
                if (headingRegex.matches(trimmed)) {
                    flushTextSection()
                    currentHeading = trimmed.trimStart('#', ' ').trim().ifBlank { sourceDisplayName(source) }
                    continue
                }
                if (trimmed == "---") {
                    flushTextSection()
                    continue
                }
                textBuf.append(line).append('\n')
            } else {
                if (trimmed == "```") {
                    inCodeBlock = false
                    flushCodeBlock()
                } else {
                    codeBuf.append(line).append('\n')
                }
            }
        }

        if (inCodeBlock) {
            flushCodeBlock()
        } else {
            flushTextSection()
        }

        return entries
    }

    /**
     * Chunks raw code files without breaking top-level functions/classes when possible.
     */
    fun chunkCodeFile(
        code: String,
        fileName: String,
        source: String,
        maxChunkChars: Int = 900,
        nowMs: Long = System.currentTimeMillis()
    ): List<MemoryEntry> {
        if (code.isBlank()) return emptyList()
        val idPrefix = chunkIdPrefixForSource(source)
        val normalized = code.replace("\r\n", "\n").trim()
        val boundaryRegex = Regex("^(def |async def |class |fun |object )", RegexOption.MULTILINE)

        val blocks = mutableListOf<String>()
        val acc = StringBuilder()
        for (line in normalized.lineSequence()) {
            val isBoundary = boundaryRegex.containsMatchIn(line) && acc.isNotEmpty()
            if (isBoundary && acc.length >= 40) {
                blocks.add(acc.toString().trimEnd())
                acc.setLength(0)
            }
            if (acc.isNotEmpty()) acc.append('\n')
            acc.append(line)
        }
        if (acc.isNotEmpty()) blocks.add(acc.toString().trimEnd())

        val entries = mutableListOf<MemoryEntry>()
        var idx = 0
        for (block in blocks) {
            val pieces = if (block.length > maxChunkChars) {
                splitByLinesOrSize(block, maxChunkChars)
            } else {
                listOf(block)
            }
            for (piece in pieces) {
                val trimmed = piece.trim()
                if (trimmed.length < 16) continue
                idx += 1
                val firstSig = trimmed.lineSequence().firstOrNull()?.trim()?.take(40).orEmpty()
                val title = if (firstSig.isNotBlank()) "$fileName: $firstSig" else fileName
                entries.add(
                    MemoryEntry(
                        id = "${idPrefix}_code_${idx.toString().padStart(3, '0')}",
                        title = title.take(64),
                        content = trimmed,
                        source = source,
                        timestamp = nowMs,
                        updatedAt = nowMs
                    )
                )
            }
        }
        return entries
    }

    private fun splitByLinesOrSize(text: String, maxChars: Int): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        for (line in text.lineSequence()) {
            if (line.length > maxChars) {
                if (current.isNotEmpty()) {
                    result.add(current.toString().trimEnd())
                    current.setLength(0)
                }
                result.addAll(line.chunked(maxChars))
                continue
            }
            if (current.isNotEmpty() && current.length + line.length + 1 > maxChars) {
                result.add(current.toString().trimEnd())
                current.setLength(0)
            }
            if (current.isNotEmpty()) current.append('\n')
            current.append(line)
        }
        if (current.isNotEmpty()) {
            result.add(current.toString().trimEnd())
        }
        return result
    }

    private fun cleanParagraph(raw: String): String {
        return raw
            .replace(Regex("\\*\\*([^*]+)\\*\\*"), "$1")
            .replace(Regex("`([^`]+)`"), "$1")
            .replace(Regex("^\\s*\\|\\s*[-:| ]+\\|\\s*$", RegexOption.MULTILINE), "")
            .lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .joinToString("\n")
            .trim()
    }
}
