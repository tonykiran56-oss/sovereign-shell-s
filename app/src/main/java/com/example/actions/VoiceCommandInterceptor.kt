package com.example.actions

/**
 * Instant Zero-Trust voice/text command interceptor.
 * Only direct user input (text or speech recognition) may be passed to [parse].
 * Model output MUST NEVER trigger actions.
 */
sealed class InterceptedVoiceCommand {
    data object Stop : InterceptedVoiceCommand()
    data object TellTime : InterceptedVoiceCommand()
    data class SetFlashlight(val enable: Boolean?) : InterceptedVoiceCommand() // null = toggle
    data class SaveNote(val text: String) : InterceptedVoiceCommand()
    data object SaveLastAssistantReply : InterceptedVoiceCommand()
    data class SetTimer(val minutes: Int?) : InterceptedVoiceCommand()
    data class SetAlarm(val hour: Int, val minute: Int) : InterceptedVoiceCommand()
    data class AdjustVolume(val action: VolumeAction) : InterceptedVoiceCommand()
}

enum class VolumeAction {
    UP, DOWN, MUTE
}

object VoiceCommandInterceptor {

    private val STOP_WORDS = setOf("стоп", "остановись", "хватит", "stop", "отмена")
    private val SAVE_LAST_REPLY_PHRASES = setOf(
        "запиши это",
        "запиши это в заметки",
        "сохрани это",
    )

    private val TIMER_MIN_REGEX =
        Regex("(?:таймер|поставь таймер|засеки)\\s*(?:на\\s*)?(\\d{1,3})\\s*(?:мин|минут|минуту|минуты|м)?")
    private val ALARM_REGEX =
        Regex("(?:будильник|поставь будильник)\\s*(?:на\\s*)?(\\d{1,2})(?:[:.](\\d{2}))?")
    private val NOTE_PREFIX_REGEX =
        Regex("^(?:заметка|запиши|сохрани заметку|запомни заметку)\\s*[:,-]?\\s+(.+)$")
    private val NOTE_LEADING_THAT_REGEX =
        Regex("^что(?:\\s*[:,-]?\\s+|$)")

    private val QUESTION_PREFIXES = listOf(
        "как ", "где ", "зачем ", "почему ", "что такое", "что умеет", "что может",
        "подскажи", "расскажи", "объясни", "покажи справк", "инструкц", "справк",
        "можно ли", "как мне", "how ", "where ", "why ", "what is"
    )

    fun parse(rawInput: String): InterceptedVoiceCommand? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null
        val rawLower = trimmed.lowercase()
        val lower = rawLower.trimEnd('.', '!', '?', ',', ' ')

        if (lower in STOP_WORDS) return InterceptedVoiceCommand.Stop

        // Time / Date questions are explicitly informational instant commands
        if (lower == "время" ||
            lower.contains("сколько времен") ||
            lower.contains("который час") ||
            lower.contains("какое время") ||
            lower.contains("какая дата") ||
            lower.contains("какое сегодня число") ||
            lower.contains("какой сегодня день")
        ) {
            return InterceptedVoiceCommand.TellTime
        }

        // Save previous assistant reply from the active chat -> memory.db
        if (lower in SAVE_LAST_REPLY_PHRASES) {
            return InterceptedVoiceCommand.SaveLastAssistantReply
        }

        // Quick Note -> memory.db (source = "note")
        NOTE_PREFIX_REGEX.find(rawLower)?.let { match ->
            val bodyRange = match.groups[1]!!.range
            val rawBody = if (rawLower.length == trimmed.length) {
                trimmed.substring(bodyRange.first, bodyRange.last + 1).trim()
            } else {
                match.groupValues[1].trim()
            }
            val rawBodyLower = rawBody.lowercase()
            val thatMatch = NOTE_LEADING_THAT_REGEX.find(rawBodyLower)
            val noteBody = if (thatMatch != null && rawBodyLower.length == rawBody.length) {
                rawBody.substring(thatMatch.range.last + 1).trim()
            } else if (thatMatch != null) {
                rawBodyLower.substring(thatMatch.range.last + 1).trim()
            } else {
                rawBody
            }
            if (noteBody.isNotEmpty()) {
                return InterceptedVoiceCommand.SaveNote(noteBody)
            }
            return null
        }

        // Let informational questions (e.g. "как включить фонарик?", "как настроить таймер?")
        // pass through to RAG / LLM instead of firing instant system actions.
        val isQuestion = QUESTION_PREFIXES.any { rawLower.startsWith(it) || rawLower.contains(" $it") } ||
            (rawLower.endsWith("?") && lower.split(Regex("\\s+")).size >= 3)
        if (isQuestion) return null

        // Flashlight (zero-trust instant toggle, never sent to LLM)
        if (lower.contains("фонарик") || lower.contains("вспышк")) {
            return when {
                lower.contains("выкл") || lower.contains("погас") || lower.contains("убер") || lower.contains("off") ->
                    InterceptedVoiceCommand.SetFlashlight(false)
                lower.contains("вкл") || lower.contains("зажг") || lower.contains("свет") || lower.contains("on") ->
                    InterceptedVoiceCommand.SetFlashlight(true)
                else -> InterceptedVoiceCommand.SetFlashlight(null)
            }
        }

        // Timer
        if (lower.contains("таймер") || lower.startsWith("засеки")) {
            val mins = TIMER_MIN_REGEX.find(lower)?.groupValues?.get(1)?.toIntOrNull()
            return InterceptedVoiceCommand.SetTimer(mins)
        }

        // Alarm
        if (lower.contains("будильник")) {
            val match = ALARM_REGEX.find(lower)
            if (match != null) {
                val h = match.groupValues[1].toIntOrNull()?.coerceIn(0, 23) ?: 7
                val m = match.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: 0
                return InterceptedVoiceCommand.SetAlarm(h, m)
            }
        }

        // Volume
        if (lower == "громче" || lower.contains("сделай громче") || lower.contains("прибавь звук")) {
            return InterceptedVoiceCommand.AdjustVolume(VolumeAction.UP)
        }
        if (lower == "тише" || lower.contains("сделай тише") || lower.contains("убавь звук")) {
            return InterceptedVoiceCommand.AdjustVolume(VolumeAction.DOWN)
        }
        if (lower == "без звука" || lower == "выключи звук" || lower == "mute" || lower == "мут") {
            return InterceptedVoiceCommand.AdjustVolume(VolumeAction.MUTE)
        }

        return null
    }
}
