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
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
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
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material3.LinearProgressIndicator
import com.example.BuildConfig
import com.example.engine.EmbeddingGemmaPrompts
import com.example.model.ByteFormatter
import com.example.model.ChatMode
import com.example.model.ConflictResolutionMode
import com.example.model.ModelSpec
import com.example.model.ModelTransferState
import com.example.data.AgentsMdLoader
import com.example.ui.theme.AmberWarmup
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
    agentsMdEnabled: Boolean = false,
    agentsMdFolderName: String? = null,
    agentsMdContentLength: Int = 0,
    agentsMdTruncated: Boolean = false,
    agentsMdStatusMessage: String? = null,
    autoCompressEnabled: Boolean = true,
    onSystemPromptChange: (String) -> Unit,
    onClearSystemPrompt: () -> Unit,
    onToggleAgentsMd: () -> Unit = {},
    onChooseAgentsFolder: () -> Unit = {},
    onClearAgentsFolder: () -> Unit = {},
    onToggleAutoCompress: () -> Unit = {},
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

        HorizontalDivider(color = TitaniumBorder)

        // Stage R5.1: AGENTS.md toggle + SAF folder picker + status/truncation/error hint
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        text = "AGENTS.md",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                    )
                    Text(
                        text = "Правила из папки (до ${AgentsMdLoader.MAX_AGENTS_CHARS} симв.) для режима «Телефон».",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
                Switch(
                    checked = agentsMdEnabled,
                    onCheckedChange = { onToggleAgentsMd() },
                    enabled = !isGenerating,
                    modifier = Modifier.testTag("settings_agents_md_toggle"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onChooseAgentsFolder,
                    enabled = !isGenerating,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, TitaniumBorder),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("settings_agents_md_pick_folder_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FolderOpen,
                        contentDescription = null,
                        tint = BioluminescentCyan,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = agentsMdFolderName ?: "Выбрать папку",
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (!agentsMdFolderName.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = onClearAgentsFolder,
                        enabled = !isGenerating,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, TitaniumBorder),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("settings_agents_md_clear_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "Убрать папку AGENTS.md",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            if (!agentsMdStatusMessage.isNullOrBlank()) {
                val hintColor = when {
                    agentsMdTruncated -> AmberWarmup
                    agentsMdEnabled && agentsMdContentLength > 0 -> EmeraldReady
                    else -> AmberWarmup
                }
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_agents_md_status"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Description,
                        contentDescription = null,
                        tint = hintColor,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(16.dp),
                    )
                    Text(
                        text = agentsMdStatusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = hintColor,
                    )
                }
            }
        }

        HorizontalDivider(color = TitaniumBorder)

        // Stage R5.1: Auto context compression at 75%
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
                    text = "Сжатие контекста: авто при 75%",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary,
                )
                Text(
                    text = "Старые сообщения заменяются для модели сводкой, последние 4 остаются дословно. Выкл. — обычная обрезка.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
            Switch(
                checked = autoCompressEnabled,
                onCheckedChange = { onToggleAutoCompress() },
                enabled = !isGenerating,
                modifier = Modifier.testTag("settings_auto_compress_toggle"),
            )
        }
    }
}

