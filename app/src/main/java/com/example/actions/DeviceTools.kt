package com.example.actions

import com.example.model.ModelSpec
import java.util.Locale

/**
 * Raw tool call emitted by LiteRT-LM before allowlist and argument validation.
 */
data class RawToolCall(
    val name: String,
    val arguments: Map<String, Any?>,
)

/**
 * Origin tag proving where text came from.
 * Only direct [USER_TEXT] / [USER_VOICE] input may ever enter the tool router.
 */
enum class ToolInputSource {
    USER_TEXT,
    USER_VOICE,
    RAG_CONTEXT,
    FILE_ATTACHMENT,
    MODEL_OUTPUT,
    PC_MODE,
}

/**
 * Strictly allowlisted and validated device tool actions for Stage 6.5.
 * Actions originating from model tool calls MUST wait for explicit user confirmation.
 */
sealed interface ValidatedDeviceTool {
    val toolName: String
    val displayTitle: String
    val confirmationSummary: String

    data class SetFlashlight(val enable: Boolean) : ValidatedDeviceTool {
        override val toolName: String = TOOL_SET_FLASHLIGHT
        override val displayTitle: String = "Фонарик"
        override val confirmationSummary: String =
            if (enable) "Включить фонарик" else "Выключить фонарик"
    }

    data class SetTimer(val minutes: Int, val label: String) : ValidatedDeviceTool {
        override val toolName: String = TOOL_SET_TIMER
        override val displayTitle: String = "Таймер"
        override val confirmationSummary: String =
            if (label.isNotBlank()) "Таймер на $minutes мин («$label»)" else "Таймер на $minutes мин"
    }

    data class SetAlarm(val hour: Int, val minute: Int, val label: String) : ValidatedDeviceTool {
        override val toolName: String = TOOL_SET_ALARM
        override val displayTitle: String = "Будильник"
        override val confirmationSummary: String = buildString {
            append(String.format(Locale.US, "Будильник на %02d:%02d", hour, minute))
            if (label.isNotBlank()) append(" («$label»)")
        }
    }

    data class AdjustVolume(val action: VolumeAction) : ValidatedDeviceTool {
        override val toolName: String = TOOL_ADJUST_VOLUME
        override val displayTitle: String = "Громкость"
        override val confirmationSummary: String = when (action) {
            VolumeAction.UP -> "Сделать громче"
            VolumeAction.DOWN -> "Сделать тише"
            VolumeAction.MUTE -> "Переключить без звука"
        }
    }

    data class SaveNote(val text: String) : ValidatedDeviceTool {
        override val toolName: String = TOOL_SAVE_NOTE
        override val displayTitle: String = "Заметка"
        override val confirmationSummary: String = "Сохранить заметку: «$text»"
    }

    companion object {
        const val TOOL_SET_FLASHLIGHT = "set_flashlight"
        const val TOOL_SET_TIMER = "set_timer"
        const val TOOL_SET_ALARM = "set_alarm"
        const val TOOL_ADJUST_VOLUME = "adjust_volume"
        const val TOOL_SAVE_NOTE = "save_note"
    }
}

sealed interface ToolValidationResult {
    data class Accepted(val tool: ValidatedDeviceTool) : ToolValidationResult
    data class Rejected(val reason: String) : ToolValidationResult
}

data class PendingToolConfirmation(
    val id: String,
    val tool: ValidatedDeviceTool,
    val sourceUserPrompt: String,
    val createdAtMs: Long,
)

/**
 * Zero-trust allowlist, guardrails, strict argument validator, and LiteRT-LM OpenAPI schemas
 * for Stage 6.5 tool calling on Gemma 4.
 *
 * Security invariants:
 *  1. Only Level 2 fallback after `VoiceCommandInterceptor.parse()` returns `null`.
 *  2. Only runs on Gemma 4 models in Phone mode.
 *  3. Only direct user input (never RAG context, never file text, never model output, never PC mode).
 *  4. LiteRT-LM `automaticToolCalling = false` + `OpenApiTool.execute()` throws unconditionally.
 *  5. Every proposed tool call must pass allowlist + strict schema/range validation AND user confirmation.
 */
