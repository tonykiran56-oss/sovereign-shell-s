package com.example.ui.components

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.ConflictResolutionMode
import com.example.model.ContextBudgetManager
import com.example.model.MemoryConflict
import com.example.model.MemoryEntry
import com.example.ui.screens.SettingsPrefsSnapshot
import com.example.ui.theme.AmberWarmup
import com.example.ui.theme.BioluminescentCyan
import com.example.ui.theme.CrimsonOffline
import com.example.ui.theme.EmeraldReady
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TitaniumBorder
import com.example.viewmodel.ConflictChoice
import com.example.viewmodel.MemoryUiState

private const val MAX_TEXT_IMPORT_BYTES = 1_024 * 1_024 // 1 MB safety cap

fun readTextDocumentFromUri(context: Context, uri: Uri): Pair<String, String>? {
    val resolver = context.contentResolver
    val name = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "document.txt"

    val content = runCatching {
        resolver.openInputStream(uri)?.use { stream ->
            val bytes = stream.readNBytesCompat(MAX_TEXT_IMPORT_BYTES)
            String(bytes, Charsets.UTF_8)
        }
    }.getOrNull() ?: return null

    return name to content
}

private fun java.io.InputStream.readNBytesCompat(maxBytes: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8192)
    var total = 0
    while (total < maxBytes) {
        val toRead = minOf(buf.size, maxBytes - total)
        val n = read(buf, 0, toRead)
        if (n <= 0) break
        out.write(buf, 0, n)
        total += n
    }
    return out.toByteArray()
}

@Composable
fun SettingsAccordionCard(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    testTag: String,
    badge: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .obsidianBevel(cornerRadius = 14.dp)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 54.dp)
                .clickable(onClick = onToggle)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!badge.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFF090E14))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 10.sp,
                            ),
                            color = TextSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
            Icon(
                imageVector = if (expanded) {
                    Icons.Rounded.KeyboardArrowDown
                } else {
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight
                },
                contentDescription = if (expanded) "Свернуть" else "Раскрыть",
                tint = if (expanded) BioluminescentCyan else TextSecondary,
                modifier = Modifier.size(22.dp),
            )
        }

        // Crisp cyan accent bar under expanded header (matches reference screenshot)
        AnimatedVisibility(visible = expanded) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .height(1.dp)
                        .background(TitaniumBorder),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.End)
                        .padding(end = 16.dp)
                        .width(36.dp)
                        .height(2.dp)
                        .background(BioluminescentCyan.copy(alpha = 0.85f)),
                )
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
    }
}

@Composable
fun SettingsToggleRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) TextPrimary else TextMuted,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF001C22),
                checkedTrackColor = BioluminescentCyan,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = Color(0xFF1A2230),
            ),
            modifier = Modifier.testTag(testTag),
        )
    }
}

@Composable
fun PromptAccordionSectionContent(
    prefs: SettingsPrefsSnapshot,
    injectRagContext: Boolean,
    lastRagChunkCount: Int,
    ragChunkCountInDb: Int,
    onUpdatePrefs: (SettingsPrefsSnapshot) -> Unit,
    onToggleRag: () -> Unit,
    onPickAgentsFile: () -> Unit,
    onPickRagFile: () -> Unit,
    onReindexHelp: () -> Unit,
) {
    val systemTokens = if (prefs.systemPromptEnabled) {
        ContextBudgetManager.estimateTokens(prefs.systemPromptText)
    } else {
        0
    }
    val agentsTokens = if (prefs.agentsMdEnabled && prefs.agentsMdContent.isNotBlank()) {
        ContextBudgetManager.estimateTokens(prefs.agentsMdContent)
    } else {
        0
    }
    val totalBudget = systemTokens + agentsTokens

    // Live token budget strip
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF090D14))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "Системный бюджет",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
        )
        Text(
            text = "~$totalBudget tok (sys $systemTokens · AGENTS $agentsTokens)",
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
            color = if (totalBudget > 600) AmberWarmup else BioluminescentCyan,
        )
    }

    SettingsToggleRow(
        title = "Системный промпт",
        subtitle = "Базовые инструкции поведения борта",
        checked = prefs.systemPromptEnabled,
        onCheckedChange = { onUpdatePrefs(prefs.copy(systemPromptEnabled = it)) },
        testTag = "toggle_system_prompt",
    )

    OutlinedTextField(
        value = prefs.systemPromptText,
        onValueChange = { onUpdatePrefs(prefs.copy(systemPromptText = it)) },
        label = { Text("Инструкции") },
        minLines = 2,
        maxLines = 4,
        enabled = prefs.systemPromptEnabled,
        colors = obsidianTextFieldColors(),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("system_prompt_input"),
    )

    HorizontalDivider(color = TitaniumBorder)

    SettingsToggleRow(
        title = "Правила агента (AGENTS.md)",
        subtitle = if (prefs.agentsMdFileName != null) {
            "${prefs.agentsMdFileName} · ~${ContextBudgetManager.estimateTokens(prefs.agentsMdContent)} tok"
        } else {
            "Файл не выбран"
        },
        checked = prefs.agentsMdEnabled,
        onCheckedChange = { onUpdatePrefs(prefs.copy(agentsMdEnabled = it)) },
        testTag = "toggle_agents_md",
    )

    OutlinedButton(
        onClick = onPickAgentsFile,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, TitaniumBorder),
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("pick_agents_md_button"),
    ) {
        Icon(
            imageVector = Icons.Rounded.Description,
            contentDescription = null,
            tint = BioluminescentCyan,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (prefs.agentsMdFileName == null) "Выбрать AGENTS.md" else "Заменить AGENTS.md",
            color = TextPrimary,
        )
    }

    HorizontalDivider(color = TitaniumBorder)

    SettingsToggleRow(
        title = "Контекст memory.db (RAG)",
        subtitle = "Блоков в базе: $ragChunkCountInDb · последний запрос: $lastRagChunkCount",
        checked = injectRagContext,
        onCheckedChange = { if (it != injectRagContext) onToggleRag() },
        testTag = "toggle_rag_in_settings",
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedButton(
            onClick = onReindexHelp,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, TitaniumBorder),
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("settings_reindex_readme_button"),
        ) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp), tint = TextPrimary)
            Spacer(Modifier.width(6.dp))
            Text("Справка", color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }

        OutlinedButton(
            onClick = onPickRagFile,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, TitaniumBorder),
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("settings_index_file_button"),
        ) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp), tint = BioluminescentCyan)
            Spacer(Modifier.width(6.dp))
            Text("Файл RAG", color = BioluminescentCyan, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

    SettingsToggleRow(
        title = "Контекст истории чата",
        subtitle = "При выключении запросы обрабатываются изолированно",
        checked = prefs.chatContextEnabled,
        onCheckedChange = { onUpdatePrefs(prefs.copy(chatContextEnabled = it)) },
        testTag = "toggle_chat_history_context",
    )
}

