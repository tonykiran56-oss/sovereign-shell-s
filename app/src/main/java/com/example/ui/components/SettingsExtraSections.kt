package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.model.ChatMode
import com.example.model.ConflictResolutionMode
import com.example.model.ModelSpec
import com.example.ui.theme.BioluminescentCyan
import com.example.ui.theme.EmeraldReady
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TitaniumBorder
import com.example.viewmodel.MemoryUiState

@Composable
fun PromptSettingsSectionBody(
    activeMode: ChatMode,
    systemPrompt: String,
    injectRagContext: Boolean,
    lastRagChunkCount: Int,
    isGenerating: Boolean,
    onSystemPromptChange: (String) -> Unit,
    onClearSystemPrompt: () -> Unit,
) {
    val genConfig = activeMode.generationConfig

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Дополнительный системный промт (только режим «Телефон»). В режиме ПК отправляется только введённый текст без промта и памяти.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
        )

        OutlinedTextField(
            value = systemPrompt,
            onValueChange = onSystemPromptChange,
            enabled = !isGenerating,
            label = { Text("Системный промт") },
            placeholder = { Text("Например: отвечай кратко и по делу.", color = TextMuted) },
            minLines = 3,
            maxLines = 6,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = BioluminescentCyan,
                unfocusedBorderColor = TitaniumBorder,
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary,
                focusedContainerColor = Color(0xFF070B11),
                unfocusedContainerColor = Color(0xFF070B11),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_system_prompt_input"),
        )

        if (systemPrompt.isNotBlank()) {
            OutlinedButton(
                onClick = onClearSystemPrompt,
                enabled = !isGenerating,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, TitaniumBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("settings_clear_system_prompt_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(text = "Очистить промт", color = TextSecondary)
            }
        }

        Surface(
            color = Color(0xFF070B11),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, TitaniumBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "Параметры режима «${activeMode.label}»",
                    style = MaterialTheme.typography.labelMedium,
                    color = BioluminescentCyan,
                )
                InfoKeyValueRow(
                    key = "Рассуждения",
                    value = if (genConfig.enableThinking) "вкл. (${genConfig.thinkingTokenBudget} ток.)" else "выкл.",
                )
                InfoKeyValueRow(
                    key = "Лимит ответа",
                    value = "${genConfig.maxOutputToken} ток.",
                )
                InfoKeyValueRow(
                    key = "Память (RAG)",
                    value = when {
                        !injectRagContext -> "выкл."
                        lastRagChunkCount > 0 -> "вкл. (последний: $lastRagChunkCount)"
                        else -> "вкл."
                    },
                )
            }
        }
    }
}

