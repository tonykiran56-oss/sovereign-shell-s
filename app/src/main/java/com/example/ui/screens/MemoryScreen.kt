package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.ConflictResolutionMode
import com.example.model.MemoryConflict
import com.example.model.MemoryEntry
import com.example.ui.theme.CoralError
import com.example.ui.theme.CyanElectric
import com.example.ui.theme.CyanTealDark
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianCardBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.viewmodel.ConflictChoice
import com.example.viewmodel.MemoryUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MemoryScreen(
    uiState: MemoryUiState,
    onSyncMemory: () -> Unit,
    onReindexHelp: () -> Unit,
    onSelectConflictMode: (ConflictResolutionMode) -> Unit,
    onResolveConflict: (conflictId: String, choice: ConflictChoice) -> Unit,
    onAddMemoryNote: (title: String, content: String, asStaging: Boolean) -> Unit,
    onDeleteMemory: (String) -> Unit,
    onConfirmStaging: (String) -> Unit = {},
    onDeleteStaging: (String) -> Unit = onDeleteMemory,
    onShowMessage: (String) -> Unit,
    onSearchQueryChange: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showAddDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current

    val searchQuery = uiState.searchQuery
    val displayed = uiState.displayedEntries

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        // SQLite & RAG status card (PC sync deferred)
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = ObsidianSurface,
            border = BorderStroke(
                1.dp,
                if (uiState.pendingMemoryConflicts.isNotEmpty()) GoldAmber else ObsidianCardBorder
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        val stagingCount = remember(uiState.memoryEntries) {
                            uiState.memoryEntries.count { it.isStaging }
                        }
                        val headerText = if (stagingCount > 0) {
                            "SQLITE memory.db (RAG) • ${uiState.memoryEntries.size} зап. • $stagingCount staging"
                        } else {
                            "SQLITE memory.db (RAG) • ${uiState.memoryEntries.size} зап."
                        }
                        Text(
                            text = headerText,
                            style = MaterialTheme.typography.labelMedium,
                            color = CyanElectric
                        )
                        val meta = buildString {
                            append(if (uiState.fts5Ready) "FTS5 + BM25 активен" else "Fallback-поиск")
                            append(" • RAG: ${uiState.ragChunkCount}")
                            append(" • ПК: вручную")
                        }
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = onReindexHelp,
                        border = BorderStroke(1.dp, CyanElectric.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("reindex_help_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MenuBook,
                            contentDescription = "Обновить справку S",
                            tint = CyanElectric,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Справка",
                            style = MaterialTheme.typography.labelMedium,
                            color = CyanElectric,
                            maxLines = 1
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Button(
                    onClick = onSyncMemory,
                    enabled = !uiState.isSyncingMemory,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyanTealDark,
                        contentColor = CyanElectric,
                        disabledContainerColor = ObsidianBg,
                        disabledContentColor = TextMuted
                    ),
                    border = BorderStroke(1.dp, CyanElectric.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("sync_memory_button")
                ) {
                    if (uiState.isSyncingMemory) {
                        CircularProgressIndicator(
                            color = CyanElectric,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Sync,
                            contentDescription = "Синхронизировать память с ПК",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (uiState.isSyncingMemory) "Синхронизация…" else "Синхронизировать",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Conflict Resolution Strategy Selector (prepared for future PC sync)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ConflictResolutionMode.entries.forEach { mode ->
                        val selected = uiState.memoryConflictMode == mode
                        Surface(
                            onClick = { onSelectConflictMode(mode) },
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) CyanTealDark else ObsidianBg,
                            border = BorderStroke(
                                1.dp,
                                if (selected) CyanElectric else ObsidianCardBorder
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("conflict_mode_${mode.name.lowercase(Locale.ROOT)}")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(vertical = 7.dp, horizontal = 6.dp)
                            ) {
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) CyanElectric else TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                uiState.lastSyncSummary?.let { summary ->
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Итог: получено ${summary.received} • отправлено ${summary.sent} • конфликтов ${summary.conflicts}",
                        style = MaterialTheme.typography.labelSmall,
                        color = EmeraldOk,
                        modifier = Modifier.testTag("memory_sync_summary")
                    )
                }

                uiState.memorySyncStatus?.let { status ->
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            status.startsWith("Ошибка") -> CoralError
                            uiState.pendingMemoryConflicts.isNotEmpty() -> GoldAmber
                            else -> EmeraldOk
                        },
                        modifier = Modifier.testTag("memory_sync_status")
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Search & Add Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text("Поиск в памяти (включая STAGING)...", color = TextMuted) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = CyanElectric
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchQueryChange("") },
                            modifier = Modifier.testTag("memory_search_clear_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Очистить поиск",
                                tint = TextSecondary
                            )
                        }
                    }
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = CyanElectric,
                    unfocusedBorderColor = ObsidianCardBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("memory_search_input")
            )

            Button(
                onClick = { showAddDialog = true },
                colors = ButtonDefaults.buttonColors(
                    containerColor = CyanElectric,
                    contentColor = ObsidianBg
                ),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                modifier = Modifier
                    .height(56.dp)
                    .testTag("add_memory_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Добавить запись",
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        if (searchQuery.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Найдено: ${displayed.size} (учтены STAGING)",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
                val engineLabel = if (uiState.searchUsedFts5) "FTS5 + BM25" else "Fallback"
                val engineColor = if (uiState.searchUsedFts5) EmeraldOk else GoldAmber
                Text(
                    text = engineLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = engineColor,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(engineColor.copy(alpha = 0.14f))
                        .border(0.6.dp, engineColor.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .testTag("memory_search_engine_badge")
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (displayed.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianCardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.Psychology,
                        contentDescription = null,
                        tint = CyanElectric,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (searchQuery.isBlank()) "Память пуста" else "Совпадений не найдено",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Добавляйте проверенные заметки или черновики STAGING.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(displayed, key = { it.id }) { entry ->
                    MemoryEntryCard(
                        entry = entry,
                        onCopy = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Memory", entry.content))
                            onShowMessage("Скопировано в буфер")
                        },
                        onDelete = { onDeleteMemory(entry.id) },
                        onConfirmStaging = { onConfirmStaging(entry.id) },
                        onDeleteStaging = { onDeleteStaging(entry.id) }
                    )
                }
            }
        }
    }

    // Manual Conflict Resolution Dialog
    val activeConflict = uiState.pendingMemoryConflicts.firstOrNull()
    if (activeConflict != null) {
        MemoryConflictDialog(
            conflict = activeConflict,
            remainingCount = uiState.pendingMemoryConflicts.size,
            onResolve = { choice -> onResolveConflict(activeConflict.id, choice) }
        )
    }

    if (showAddDialog) {
        var title by remember { mutableStateOf("") }
        var content by remember { mutableStateOf("") }
        var saveAsStaging by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = ObsidianSurface,
            titleContentColor = TextPrimary,
            title = { Text("Новая запись в Memory", style = MaterialTheme.typography.titleMedium) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Заголовок") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CyanElectric,
                            unfocusedBorderColor = ObsidianCardBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_memory_title_input")
                    )
                    OutlinedTextField(
                        value = content,
                        onValueChange = { content = it },
                        label = { Text("Содержимое") },
                        minLines = 3,
                        maxLines = 6,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CyanElectric,
                            unfocusedBorderColor = ObsidianCardBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_memory_content_input")
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Checkbox(
                            checked = saveAsStaging,
                            onCheckedChange = { saveAsStaging = it },
                            colors = CheckboxDefaults.colors(
                                checkedColor = GoldAmber,
                                checkmarkColor = ObsidianBg,
                                uncheckedColor = TextSecondary
                            ),
                            modifier = Modifier.testTag("add_memory_staging_checkbox")
                        )
                        Text(
                            text = "Сохранить как черновик STAGING (вне RAG)",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (saveAsStaging) GoldAmber else TextSecondary
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAddMemoryNote(title, content, saveAsStaging)
                        showAddDialog = false
                    },
                    enabled = content.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (saveAsStaging) GoldAmber else CyanElectric,
                        contentColor = ObsidianBg
                    ),
                    modifier = Modifier.testTag("save_memory_confirm_button")
                ) {
                    Text("Сохранить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) {
                    Text("Отмена", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun MemoryConflictDialog(
    conflict: MemoryConflict,
    remainingCount: Int,
    onResolve: (ConflictChoice) -> Unit
) {
    val fmt = remember { SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault()) }

    AlertDialog(
        onDismissRequest = {},
        containerColor = ObsidianSurface,
        titleContentColor = GoldAmber,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.WarningAmber,
                    contentDescription = null,
                    tint = GoldAmber,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Конфликт записи ($remainingCount)",
                    style = MaterialTheme.typography.titleMedium
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ObsidianBg,
                    border = BorderStroke(1.dp, CyanElectric.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = "ТЕЛЕФОН • ${fmt.format(Date(conflict.localEntry.updatedAt))}",
                            style = MaterialTheme.typography.labelSmall,
                            color = CyanElectric
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = conflict.localEntry.content,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ObsidianBg,
                    border = BorderStroke(1.dp, GoldAmber.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = "ПК • ${fmt.format(Date(conflict.remoteEntry.updatedAt))}",
                            style = MaterialTheme.typography.labelSmall,
                            color = GoldAmber
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = conflict.remoteEntry.content,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = { onResolve(ConflictChoice.KEEP_PHONE) },
                    border = BorderStroke(1.dp, CyanElectric),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("conflict_keep_phone_button")
                ) {
                    Text("Телефон", style = MaterialTheme.typography.labelSmall, color = CyanElectric, maxLines = 1)
                }
                OutlinedButton(
                    onClick = { onResolve(ConflictChoice.TAKE_PC) },
                    border = BorderStroke(1.dp, GoldAmber),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("conflict_take_pc_button")
                ) {
                    Text("ПК", style = MaterialTheme.typography.labelSmall, color = GoldAmber, maxLines = 1)
                }
                Button(
                    onClick = { onResolve(ConflictChoice.KEEP_BOTH) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EmeraldOk,
                        contentColor = ObsidianBg
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("conflict_keep_both_button")
                ) {
                    Text("Оба", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
    )
}

@Composable
private fun MemoryEntryCard(
    entry: MemoryEntry,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    onConfirmStaging: () -> Unit,
    onDeleteStaging: () -> Unit
) {
    val timeText = remember(entry.timestamp) {
        SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(entry.timestamp))
    }
    val isStaging = entry.isStaging
    val cornerRadius = 14.dp
    val shape = remember { RoundedCornerShape(cornerRadius) }
    val dashColor = GoldAmber.copy(alpha = 0.55f)

    val cardModifier = if (isStaging) {
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .drawWithContent {
                drawContent()
                drawRoundRect(
                    color = dashColor,
                    cornerRadius = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx()),
                    style = Stroke(
                        width = 1.2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                    )
                )
            }
            .testTag("memory_entry_staging")
    } else {
        Modifier
            .fillMaxWidth()
            .testTag("memory_entry_verified")
    }

    Surface(
        shape = shape,
        color = if (isStaging) ObsidianSurface.copy(alpha = 0.72f) else ObsidianSurface,
        border = if (isStaging) null else BorderStroke(1.dp, ObsidianCardBorder),
        modifier = cardModifier
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = entry.title,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isStaging) TextSecondary else CyanElectric,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        val badgeColor = if (isStaging) GoldAmber.copy(alpha = 0.78f) else EmeraldOk
                        val badgeText = when {
                            isStaging -> "STAGING"
                            entry.source == MemoryEntry.SOURCE_REFLECTION -> "REFLECTION"
                            else -> "VERIFIED"
                        }
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = badgeColor,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(badgeColor.copy(alpha = 0.14f))
                                .border(0.6.dp, badgeColor.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                    val confPct = (entry.confidence * 100).toInt().coerceIn(0, 100)
                    Text(
                        text = "${entry.source} • $timeText • $confPct%",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isStaging) TextMuted else GoldAmber
                    )
                }
                Row {
                    if (isStaging) {
                        IconButton(
                            onClick = onConfirmStaging,
                            modifier = Modifier.testTag("confirm_staging_${entry.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Подтвердить в Verified",
                                tint = EmeraldOk,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(
                            onClick = onDeleteStaging,
                            modifier = Modifier.testTag("delete_staging_${entry.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Удалить черновик",
                                tint = CoralError,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    } else {
                        IconButton(
                            onClick = onCopy,
                            modifier = Modifier.testTag("copy_memory_${entry.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = "Копировать",
                                tint = TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("delete_memory_${entry.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Удалить",
                                tint = CoralError,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = entry.content,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isStaging) TextPrimary.copy(alpha = 0.80f) else TextPrimary
            )
        }
    }
}