@Composable
fun MemoryAccordionSectionContent(
    uiState: MemoryUiState,
    autoDraftsEnabled: Boolean,
    onToggleAutoDrafts: (Boolean) -> Unit,
    onSyncMemory: () -> Unit,
    onSelectConflictMode: (ConflictResolutionMode) -> Unit,
    onResolveConflict: (String, ConflictChoice) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onAddMemoryNote: (String, String, Boolean) -> Unit,
    onConfirmStaging: (String) -> Unit,
    onDeleteStaging: (String) -> Unit,
    onDeleteEntry: (String) -> Unit,
    onRunGc: () -> Unit,
) {
    var showAddDialog by remember { mutableStateOf(false) }

    val stagingEntries = remember(uiState.displayedEntries) {
        uiState.displayedEntries.filter { it.isStaging }
    }
    val verifiedEntries = remember(uiState.displayedEntries) {
        uiState.displayedEntries.filter { !it.isStaging }.take(8)
    }

    // Manual Sync row
    Button(
        onClick = onSyncMemory,
        enabled = !uiState.isSyncingMemory,
        colors = ButtonDefaults.buttonColors(
            containerColor = BioluminescentCyan,
            contentColor = Color(0xFF001C22),
        ),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("settings_sync_memory_button"),
    ) {
        if (uiState.isSyncingMemory) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = Color(0xFF001C22),
            )
            Spacer(Modifier.width(8.dp))
            Text("Синхронизация…")
        } else {
            Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Синхронизировать с ПК")
        }
    }

    val summary = uiState.lastSyncSummary
    if (summary != null) {
        Text(
            text = "Получено: ${summary.received} · Отправлено: ${summary.sent} · Конфликтов: ${summary.conflicts}",
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
            color = EmeraldReady,
            modifier = Modifier.testTag("settings_memory_sync_summary"),
        )
    } else if (!uiState.memorySyncStatus.isNullOrBlank()) {
        Text(
            text = uiState.memorySyncStatus,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
        )
    }

    // Conflict resolution strategy selector
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val modes = listOf(
            ConflictResolutionMode.LAST_WRITE_WINS to "LWW",
            ConflictResolutionMode.MANUAL to "Выбор",
        )
        modes.forEach { (mode, label) ->
            val selected = uiState.memoryConflictMode == mode
            Surface(
                onClick = { onSelectConflictMode(mode) },
                shape = RoundedCornerShape(8.dp),
                color = if (selected) BioluminescentCyan.copy(alpha = 0.14f) else Color(0xFF090D14),
                border = BorderStroke(1.dp, if (selected) BioluminescentCyan else TitaniumBorder),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("settings_conflict_mode_${mode.name.lowercase()}"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = if (mode == ConflictResolutionMode.LAST_WRITE_WINS) "Last-Write-Wins" else "Вручную ($label)",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) BioluminescentCyan else TextSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
    }

    // FTS5 search + '+' add note
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = uiState.searchQuery,
            onValueChange = onSearchQueryChange,
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
            placeholder = { Text("Поиск в memory.db") },
            singleLine = true,
            colors = obsidianTextFieldColors(),
            modifier = Modifier
                .weight(1f)
                .testTag("settings_memory_search_input"),
        )
        Surface(
            onClick = { showAddDialog = true },
            shape = RoundedCornerShape(10.dp),
            color = BioluminescentCyan.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, BioluminescentCyan.copy(alpha = 0.55f)),
            modifier = Modifier
                .size(48.dp)
                .testTag("settings_add_memory_button"),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Add, contentDescription = "Добавить заметку", tint = BioluminescentCyan)
            }
        }
    }

    Text(
        text = if (uiState.fts5Ready) {
            "Индекс: SQLite FTS5 + BM25 активен"
        } else {
            "Индекс: fallback-поиск (FTS5 недоступен)"
        },
        style = MaterialTheme.typography.labelSmall,
        color = if (uiState.fts5Ready) EmeraldReady else AmberWarmup,
    )

    SettingsToggleRow(
        title = "Авто-черновики памяти (бета)",
        subtitle = "Сохранять кандидаты фактов в карантин STAGING (вне RAG и синка)",
        checked = autoDraftsEnabled,
        onCheckedChange = onToggleAutoDrafts,
        testTag = "toggle_auto_drafts",
    )

    // STAGING quarantine list + GC
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "Карантин STAGING (${stagingEntries.size})",
            style = MaterialTheme.typography.titleSmall,
            color = AmberWarmup,
        )
        OutlinedButton(
            onClick = onRunGc,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, TitaniumBorder),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("settings_staging_gc_button"),
        ) {
            Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp), tint = TextSecondary)
            Spacer(Modifier.width(6.dp))
            Text("Очистить GC", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        }
    }

    if (stagingEntries.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            stagingEntries.take(6).forEach { entry ->
                StagingItemRow(
                    entry = entry,
                    onConfirm = { onConfirmStaging(entry.id) },
                    onDelete = { onDeleteStaging(entry.id) },
                )
            }
        }
    }

    if (verifiedEntries.isNotEmpty()) {
        HorizontalDivider(color = TitaniumBorder)
        Text(
            text = "Проверенные записи (${uiState.memoryEntries.count { !it.isStaging }})",
            style = MaterialTheme.typography.titleSmall,
            color = TextSecondary,
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            verifiedEntries.forEach { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF090D14))
                        .padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = entry.title,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = entry.content,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = { onDeleteEntry(entry.id) }) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Удалить",
                            tint = TextMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddMemoryNoteDialog(
            onDismiss = { showAddDialog = false },
            onSave = { title, content ->
                onAddMemoryNote(title, content, false)
                showAddDialog = false
            },
        )
    }

    val activeConflict: MemoryConflict? = uiState.pendingMemoryConflicts.firstOrNull()
    if (activeConflict != null) {
        ConflictResolutionDialog(
            conflict = activeConflict,
            onChoice = { choice -> onResolveConflict(activeConflict.id, choice) },
        )
    }
}