object DeviceToolAllowlist {

    val ALLOWED_TOOLS: Set<String> = setOf(
        ValidatedDeviceTool.TOOL_SET_FLASHLIGHT,
        ValidatedDeviceTool.TOOL_SET_TIMER,
        ValidatedDeviceTool.TOOL_SET_ALARM,
        ValidatedDeviceTool.TOOL_ADJUST_VOLUME,
        ValidatedDeviceTool.TOOL_SAVE_NOTE,
    )

    const val MIN_TIMER_MINUTES = 1
    const val MAX_TIMER_MINUTES = 720
    const val MAX_LABEL_CHARS = 60
    const val MAX_NOTE_CHARS = 500
    const val DEFAULT_LABEL = "Sovereign Shell S"

    const val ROUTER_SYSTEM_INSTRUCTION = """Ты роутер действий устройства. Доступны только инструменты: set_flashlight, set_timer, set_alarm, adjust_volume, save_note.
Вызывай инструмент ТОЛЬКО если пользователь прямо просит выполнить одно из этих действий на телефоне.
Если это обычный вопрос, беседа, объяснение, перевод, код или сомнение — не вызывай инструмент и ответь строго словом NO_TOOL."""

    private val INFORMATIONAL_PREFIXES = listOf(
        "как ", "где ", "зачем ", "почему ", "что такое", "что умеет", "что может",
        "что значит", "кто ", "когда ", "сколько стоит", "объясни", "расскажи",
        "подскажи как", "сравни ", "переведи ", "напиши код", "напиши функц",
        "придумай ", "составь план", "какой лучше", "какая разница", "можно ли ",
        "how ", "what is", "why ", "explain ", "compare ", "translate ",
    )

    fun isGemma4Model(spec: ModelSpec): Boolean {
        val idLower = spec.id.lowercase(Locale.ROOT)
        val fileLower = spec.fileName.lowercase(Locale.ROOT)
        return idLower.startsWith("gemma-4") || fileLower.startsWith("gemma-4")
    }

    /**
     * Gate deciding whether the isolated Gemma 4 tool router may even be invoked.
     */
    fun shouldQueryModelForTool(
        rawInput: String,
        source: ToolInputSource,
        modelSpec: ModelSpec,
        hasFileAttachment: Boolean,
        isPcMode: Boolean,
    ): Boolean {
        if (isPcMode) return false
        if (source != ToolInputSource.USER_TEXT && source != ToolInputSource.USER_VOICE) return false
        if (hasFileAttachment) return false
        if (!isGemma4Model(modelSpec)) return false

        val trimmed = rawInput.trim()
        if (trimmed.isEmpty() || trimmed.length > 400) return false
        val lower = trimmed.lowercase(Locale.ROOT)

        // Do not route clear informational questions into device tools.
        if (INFORMATIONAL_PREFIXES.any { lower.startsWith(it) }) return false
        val wordCount = lower.split(Regex("\\s+")).count { it.isNotBlank() }
        if (trimmed.endsWith("?") && wordCount >= 3) return false

        return true
    }

    /**
     * Validates a raw LiteRT-LM tool call against the strict allowlist and argument bounds.
     * Unknown tool names, unexpected argument keys, invalid types, and out-of-range values
     * are rejected cleanly.
     */
    fun validate(call: RawToolCall): ToolValidationResult {
        val name = call.name.trim()
        if (name !in ALLOWED_TOOLS) {
            return ToolValidationResult.Rejected("Инструмент «$name» не входит в белый список.")
        }
        val args = call.arguments
        return when (name) {
            ValidatedDeviceTool.TOOL_SET_FLASHLIGHT -> validateFlashlight(args)
            ValidatedDeviceTool.TOOL_SET_TIMER -> validateTimer(args)
            ValidatedDeviceTool.TOOL_SET_ALARM -> validateAlarm(args)
            ValidatedDeviceTool.TOOL_ADJUST_VOLUME -> validateVolume(args)
            ValidatedDeviceTool.TOOL_SAVE_NOTE -> validateNote(args)
            else -> ToolValidationResult.Rejected("Инструмент «$name» не поддерживается.")
        }
    }

