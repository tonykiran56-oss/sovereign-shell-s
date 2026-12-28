package com.example.ui.components

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.BioluminescentCyan
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianCodeBg
import com.example.ui.theme.ObsidianGradientBottom
import com.example.ui.theme.ObsidianGradientTop
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TitaniumBorder
import java.util.Locale
import kotlinx.coroutines.launch

@Immutable
data class OrbChatMessage(
    val id: Long,
    val isUser: Boolean,
    val text: String,
    val metricCaption: String? = null,
    val isStreaming: Boolean = false,
)

@Immutable
data class DeviceTelemetrySnapshot(
    val usedRamGb: Double? = null,
    val totalRamGb: Double? = null,
    val tempCelsius: Double? = null,
)

/**
 * Lightweight on-demand snapshot polled ONLY while the dialog sheet is expanded.
 * Avoids constant background CPU wakeups per the Zero-Lag Policy.
 */
fun readDeviceTelemetrySnapshot(context: Context): DeviceTelemetrySnapshot {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    var usedGb: Double? = null
    var totalGb: Double? = null
    if (am != null) {
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        if (info.totalMem > 0L) {
            val gbDiv = 1024.0 * 1024.0 * 1024.0
            totalGb = info.totalMem / gbDiv
            usedGb = ((info.totalMem - info.availMem).coerceAtLeast(0L)) / gbDiv
        }
    }

    val batteryIntent = runCatching {
        context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }.getOrNull()
    val rawTemp = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        ?: Int.MIN_VALUE
    val tempC = if (rawTemp != Int.MIN_VALUE && rawTemp > 0) rawTemp / 10.0 else null

    return DeviceTelemetrySnapshot(
        usedRamGb = usedGb,
        totalRamGb = totalGb,
        tempCelsius = tempC,
    )
}

