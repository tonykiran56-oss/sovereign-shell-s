package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.ChatMessageSource
import com.example.model.ChatSessionTurn
import com.example.model.ChatTarget
import com.example.ui.BenchmarkUiState
import com.example.ui.theme.AmberWarmup
import com.example.ui.theme.BioluminescentCyan
import com.example.ui.theme.CrimsonOffline
import com.example.ui.theme.EmeraldReady
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianCodeBg
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurface90
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TitaniumBevelTop
import com.example.ui.theme.TitaniumBorder
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * Stage R2 expandable dialog sheet:
 * - Pure OLED dark container (zero blur, 1.dp top bevel edge).
 * - Header displays ONLY real available metrics: model, CPU/GPU, real chars/s speed, and АКБ °C.
 * - In-memory session chat history with source (Телефон / ПК), "остановлено" badge,
 *   Markdown rendering via formatMarkdownForDisplay, SelectionContainer + Copy button.
 * - Smart autoscroll while near bottom; floating "вниз" button when scrolled up.
 * - Hosts the exact same BottomCapsuleBar with imePadding so the keyboard never overlaps it.
 */
@Composable
fun OrbDialogSheet(
    uiState: BenchmarkUiState,
    batteryTempCelsius: Float?,
    modelLabel: String,
    headerDragModifier: Modifier,
    onClose: () -> Unit,
    onCopiedMessage: (String) -> Unit,
    bottomCapsule: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val history = uiState.sessionHistory

    val isNearBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            if (total == 0) return@derivedStateOf true
            val lastVisible = info.visibleItemsInfo.lastOrNull() ?: return@derivedStateOf true
            lastVisible.index >= total - 1 &&
                (lastVisible.offset + lastVisible.size) <= (info.viewportEndOffset + 96)
        }
    }

    val lastTurn = history.lastOrNull()
    val lastTurnId = lastTurn?.id ?: -1L
    val lastTurnContentKey = lastTurn?.let { "${it.id}_${it.response.length}_${it.isStreaming}_${it.wasStopped}_${it.errorText.orEmpty().length}" }.orEmpty()

    // Scroll to the newest question when a new turn is added while user is near the bottom
    LaunchedEffect(lastTurnId) {
        if (history.isNotEmpty() && isNearBottom) {
            listState.scrollToItem(history.lastIndex)
        }
    }

    // Keep following streamed tokens ONLY while the user stays near the bottom.
    LaunchedEffect(lastTurnContentKey) {
        if (history.isNotEmpty() && isNearBottom) {
            listState.scrollToItem(history.lastIndex)
        }
    }

    val sheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

    Column(
        modifier = modifier
            .fillMaxSize()
            .clip(sheetShape)
            .background(Color(0xF706090F))
            .border(1.dp, TitaniumBevelTop.copy(alpha = 0.22f), sheetShape)
            .testTag("dialog_sheet_root"),
    ) {
        // Drag handle + real-metrics header (supports swipe-down to close)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(headerDragModifier)
                .background(ObsidianSurface.copy(alpha = 0.92f))
                .padding(top = 8.dp, bottom = 8.dp, start = 16.dp, end = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.24f)),
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                RealMetricsHeaderRow(
                    uiState = uiState,
                    modelLabel = modelLabel,
                    batteryTempCelsius = batteryTempCelsius,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("dialog_sheet_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Закрыть шторку диалога",
                        tint = TextSecondary,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }

        HorizontalDivider(color = TitaniumBorder)

        // Messages area + floating "вниз" button
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (history.isEmpty()) {
                EmptySessionHistoryState(modifier = Modifier.align(Alignment.Center))
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("dialog_sheet_list"),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(items = history, key = { it.id }) { turn ->
                        SessionTurnItem(
                            turn = turn,
                            onCopyResponse = { text ->
                                copyTextToClipboard(context, text)
                                onCopiedMessage("Ответ скопирован")
                            },
                        )
                    }
                }
            }

            // Floating "вниз" button when user scrolled above bottom
            androidx.compose.animation.AnimatedVisibility(
                visible = !isNearBottom && history.isNotEmpty(),
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 14.dp, bottom = 10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .obsidianBevel(cornerRadius = 18.dp)
                        .clickable {
                            coroutineScope.launch {
                                listState.animateScrollToItem(history.lastIndex)
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("sheet_scroll_bottom_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowDownward,
                            contentDescription = "Прокрутить вниз",
                            tint = BioluminescentCyan,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Вниз",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = TextPrimary,
                        )
                    }
                }
            }
        }

        // Bottom input capsule (exact same BottomCapsuleBar reused)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(modifier = Modifier.widthIn(max = 720.dp)) {
                bottomCapsule()
            }
        }
    }
}