@Composable
private fun StagingItemRow(
    entry: MemoryEntry,
    onConfirm: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(AmberWarmup.copy(alpha = 0.08f))
            .padding(start = 10.dp, top = 6.dp, bottom = 6.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = entry.content,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onConfirm) {
            Icon(Icons.Rounded.Check, contentDescription = "Подтвердить в VERIFIED", tint = EmeraldReady, modifier = Modifier.size(20.dp))
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Удалить черновик", tint = CrimsonOffline, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun AddMemoryNoteDialog(
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = { Text("Новая заметка", color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Заголовок") },
                    singleLine = true,
                    colors = obsidianTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("Текст заметки") },
                    minLines = 3,
                    colors = obsidianTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title, content) },
                enabled = content.isNotBlank(),
                modifier = Modifier.height(48.dp),
            ) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) {
                Text("Отмена", color = TextSecondary)
            }
        },
    )
}

@Composable
private fun ConflictResolutionDialog(
    conflict: MemoryConflict,
    onChoice: (ConflictChoice) -> Unit,
) {
    AlertDialog(
        onDismissRequest = {},
        containerColor = ObsidianSurface,
        title = { Text("Конфликт памяти", color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Телефон: ${conflict.localEntry.content}", style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                Text("ПК: ${conflict.remoteEntry.content}", style = MaterialTheme.typography.bodySmall, color = BioluminescentCyan)
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = { onChoice(ConflictChoice.KEEP_PHONE) }, modifier = Modifier.height(48.dp)) {
                    Text("Телефон")
                }
                TextButton(onClick = { onChoice(ConflictChoice.TAKE_PC) }, modifier = Modifier.height(48.dp)) {
                    Text("ПК")
                }
                TextButton(onClick = { onChoice(ConflictChoice.KEEP_BOTH) }, modifier = Modifier.height(48.dp)) {
                    Text("Оба")
                }
            }
        },
    )
}

@Composable
fun obsidianTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = BioluminescentCyan,
    unfocusedBorderColor = TitaniumBorder,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    focusedLabelColor = BioluminescentCyan,
    unfocusedLabelColor = TextMuted,
    focusedContainerColor = Color(0xFF090D14),
    unfocusedContainerColor = Color(0xFF090D14),
)