@Composable
fun MemorySettingsSectionBody(
    memoryState: MemoryUiState,
    injectRagContext: Boolean,
    readmeIndexingEnabled: Boolean = true,
    onToggleInjectRag: () -> Unit,
    onToggleReadmeIndexing: () -> Unit = {},
    onSelectConflictMode: (ConflictResolutionMode) -> Unit,
    onSyncMemory: () -> Unit,
    onReindexHelp: () -> Unit,
    onOpenMemoryScreen: () -> Unit,
    onDownloadEmbeddingModel: () -> Unit = {},
    onCancelEmbeddingDownload: () -> Unit = {},
    onDeleteEmbeddingModel: () -> Unit = {},
    onStartEmbeddingIndex: () -> Unit = {},
    onCancelEmbeddingIndex: () -> Unit = {},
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
                    value = if (memoryState.fts5Ready) "FTS5 + BM25" else "Okapi BM25 (Kotlin)",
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

        // Stage R5.1: README indexing toggle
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
                    text = "Индексация README",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary,
                )
                Text(
                    text = "Вкл. — ответы на «как ты работаешь» по справке S. Выкл. — README убран из поиска, остальная память не тронута.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
            Switch(
                checked = readmeIndexingEnabled,
                onCheckedChange = { onToggleReadmeIndexing() },
                modifier = Modifier.testTag("settings_readme_indexing_toggle"),
            )
        }

        // Stage 6.4: Hybrid RAG (EmbeddingGemma 2 Text 270M + BM25 RRF)
        HybridRagEmbeddingCard(
            memoryState = memoryState,
            onDownloadModel = onDownloadEmbeddingModel,
            onCancelDownload = onCancelEmbeddingDownload,
            onDeleteModel = onDeleteEmbeddingModel,
            onStartIndex = onStartEmbeddingIndex,
            onCancelIndex = onCancelEmbeddingIndex,
        )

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
                InfoKeyValueRow(
                    key = EmbeddingGemmaPrompts.MODEL_SPEC.displayName,
                    value = EmbeddingGemmaPrompts.MODEL_SPEC.license,
                )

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
                InfoKeyValueRow(key = "Inter", value = "SIL OFL 1.1")
                InfoKeyValueRow(key = "JetBrains Mono", value = "SIL OFL 1.1")
                InfoKeyValueRow(key = "Space Grotesk", value = "SIL OFL 1.1")
                Text(
                    text = "Sovereign Shell S: Apache-2.0",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.sp,
                    ),
                    color = EmeraldReady.copy(alpha = 0.90f),
                    modifier = Modifier.padding(top = 2.dp),
                )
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
private fun HybridRagEmbeddingCard(
    memoryState: MemoryUiState,
    onDownloadModel: () -> Unit,
    onCancelDownload: () -> Unit,
    onDeleteModel: () -> Unit,
    onStartIndex: () -> Unit,
    onCancelIndex: () -> Unit,
) {
    val idxState = memoryState.embeddingIndexState
    val transfer = memoryState.embeddingTransferState
    val isDownloading = transfer is ModelTransferState.Downloading ||
        transfer is ModelTransferState.Verifying ||
        transfer is ModelTransferState.CheckingSpace
    val modelReady = memoryState.embeddingModelDownloaded

    Surface(
        color = Color(0xFF070B11),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            1.dp,
            if (modelReady && idxState.indexedCount > 0) BioluminescentCyan.copy(alpha = 0.45f) else TitaniumBorder,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hybrid_rag_card"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Memory,
                    contentDescription = null,
                    tint = if (modelReady) BioluminescentCyan else TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Гибридный RAG (RRF)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                    )
                    Text(
                        text = "EmbeddingGemma 2 Text 270M • ${ByteFormatter.formatBytes(EmbeddingGemmaPrompts.MODEL_SIZE_BYTES)} • 256d • rev ${EmbeddingGemmaPrompts.MODEL_REVISION.take(7)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            InfoKeyValueRow(
                key = "Модель эмбеддингов",
                value = when {
                    isDownloading -> "загрузка..."
                    modelReady -> ByteFormatter.formatBytes(memoryState.embeddingModelSizeBytes)
                    else -> "не скачана"
                },
            )
            InfoKeyValueRow(
                key = "Векторы в memory.db",
                value = "${idxState.indexedCount} / ${idxState.totalVerifiedCount}",
            )
            InfoKeyValueRow(
                key = "Версия индекса",
                value = idxState.modelVersion.ifBlank { EmbeddingGemmaPrompts.MODEL_VERSION },
            )

            if (transfer is ModelTransferState.Downloading) {
                val ratio = if (transfer.totalBytes > 0L) {
                    (transfer.downloadedBytes.toFloat() / transfer.totalBytes.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
                LinearProgressIndicator(
                    progress = { ratio },
                    color = BioluminescentCyan,
                    trackColor = ObsidianSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .testTag("embedding_download_progress"),
                )
            } else if (transfer is ModelTransferState.Verifying) {
                LinearProgressIndicator(
                    progress = { transfer.progressFraction.coerceIn(0f, 1f) },
                    color = EmeraldReady,
                    trackColor = ObsidianSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                )
            }

            if (idxState.isRunning) {
                LinearProgressIndicator(
                    progress = { idxState.progress },
                    color = BioluminescentCyan,
                    trackColor = ObsidianSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .testTag("embedding_index_progress"),
                )
            }

            val statusText = when {
                transfer is ModelTransferState.Error -> transfer.message
                idxState.statusMessage != null -> idxState.statusMessage
                !modelReady -> "Без модели работает прежний BM25. Staging исключён из поиска."
                idxState.indexedCount == 0 -> "Нажмите «Индексировать», чтобы построить векторы проверенных записей."
                else -> "Активно слияние BM25 + косинус (RRF). Staging исключён."
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = if (transfer is ModelTransferState.Error || idxState.lastError != null) AmberWarmup else TextSecondary,
                modifier = Modifier.testTag("embedding_status_text"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    isDownloading -> {
                        OutlinedButton(
                            onClick = onCancelDownload,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, AmberWarmup.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("embedding_cancel_download_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = null,
                                tint = AmberWarmup,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(text = "Отменить", color = AmberWarmup, maxLines = 1)
                        }
                    }
                    !modelReady -> {
                        OutlinedButton(
                            onClick = onDownloadModel,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, BioluminescentCyan.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("embedding_download_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Download,
                                contentDescription = null,
                                tint = BioluminescentCyan,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Скачать (${ByteFormatter.formatBytes(EmbeddingGemmaPrompts.MODEL_SIZE_BYTES)})",
                                color = TextPrimary,
                                maxLines = 1,
                            )
                        }
                    }
                    else -> {
                        if (idxState.isRunning) {
                            OutlinedButton(
                                onClick = onCancelIndex,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, AmberWarmup.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("embedding_cancel_index_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = null,
                                    tint = AmberWarmup,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(text = "Отменить", color = AmberWarmup, maxLines = 1)
                            }
                        } else {
                            OutlinedButton(
                                onClick = onStartIndex,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, BioluminescentCyan.copy(alpha = 0.55f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("embedding_start_index_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Sync,
                                    contentDescription = null,
                                    tint = BioluminescentCyan,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(text = "Индексировать", color = TextPrimary, maxLines = 1)
                            }
                        }
                        OutlinedButton(
                            onClick = onDeleteModel,
                            enabled = !idxState.isRunning,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, TitaniumBorder),
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("embedding_delete_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Удалить модель эмбеддингов",
                                tint = TextSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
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