@Composable
private fun RealMetricsHeaderRow(
    uiState: BenchmarkUiState,
    modelLabel: String,
    batteryTempCelsius: Float?,
    modifier: Modifier = Modifier,
) {
    val activeBackendLabel = if (uiState.chatTarget == ChatTarget.PHONE) {
        uiState.metrics.actualBackend?.takeIf { it == "CPU" || it == "GPU" }
            ?: uiState.selectedBackend.label
    } else {
        null
    }

    val realCharsPerSec: Float? = remember(uiState.metrics.totalGenerationMs, uiState.metrics.responseCharCount) {
        val ms = uiState.metrics.totalGenerationMs ?: return@remember null
        val chars = uiState.metrics.responseCharCount
        if (ms >= 200L && chars > 0) (chars * 1000f) / ms.toFloat() else null
    }

    val displayModel = if (uiState.chatTarget == ChatTarget.PC) "PC Agent" else modelLabel

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = displayModel,
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
            ),
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        if (activeBackendLabel != null) {
            MetricChip(text = activeBackendLabel, textColor = BioluminescentCyan)
        }

        if (realCharsPerSec != null) {
            MetricChip(
                text = String.format(Locale.US, "%.0f симв./с", realCharsPerSec),
                textColor = EmeraldReady,
            )
        }

        if (batteryTempCelsius != null) {
            MetricChip(
                text = String.format(Locale.US, "АКБ %.1f°C", batteryTempCelsius),
                textColor = TextSecondary,
            )
        }
    }
}

@Composable
private fun MetricChip(
    text: String,
    textColor: Color,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(
            fontFamily = JetBrainsMonoFamily,
            fontSize = 10.sp,
        ),
        color = textColor,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(ObsidianSurface90)
            .border(0.7.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun EmptySessionHistoryState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.ChatBubbleOutline,
            contentDescription = null,
            tint = TextMuted,
            modifier = Modifier.size(28.dp),
        )
        Text(
            text = "История текущей сессии пуста",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
        )
        Text(
            text = "Сообщения хранятся только в памяти до закрытия приложения.",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
        )
    }
}

@Composable
private fun SessionTurnItem(
    turn: ChatSessionTurn,
    onCopyResponse: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("session_turn_${turn.id}"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // User question bubble (right-aligned)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = 460.dp)
                    .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 4.dp, bottomStart = 16.dp, bottomEnd = 16.dp))
                    .background(Color(0xFF0E2230))
                    .border(0.8.dp, BioluminescentCyan.copy(alpha = 0.28f), RoundedCornerShape(topStart = 16.dp, topEnd = 4.dp, bottomStart = 16.dp, bottomEnd = 16.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                SelectionContainer {
                    Text(
                        text = turn.prompt,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                    )
                }
            }
        }

        // Response bubble (left-aligned)
        val formatted = remember(turn.response) {
            if (turn.response.isNotBlank()) {
                formatMarkdownForDisplay(turn.response, codeBgColor = ObsidianCodeBg)
            } else {
                null
            }
        }
        val isErrorOnly = turn.response.isBlank() && !turn.errorText.isNullOrBlank()

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .obsidianBevel(cornerRadius = 16.dp)
                .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val isPc = turn.source == ChatMessageSource.PC
                    Icon(
                        imageVector = if (isPc) Icons.Rounded.DesktopWindows else Icons.Rounded.PhoneAndroid,
                        contentDescription = null,
                        tint = if (isPc) AmberWarmup else EmeraldReady,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = turn.source.label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 10.sp,
                        ),
                        color = if (isPc) AmberWarmup else EmeraldReady,
                    )
                    if (!turn.badge.isNullOrBlank() && turn.badge != turn.source.label) {
                        Text(
                            text = turn.badge,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 10.sp,
                            ),
                            color = TextMuted,
                        )
                    }
                    if (turn.wasStopped) {
                        Text(
                            text = "остановлено",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 10.sp,
                            ),
                            color = AmberWarmup,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(AmberWarmup.copy(alpha = 0.14f))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                .testTag("turn_stopped_badge_${turn.id}"),
                        )
                    }
                }

                if (!turn.isStreaming && turn.response.isNotBlank()) {
                    IconButton(
                        onClick = { onCopyResponse(turn.response) },
                        modifier = Modifier.testTag("copy_turn_button_${turn.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Копировать ответ",
                            tint = TextMuted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            SelectionContainer {
                Box(modifier = Modifier.padding(end = 6.dp)) {
                    when {
                        formatted != null -> Text(
                            text = formatted,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary,
                        )
                        isErrorOnly -> Text(
                            text = turn.errorText.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = CrimsonOffline,
                        )
                        turn.isStreaming -> Text(
                            text = "Ответ…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextMuted,
                        )
                        turn.wasStopped -> Text(
                            text = "Генерация остановлена.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AmberWarmup.copy(alpha = 0.85f),
                        )
                    }
                }
            }

            if (!turn.errorText.isNullOrBlank() && turn.response.isNotBlank()) {
                Text(
                    text = turn.errorText,
                    style = MaterialTheme.typography.labelSmall,
                    color = CrimsonOffline,
                    modifier = Modifier.padding(end = 6.dp),
                )
            }
        }
    }
}

private fun copyTextToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("Sovereign Shell S", text))
}