@Composable
fun MemorySettingsSectionBody(
    memoryState: MemoryUiState,
    injectRagContext: Boolean,
    onToggleInjectRag: () -> Unit,
    onSelectConflictMode: (ConflictResolutionMode) -> Unit,
    onSyncMemory: () -> Unit,
    onReindexHelp: () -> Unit,
    onOpenMemoryScreen: () -> Unit,
) {
    val stagingCount = remember(memoryState.memoryEntries) {
        memoryState.memoryEntries.count { it.isStaging }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            color = Color(0xFF070B11),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, TitaniumBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                InfoKeyValueRow(
                    key = "База SQLite",
                    value = if (memoryState.fts5Ready) "FTS5 + BM25" else "Fallback",
                )
                InfoKeyValueRow(
                    key = "Записей всего",
                    value = "${memoryState.memoryEntries.size} (staging: $stagingCount)",
                )
                InfoKeyValueRow(
                    key = "Блоков справки RAG",
                    value = memoryState.ragChunkCount.toString(),
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
            ) {
                Text(
                    text = "Подмешивать память (RAG)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary,
                )
                Text(
                    text = "Только проверенные записи и только в режиме «Телефон».",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
            Switch(
                checked = injectRagContext,
                onCheckedChange = { onToggleInjectRag() },
                modifier = Modifier.testTag("settings_rag_toggle_switch"),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Конфликты при ручной синхронизации с ПК",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ConflictResolutionMode.entries.forEach { mode ->
                    val selected = memoryState.memoryConflictMode == mode
                    Surface(
                        onClick = { onSelectConflictMode(mode) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) BioluminescentCyan.copy(alpha = 0.14f) else Color(0xFF070B11),
                        border = BorderStroke(
                            1.dp,
                            if (selected) BioluminescentCyan.copy(alpha = 0.55f) else TitaniumBorder,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("settings_conflict_mode_${mode.name.lowercase()}"),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 6.dp),
                        ) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) BioluminescentCyan else TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        memoryState.memorySyncStatus?.let { status ->
            Text(
                text = status,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                modifier = Modifier.testTag("settings_memory_sync_status"),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onSyncMemory,
                enabled = !memoryState.isSyncingMemory,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, TitaniumBorder),
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("settings_sync_memory_button"),
            ) {
                if (memoryState.isSyncingMemory) {
                    CircularProgressIndicator(
                        color = BioluminescentCyan,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Sync,
                        contentDescription = null,
                        tint = BioluminescentCyan,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Синхронизация",
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            OutlinedButton(
                onClick = onReindexHelp,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, TitaniumBorder),
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("settings_reindex_help_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.MenuBook,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Справка S",
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Button(
            onClick = onOpenMemoryScreen,
            colors = ButtonDefaults.buttonColors(
                containerColor = BioluminescentCyan,
                contentColor = Color(0xFF001C22),
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("settings_open_memory_screen_button"),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(text = "Открыть экран памяти")
        }
    }
}

@Composable
fun AboutSettingsSectionBody(
    catalog: List<ModelSpec>,
    onCopyAboutReport: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            color = Color(0xFF070B11),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, TitaniumBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                InfoKeyValueRow(key = "Приложение", value = "Sovereign Shell S")
                InfoKeyValueRow(
                    key = "Версия",
                    value = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                )
                InfoKeyValueRow(key = "Исполнение", value = "LiteRT-LM (on-device)")
            }
        }

        Surface(
            color = Color(0xFF070B11),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, TitaniumBorder),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("about_licenses_card"),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "Лицензии моделей",
                    style = MaterialTheme.typography.labelMedium,
                    color = BioluminescentCyan,
                )
                catalog.forEach { spec ->
                    InfoKeyValueRow(key = spec.displayName, value = spec.license)
                }

                HorizontalDivider(
                    color = TitaniumBorder,
                    modifier = Modifier.padding(vertical = 4.dp),
                )

                Text(
                    text = "Лицензии компонентов",
                    style = MaterialTheme.typography.labelMedium,
                    color = BioluminescentCyan,
                )
                InfoKeyValueRow(key = "LiteRT-LM Android (0.20.0)", value = "Apache-2.0")
                InfoKeyValueRow(key = "Jetpack Compose / AndroidX", value = "Apache-2.0")
                InfoKeyValueRow(key = "Material 3 & Icons", value = "Apache-2.0")
                InfoKeyValueRow(key = "Kotlin Coroutines (1.10.2)", value = "Apache-2.0")
                InfoKeyValueRow(key = "OkHttp (4.10.0)", value = "Apache-2.0")
                InfoKeyValueRow(key = "Vosk (офлайн STT, по запросу)", value = "Apache-2.0")
            }
        }

        Button(
            onClick = onCopyAboutReport,
            colors = ButtonDefaults.buttonColors(
                containerColor = BioluminescentCyan,
                contentColor = Color(0xFF001C22),
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("about_copy_report_button"),
        ) {
            Icon(
                imageVector = Icons.Outlined.ContentCopy,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(text = "Копировать отчёт")
        }

        Text(
            text = "В отчёт входят только версия, устройство, Android, модель и режим CPU/GPU — без токена, адреса ПК, переписки и памяти.",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
        )
    }
}

@Composable
private fun InfoKeyValueRow(
    key: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = key,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
        )
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(ObsidianSurface)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 11.sp,
                ),
                color = EmeraldReady.copy(alpha = 0.90f),
                maxLines = 1,
            )
        }
    }
}