    private fun checkAllowedKeys(args: Map<String, Any?>, allowed: Set<String>): ToolValidationResult.Rejected? {
        val unexpected = args.keys.filter { it !in allowed }
        return if (unexpected.isNotEmpty()) {
            ToolValidationResult.Rejected("Недопустимые аргументы: ${unexpected.joinToString(", ")}")
        } else {
            null
        }
    }

    private fun validateFlashlight(args: Map<String, Any?>): ToolValidationResult {
        checkAllowedKeys(args, setOf("enable"))?.let { return it }
        val enable = args["enable"] as? Boolean
            ?: return ToolValidationResult.Rejected("Аргумент enable должен быть true или false.")
        return ToolValidationResult.Accepted(ValidatedDeviceTool.SetFlashlight(enable = enable))
    }

    private fun validateTimer(args: Map<String, Any?>): ToolValidationResult {
        checkAllowedKeys(args, setOf("minutes", "label"))?.let { return it }
        val minutes = parseStrictInt(args["minutes"])
            ?: return ToolValidationResult.Rejected("Аргумент minutes должен быть целым числом.")
        if (minutes !in MIN_TIMER_MINUTES..MAX_TIMER_MINUTES) {
            return ToolValidationResult.Rejected("Таймер допускает от $MIN_TIMER_MINUTES до $MAX_TIMER_MINUTES мин.")
        }
        val rawLabel = args["label"]
        if (rawLabel != null && rawLabel !is String) {
            return ToolValidationResult.Rejected("Аргумент label должен быть строкой.")
        }
        val cleanLabel = sanitizeSingleLine(rawLabel ?: "", MAX_LABEL_CHARS)
        return ToolValidationResult.Accepted(
            ValidatedDeviceTool.SetTimer(minutes = minutes, label = cleanLabel)
        )
    }

    private fun validateAlarm(args: Map<String, Any?>): ToolValidationResult {
        checkAllowedKeys(args, setOf("hour", "minute", "label"))?.let { return it }
        val hour = parseStrictInt(args["hour"])
            ?: return ToolValidationResult.Rejected("Аргумент hour должен быть целым числом.")
        val minute = parseStrictInt(args["minute"])
            ?: return ToolValidationResult.Rejected("Аргумент minute должен быть целым числом.")
        if (hour !in 0..23) {
            return ToolValidationResult.Rejected("Час будильника должен быть от 0 до 23.")
        }
        if (minute !in 0..59) {
            return ToolValidationResult.Rejected("Минуты будильника должны быть от 0 до 59.")
        }
        val rawLabel = args["label"]
        if (rawLabel != null && rawLabel !is String) {
            return ToolValidationResult.Rejected("Аргумент label должен быть строкой.")
        }
        val cleanLabel = sanitizeSingleLine(rawLabel ?: "", MAX_LABEL_CHARS)
        return ToolValidationResult.Accepted(
            ValidatedDeviceTool.SetAlarm(hour = hour, minute = minute, label = cleanLabel)
        )
    }

    private fun validateVolume(args: Map<String, Any?>): ToolValidationResult {
        checkAllowedKeys(args, setOf("action"))?.let { return it }
        val raw = (args["action"] as? String)?.trim()?.lowercase(Locale.ROOT)
            ?: return ToolValidationResult.Rejected("Аргумент action должен быть up, down или mute.")
        val action = when (raw) {
            "up" -> VolumeAction.UP
            "down" -> VolumeAction.DOWN
            "mute" -> VolumeAction.MUTE
            else -> return ToolValidationResult.Rejected("Недопустимое действие громкости: $raw")
        }
        return ToolValidationResult.Accepted(ValidatedDeviceTool.AdjustVolume(action = action))
    }