@Composable
fun OrbDialogTelemetryHeader(
    telemetryLine: String,
    onCollapseClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        IconButton(
            onClick = onCollapseClick,
            modifier = Modifier.testTag("sheet_collapse_button"),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .obsidianBevel(
                        cornerRadius = 17.dp,
                        topColor = Color(0xCC18202D),
                        bottomColor = Color(0xCC0D121B),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Свернуть диалог",
                    tint = TextPrimary.copy(alpha = 0.88f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        Text(
            text = telemetryLine,
            style = TextStyle(
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Normal,
                fontSize = 11.sp,
                letterSpacing = 0.2.sp,
                fontFeatureSettings = "tnum",
                color = TextSecondary,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(end = 8.dp)
                .testTag("sheet_telemetry_text"),
        )
    }
}

@Composable
fun OrbChatHistoryList(
    messages: List<OrbChatMessage>,
    listState: LazyListState,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val showScrollToBottom by remember {
        derivedStateOf {
            listState.canScrollForward && messages.isNotEmpty()
        }
    }

    Box(modifier = modifier.fillMaxWidth()) {
        if (messages.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "История диалога пуста",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary.copy(alpha = 0.78f),
                    )
                    Text(
                        text = "Введите запрос, быструю команду или нажмите микрофон внизу.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("orb_chat_history_list"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(
                    items = messages,
                    key = { it.id },
                ) { message ->
                    if (message.isUser) {
                        UserMessageBubble(text = message.text)
                    } else {
                        AssistantMessageBlock(message = message)
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showScrollToBottom,
            enter = fadeIn() + scaleIn(),
            exit = fadeOut() + scaleOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 12.dp, bottom = 8.dp),
        ) {
            IconButton(
                onClick = {
                    scope.launch {
                        val lastIndex = (messages.size - 1).coerceAtLeast(0)
                        listState.animateScrollToItem(lastIndex)
                    }
                },
                modifier = Modifier.testTag("scroll_to_bottom_button"),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .obsidianBevel(cornerRadius = 19.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowDownward,
                        contentDescription = "К последнему сообщению",
                        tint = TextPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun UserMessageBubble(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 300.dp)
                .obsidianBevel(
                    cornerRadius = 16.dp,
                    topColor = ObsidianGradientTop,
                    bottomColor = ObsidianGradientBottom,
                )
                .padding(horizontal = 14.dp, vertical = 11.dp),
        ) {
            Text(
                text = buildAnnotatedString {
                    withStyle(
                        SpanStyle(
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                        ),
                    ) {
                        append("Вы: ")
                    }
                    withStyle(SpanStyle(color = TextPrimary.copy(alpha = 0.90f))) {
                        append(text)
                    }
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun AssistantMessageBlock(message: OrbChatMessage) {
    val segments = remember(message.text) { parseMessageSegments(message.text) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (message.text.isEmpty() && message.isStreaming) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(BioluminescentCyan),
                        )
                        Text(
                            text = "Генерация ответа…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                    }
                } else {
                    segments.forEach { segment ->
                        when (segment) {
                            is MessageSegment.Code -> CodeBlockCard(
                                language = segment.language,
                                code = segment.content,
                            )
                            is MessageSegment.Prose -> ProseBlock(text = segment.content)
                        }
                    }
                }
            }
        }

        if (!message.metricCaption.isNullOrBlank()) {
            Text(
                text = message.metricCaption,
                style = TextStyle(
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontFeatureSettings = "tnum",
                    color = TextMuted,
                ),
            )
        }
    }
}

@Composable
private fun ProseBlock(text: String) {
    val lines = remember(text) { text.lines() }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        lines.forEach { rawLine ->
            val trimmed = rawLine.trimStart()
            val bulletPrefix = when {
                trimmed.startsWith("• ") -> "• "
                trimmed.startsWith("- ") -> "- "
                trimmed.startsWith("* ") -> "* "
                else -> null
            }
            if (bulletPrefix != null) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .size(4.dp)
                            .clip(CircleShape)
                            .background(BioluminescentCyan.copy(alpha = 0.85f)),
                    )
                    Text(
                        text = trimmed.removePrefix(bulletPrefix),
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                }
            } else if (rawLine.isNotEmpty()) {
                Text(
                    text = rawLine,
                    style = MaterialTheme.typography.bodyLarge,
                    color = TextPrimary,
                )
            } else {
                Spacer(modifier = Modifier.height(2.dp))
            }
        }
    }
}

@Composable
private fun CodeBlockCard(
    language: String?,
    code: String,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ObsidianCodeBg)
            .border(1.dp, TitaniumBorder, RoundedCornerShape(12.dp)),
    ) {
        if (!language.isNullOrBlank()) {
            Text(
                text = language.lowercase(Locale.US),
                style = TextStyle(
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    color = TextMuted,
                ),
                modifier = Modifier.padding(start = 12.dp, top = 8.dp, end = 12.dp),
            )
        }
        Text(
            text = code.trimEnd(),
            style = TextStyle(
                fontFamily = JetBrainsMonoFamily,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = Color(0xFFD6E6F2),
            ),
            modifier = Modifier.padding(
                start = 12.dp,
                end = 12.dp,
                top = if (language.isNullOrBlank()) 10.dp else 6.dp,
                bottom = 10.dp,
            ),
        )
    }
}

private sealed interface MessageSegment {
    data class Prose(val content: String) : MessageSegment
    data class Code(val language: String?, val content: String) : MessageSegment
}

private fun parseMessageSegments(text: String): List<MessageSegment> {
    if (!text.contains("```")) {
        return listOf(MessageSegment.Prose(text))
    }
    val segments = mutableListOf<MessageSegment>()
    val regex = Regex("```([a-zA-Z0-9_+#.-]*)\\r?\\n?([\\s\\S]*?)(```|$)")
    var cursor = 0
    for (match in regex.findAll(text)) {
        if (match.range.first > cursor) {
            val prose = text.substring(cursor, match.range.first).trim('\n', '\r')
            if (prose.isNotBlank()) {
                segments.add(MessageSegment.Prose(prose))
            }
        }
        val lang = match.groupValues[1].takeIf { it.isNotBlank() }
        val code = match.groupValues[2]
        segments.add(MessageSegment.Code(lang, code))
        cursor = match.range.last + 1
    }
    if (cursor < text.length) {
        val tail = text.substring(cursor).trim('\n', '\r')
        if (tail.isNotBlank()) {
            segments.add(MessageSegment.Prose(tail))
        }
    }
    return if (segments.isEmpty()) listOf(MessageSegment.Prose(text)) else segments
}
