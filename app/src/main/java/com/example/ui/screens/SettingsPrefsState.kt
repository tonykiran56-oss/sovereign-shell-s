package com.example.ui.screens

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable

/**
 * Local persistent UI preferences backing the 9-section SettingsAccordionScreen toggles
 * that complement BenchmarkViewModel & MemoryViewModel without touching core engine code.
 */
@Immutable
data class SettingsPrefsSnapshot(
    val voiceInputEnabled: Boolean = true,
    val systemPromptEnabled: Boolean = true,
    val systemPromptText: String = DEFAULT_SYSTEM_PROMPT,
    val agentsMdEnabled: Boolean = false,
    val agentsMdFileName: String? = null,
    val agentsMdContent: String = "",
    val chatContextEnabled: Boolean = true,
    val wakeWordEnabled: Boolean = false,
    val wakeWordPhrase: String = DEFAULT_WAKE_WORD,
    val overlayHudEnabled: Boolean = false,
    val autoDraftsEnabled: Boolean = false,
    val proactiveEnabled: Boolean = false,
    val proactiveThermalEnabled: Boolean = true,
    val proactiveIdleGreetingEnabled: Boolean = false,
    val proactiveReflectionEnabled: Boolean = false,
    val expKvCacheEnabled: Boolean = false,
    val expAggressiveTrimEnabled: Boolean = false,
) {
    companion object {
        const val DEFAULT_SYSTEM_PROMPT =
            "Ты — Sovereign Shell S, быстрый локальный ассистент. Отвечай кратко, точно и по делу."
        const val DEFAULT_WAKE_WORD = "Vortex"
    }
}

class SettingsPrefsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): SettingsPrefsSnapshot = SettingsPrefsSnapshot(
        voiceInputEnabled = prefs.getBoolean(KEY_VOICE_INPUT_ENABLED, true),
        systemPromptEnabled = prefs.getBoolean(KEY_SYSTEM_PROMPT_ENABLED, true),
        systemPromptText = prefs.getString(KEY_SYSTEM_PROMPT_TEXT, SettingsPrefsSnapshot.DEFAULT_SYSTEM_PROMPT)
            ?: SettingsPrefsSnapshot.DEFAULT_SYSTEM_PROMPT,
        agentsMdEnabled = prefs.getBoolean(KEY_AGENTS_MD_ENABLED, false),
        agentsMdFileName = prefs.getString(KEY_AGENTS_MD_FILE_NAME, null),
        agentsMdContent = prefs.getString(KEY_AGENTS_MD_CONTENT, "").orEmpty(),
        chatContextEnabled = prefs.getBoolean(KEY_CHAT_CONTEXT_ENABLED, true),
        wakeWordEnabled = prefs.getBoolean(KEY_WAKE_WORD_ENABLED, false),
        wakeWordPhrase = prefs.getString(KEY_WAKE_WORD_PHRASE, SettingsPrefsSnapshot.DEFAULT_WAKE_WORD)
            ?.ifBlank { SettingsPrefsSnapshot.DEFAULT_WAKE_WORD }
            ?: SettingsPrefsSnapshot.DEFAULT_WAKE_WORD,
        overlayHudEnabled = prefs.getBoolean(KEY_OVERLAY_HUD_ENABLED, false),
        autoDraftsEnabled = prefs.getBoolean(KEY_AUTO_DRAFTS_ENABLED, false),
        proactiveEnabled = prefs.getBoolean(KEY_PROACTIVE_ENABLED, false),
        proactiveThermalEnabled = prefs.getBoolean(KEY_PROACTIVE_THERMAL, true),
        proactiveIdleGreetingEnabled = prefs.getBoolean(KEY_PROACTIVE_IDLE, false),
        proactiveReflectionEnabled = prefs.getBoolean(KEY_PROACTIVE_REFLECTION, false),
        expKvCacheEnabled = prefs.getBoolean(KEY_EXP_KV_CACHE, false),
        expAggressiveTrimEnabled = prefs.getBoolean(KEY_EXP_AGGRESSIVE_TRIM, false),
    )

    fun save(snapshot: SettingsPrefsSnapshot) {
        prefs.edit()
            .putBoolean(KEY_VOICE_INPUT_ENABLED, snapshot.voiceInputEnabled)
            .putBoolean(KEY_SYSTEM_PROMPT_ENABLED, snapshot.systemPromptEnabled)
            .putString(KEY_SYSTEM_PROMPT_TEXT, snapshot.systemPromptText)
            .putBoolean(KEY_AGENTS_MD_ENABLED, snapshot.agentsMdEnabled)
            .putString(KEY_AGENTS_MD_FILE_NAME, snapshot.agentsMdFileName)
            .putString(KEY_AGENTS_MD_CONTENT, snapshot.agentsMdContent.take(MAX_STORED_AGENTS_CHARS))
            .putBoolean(KEY_CHAT_CONTEXT_ENABLED, snapshot.chatContextEnabled)
            .putBoolean(KEY_WAKE_WORD_ENABLED, snapshot.wakeWordEnabled)
            .putString(KEY_WAKE_WORD_PHRASE, snapshot.wakeWordPhrase.trim().ifBlank { SettingsPrefsSnapshot.DEFAULT_WAKE_WORD })
            .putBoolean(KEY_OVERLAY_HUD_ENABLED, snapshot.overlayHudEnabled)
            .putBoolean(KEY_AUTO_DRAFTS_ENABLED, snapshot.autoDraftsEnabled)
            .putBoolean(KEY_PROACTIVE_ENABLED, snapshot.proactiveEnabled)
            .putBoolean(KEY_PROACTIVE_THERMAL, snapshot.proactiveThermalEnabled)
            .putBoolean(KEY_PROACTIVE_IDLE, snapshot.proactiveIdleGreetingEnabled)
            .putBoolean(KEY_PROACTIVE_REFLECTION, snapshot.proactiveReflectionEnabled)
            .putBoolean(KEY_EXP_KV_CACHE, snapshot.expKvCacheEnabled)
            .putBoolean(KEY_EXP_AGGRESSIVE_TRIM, snapshot.expAggressiveTrimEnabled)
            .apply()
    }

    fun applyRecommendedDefaults(current: SettingsPrefsSnapshot): SettingsPrefsSnapshot {
        return current.copy(
            voiceInputEnabled = true,
            systemPromptEnabled = true,
            agentsMdEnabled = current.agentsMdContent.isNotBlank(),
            chatContextEnabled = true,
            wakeWordEnabled = false,
            overlayHudEnabled = false,
            autoDraftsEnabled = false,
            proactiveEnabled = false,
            expKvCacheEnabled = false,
            expAggressiveTrimEnabled = false,
        ).also(::save)
    }

    fun disableAllExperimental(current: SettingsPrefsSnapshot): SettingsPrefsSnapshot {
        return current.copy(
            autoDraftsEnabled = false,
            expKvCacheEnabled = false,
            expAggressiveTrimEnabled = false,
        ).also(::save)
    }

    companion object {
        private const val PREFS_NAME = "sovereign_shell_s_ui_settings"
        private const val MAX_STORED_AGENTS_CHARS = 32_000
        private const val KEY_VOICE_INPUT_ENABLED = "voice_input_enabled"
        private const val KEY_SYSTEM_PROMPT_ENABLED = "system_prompt_enabled"
        private const val KEY_SYSTEM_PROMPT_TEXT = "system_prompt_text"
        private const val KEY_AGENTS_MD_ENABLED = "agents_md_enabled"
        private const val KEY_AGENTS_MD_FILE_NAME = "agents_md_file_name"
        private const val KEY_AGENTS_MD_CONTENT = "agents_md_content"
        private const val KEY_CHAT_CONTEXT_ENABLED = "chat_context_enabled"
        private const val KEY_WAKE_WORD_ENABLED = "wake_word_enabled"
        private const val KEY_WAKE_WORD_PHRASE = "wake_word_phrase"
        private const val KEY_OVERLAY_HUD_ENABLED = "overlay_hud_enabled"
        private const val KEY_AUTO_DRAFTS_ENABLED = "auto_drafts_enabled"
        private const val KEY_PROACTIVE_ENABLED = "proactive_enabled"
        private const val KEY_PROACTIVE_THERMAL = "proactive_thermal_enabled"
        private const val KEY_PROACTIVE_IDLE = "proactive_idle_enabled"
        private const val KEY_PROACTIVE_REFLECTION = "proactive_reflection_enabled"
        private const val KEY_EXP_KV_CACHE = "exp_kv_cache_enabled"
        private const val KEY_EXP_AGGRESSIVE_TRIM = "exp_aggressive_trim_enabled"
    }
}
