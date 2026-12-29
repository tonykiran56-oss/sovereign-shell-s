package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.model.ChatThreadSummary
import com.example.ui.theme.BioluminescentCyan
import com.example.ui.theme.CrimsonOffline
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurface90
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TitaniumBevelTop
import com.example.ui.theme.TitaniumBorder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ChatHistoryDialog(
    threads: List<ChatThreadSummary>,
    activeChatId: String,
    onOpenChat: (String) -> Unit,
    onDeleteChat: (String) -> Unit,
    onDeleteAllChats: () -> Unit,
    onDismiss: () -> Unit,
) {
    var pendingDeleteChat by remember { mutableStateOf<ChatThreadSummary?>(null) }
    var confirmDeleteAll by remember { mutableStateOf(false) }

    val dateFormatter = remember { SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 540.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(ObsidianSurface)
                .border(1.dp, TitaniumBevelTop.copy(alpha = 0.25f), RoundedCornerShape(20.dp))
                .testTag("chat_history_dialog"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "История чатов",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                    ),
                    color = TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                if (threads.isNotEmpty()) {
                    TextButton(
                        onClick = { confirmDeleteAll = true },
                        modifier = Modifier.testTag("history_delete_all_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = null,
                            tint = CrimsonOffline,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.size(4.dp))
                        Text(
                            text = "Удалить все",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = CrimsonOffline,
                            maxLines = 1,
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("history_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Закрыть историю",
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            HorizontalDivider(color = TitaniumBorder)

            if (threads.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChatBubbleOutline,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(26.dp),
                    )
                    Text(
                        text = "Сохранённых чатов пока нет",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                    Text(
                        text = "Локальная база chat_history.db (отдельно от memory.db).",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("chat_history_list"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(items = threads, key = { it.id }) { thread ->
                        val isActive = thread.id == activeChatId
                        val formattedDate = remember(thread.updatedAtMs) {
                            dateFormatter.format(Date(thread.updatedAtMs))
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isActive) BioluminescentCyan.copy(alpha = 0.08f) else ObsidianSurface90
                                )
                                .border(
                                    width = 0.8.dp,
                                    color = if (isActive) BioluminescentCyan.copy(alpha = 0.35f) else TitaniumBorder,
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .clickable {
                                    onOpenChat(thread.id)
                                    onDismiss()
                                }
                                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
                                .testTag("history_item_${thread.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = thread.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                        fontSize = 13.sp,
                                    ),
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "$formattedDate • ${thread.messageCount} сообщ.",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 10.sp,
                                    ),
                                    color = if (isActive) BioluminescentCyan else TextMuted,
                                    maxLines = 1,
                                )
                            }
                            IconButton(
                                onClick = { pendingDeleteChat = thread },
                                modifier = Modifier.testTag("history_delete_item_${thread.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Удалить чат",
                                    tint = TextMuted,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDeleteChat?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteChat = null },
            containerColor = ObsidianSurface,
            title = {
                Text(
                    text = "Удалить чат?",
                    color = TextPrimary,
                )
            },
            text = {
                Text(
                    text = "Чат «${target.title}» будет удалён из локальной истории. Память (memory.db) не будет затронута.",
                    color = TextSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteChat = null
                        onDeleteChat(target.id)
                    },
                    modifier = Modifier.testTag("confirm_delete_chat_button"),
                ) {
                    Text("Удалить", color = CrimsonOffline)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteChat = null }) {
                    Text("Отмена", color = TextSecondary)
                }
            },
        )
    }

    if (confirmDeleteAll) {
        AlertDialog(
            onDismissRequest = { confirmDeleteAll = false },
            containerColor = ObsidianSurface,
            title = {
                Text(
                    text = "Удалить все чаты?",
                    color = TextPrimary,
                )
            },
            text = {
                Text(
                    text = "Вся локальная история чатов будет удалена. Память (memory.db) не будет затронута.",
                    color = TextSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDeleteAll = false
                        onDeleteAllChats()
                    },
                    modifier = Modifier.testTag("confirm_delete_all_chats_button"),
                ) {
                    Text("Удалить все", color = CrimsonOffline)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteAll = false }) {
                    Text("Отмена", color = TextSecondary)
                }
            },
        )
    }
}

@Composable
fun ClearChatConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = {
            Text(
                text = "Очистить текущий чат?",
                color = TextPrimary,
            )
        },
        text = {
            Text(
                text = "Сообщения этого чата будут удалены и контекст модели сбросится. Память (memory.db) не будет затронута.",
                color = TextSecondary,
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onConfirm()
                },
                modifier = Modifier.testTag("confirm_clear_chat_button"),
            ) {
                Text("Очистить", color = CrimsonOffline)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена", color = TextSecondary)
            }
        },
    )
}
