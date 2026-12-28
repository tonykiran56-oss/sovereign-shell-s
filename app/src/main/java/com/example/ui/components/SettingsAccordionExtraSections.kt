package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.ui.screens.SettingsPrefsSnapshot
import com.example.ui.theme.BioluminescentCyan
import com.example.ui.theme.CrimsonOffline
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TitaniumBorder

@Composable
fun ProactiveAccordionContent(
    prefs: SettingsPrefsSnapshot,
    onUpdatePrefs: (SettingsPrefsSnapshot) -> Unit,
) {
    SettingsToggleRow(
        title = "Про-актив (автономные уведомления)",
        subtitle = "По умолчанию выключено. При выключении триггеры не работают.",
        checked = prefs.proactiveEnabled,
        onCheckedChange = { onUpdatePrefs(prefs.copy(proactiveEnabled = it)) },
        testTag = "toggle_proactive_master",
    )

    HorizontalDivider(color = TitaniumBorder)

    SettingsToggleRow(
        title = "Мониторинг нагрева и заряда",
        subtitle = "Предупреждение при перегреве или низком заряде батареи",
        checked = prefs.proactiveThermalEnabled,
        enabled = prefs.proactiveEnabled,
        onCheckedChange = { onUpdatePrefs(prefs.copy(proactiveThermalEnabled = it)) },
        testTag = "toggle_proactive_thermal",
    )

    SettingsToggleRow(
        title = "Приветствие после перерыва",
        subtitle = "Краткая сводка после долгого простоя (> 3–6 ч)",
        checked = prefs.proactiveIdleGreetingEnabled,
        enabled = prefs.proactiveEnabled,
        onCheckedChange = { onUpdatePrefs(prefs.copy(proactiveIdleGreetingEnabled = it)) },
        testTag = "toggle_proactive_idle",
    )

    SettingsToggleRow(
        title = "Фоновая рефлексия памяти на зарядке",
        subtitle = "Подготовка заметок в memory.db только при зарядке и низкой температуре",
        checked = prefs.proactiveReflectionEnabled,
        enabled = prefs.proactiveEnabled,
        onCheckedChange = { onUpdatePrefs(prefs.copy(proactiveReflectionEnabled = it)) },
        testTag = "toggle_proactive_reflection",
    )

    Text(
        text = "Настройки сохраняются локально. Фоновый планировщик будет активирован в следующем этапе.",
        style = MaterialTheme.typography.labelSmall,
        color = TextMuted,
    )
}

@Composable
fun ExperimentalAccordionContent(
    prefs: SettingsPrefsSnapshot,
    onUpdatePrefs: (SettingsPrefsSnapshot) -> Unit,
    onDisableAll: () -> Unit,
) {
    SettingsToggleRow(
        title = "Авто-черновики памяти (бета)",
        subtitle = "Карантин STAGING для автоматически выделенных фактов",
        checked = prefs.autoDraftsEnabled,
        onCheckedChange = { onUpdatePrefs(prefs.copy(autoDraftsEnabled = it)) },
        testTag = "toggle_exp_auto_drafts",
    )

    SettingsToggleRow(
        title = "Расширенный KV-кэш",
        subtitle = "Экспериментальная опция для длинных сессий LiteRT",
        checked = prefs.expKvCacheEnabled,
        onCheckedChange = { onUpdatePrefs(prefs.copy(expKvCacheEnabled = it)) },
        testTag = "toggle_exp_kv_cache",
    )

    SettingsToggleRow(
        title = "Агрессивная обрезка контекста",
        subtitle = "Сжимает историю раньше при приближении к лимиту окна",
        checked = prefs.expAggressiveTrimEnabled,
        onCheckedChange = { onUpdatePrefs(prefs.copy(expAggressiveTrimEnabled = it)) },
        testTag = "toggle_exp_trim",
    )

    OutlinedButton(
        onClick = onDisableAll,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, CrimsonOffline.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("disable_all_experimental_button"),
    ) {
        Text("Отключить все экспериментальные", color = CrimsonOffline)
    }
}

@Composable
fun AboutAccordionContent(
    onCopyDiagnostics: () -> Unit,
) {
    var showLicensesDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF090D14))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "Sovereign Shell S (LiteRT Edition)",
            style = MaterialTheme.typography.titleSmall,
            color = TextPrimary,
        )
        Text(
            text = "Версия: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
            color = TextSecondary,
        )
        Text(
            text = "Движок: LiteRT-LM 0.20.0 · ABI arm64-v8a",
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
            color = TextSecondary,
        )
        Text(
            text = "Лицензия проекта: Apache-2.0",
            style = MaterialTheme.typography.labelSmall,
            color = BioluminescentCyan,
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedButton(
            onClick = { showLicensesDialog = true },
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, TitaniumBorder),
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("open_licenses_button"),
        ) {
            Icon(Icons.Rounded.Gavel, contentDescription = null, modifier = Modifier.size(16.dp), tint = TextPrimary)
            Spacer(Modifier.width(6.dp))
            Text("Лицензии", color = TextPrimary, maxLines = 1)
        }

        Button(
            onClick = onCopyDiagnostics,
            colors = ButtonDefaults.buttonColors(
                containerColor = BioluminescentCyan,
                contentColor = Color(0xFF001C22),
            ),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("copy_diagnostics_button"),
        ) {
            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Отчёт", maxLines = 1)
        }
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(top = 2.dp),
    ) {
        Icon(Icons.Rounded.Shield, contentDescription = null, modifier = Modifier.size(14.dp), tint = TextMuted)
        Text(
            text = "Диагностический отчёт не содержит Bearer-токены и секреты.",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = TextMuted,
        )
    }

    if (showLicensesDialog) {
        AlertDialog(
            onDismissRequest = { showLicensesDialog = false },
            containerColor = ObsidianSurface,
            title = { Text("THIRD_PARTY_LICENSES.md", color = TextPrimary) },
            text = {
                Text(
                    text = THIRD_PARTY_LICENSES_TEXT,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = JetBrainsMonoFamily,
                        lineHeight = 16.sp,
                    ),
                    color = TextSecondary,
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(onClick = { showLicensesDialog = false }, modifier = Modifier.height(48.dp)) {
                    Text("Закрыть", color = BioluminescentCyan)
                }
            },
        )
    }
}

private const val THIRD_PARTY_LICENSES_TEXT = """
• LiteRT-LM Android (0.20.0) — Apache License 2.0
• Gemma 4 E2B IT / Qwen 3.5 0.8B — Apache License 2.0 (по каталогу моделей)
• Jetpack Compose / Material 3 / AndroidX — Apache License 2.0
• Kotlin Coroutines — Apache License 2.0
• OkHttp (4.10.0) — Apache License 2.0
• Vosk Speech Recognition — Apache License 2.0 (нативная libvosk.so не включена в репозиторий)
• SQLite FTS5 — Public Domain
• Robolectric (4.16.1, test) — MIT License
"""