    private fun validateNote(args: Map<String, Any?>): ToolValidationResult {
        checkAllowedKeys(args, setOf("text"))?.let { return it }
        val raw = args["text"] as? String
            ?: return ToolValidationResult.Rejected("Аргумент text должен быть строкой.")
        val clean = sanitizeNoteText(raw, MAX_NOTE_CHARS)
        if (clean.isBlank()) {
            return ToolValidationResult.Rejected("Текст заметки не может быть пустым.")
        }
        return ToolValidationResult.Accepted(ValidatedDeviceTool.SaveNote(text = clean))
    }

    private fun parseStrictInt(value: Any?): Int? = when (value) {
        is Int -> value
        is Long -> if (value in Int.MIN_VALUE..Int.MAX_VALUE) value.toInt() else null
        is Double -> if (value.isFinite() && value % 1.0 == 0.0 && value >= Int.MIN_VALUE && value <= Int.MAX_VALUE) {
            value.toInt()
        } else {
            null
        }
        is Float -> if (value.isFinite() && value % 1.0f == 0f) value.toInt() else null
        else -> null
    }

    private fun sanitizeSingleLine(raw: String, maxChars: Int): String =
        raw.replace(Regex("[\\r\\n\\t\\p{Cntrl}]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(maxChars)

    private fun sanitizeNoteText(raw: String, maxChars: Int): String =
        raw.replace(Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F]"), "")
            .trim()
            .take(maxChars)

    /**
     * Explicit OpenAPI tool schemas consumed by `LiteRtToolBridge.toolProviders()`.
     */
    val TOOL_SCHEMA_JSONS: List<String> = listOf(
        """
        {
          "name": "set_flashlight",
          "description": "Turn the phone flashlight/torch on or off.",
          "parameters": {
            "type": "object",
            "properties": {
              "enable": {
                "type": "boolean",
                "description": "true to turn flashlight on, false to turn it off."
              }
            },
            "required": ["enable"]
          }
        }
        """.trimIndent(),
        """
        {
          "name": "set_timer",
          "description": "Set a countdown timer on the device in minutes (1..720).",
          "parameters": {
            "type": "object",
            "properties": {
              "minutes": {
                "type": "integer",
                "description": "Timer duration in minutes from 1 to 720."
              },
              "label": {
                "type": "string",
                "description": "Optional short timer label."
              }
            },
            "required": ["minutes"]
          }
        }
        """.trimIndent(),
        """
        {
          "name": "set_alarm",
          "description": "Set a daily alarm clock on the device.",
          "parameters": {
            "type": "object",
            "properties": {
              "hour": {
                "type": "integer",
                "description": "Hour in 24-hour format (0..23)."
              },
              "minute": {
                "type": "integer",
                "description": "Minute (0..59)."
              },
              "label": {
                "type": "string",
                "description": "Optional short alarm label."
              }
            },
            "required": ["hour", "minute"]
          }
        }
        """.trimIndent(),
        """
        {
          "name": "adjust_volume",
          "description": "Adjust media volume on the device: up, down, or mute.",
          "parameters": {
            "type": "object",
            "properties": {
              "action": {
                "type": "string",
                "enum": ["up", "down", "mute"],
                "description": "Volume adjustment action."
              }
            },
            "required": ["action"]
          }
        }
        """.trimIndent(),
        """
        {
          "name": "save_note",
          "description": "Save a short text note to the user's local memory database.",
          "parameters": {
            "type": "object",
            "properties": {
              "text": {
                "type": "string",
                "description": "Note text to save (1..500 chars)."
              }
            },
            "required": ["text"]
          }
        }
        """.trimIndent(),
    )
}
