package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.ChatMode
import com.example.model.ChatTarget
import com.example.ui.theme.BioluminescentCyan
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TitaniumBorder

/**
 * Floating `+` popover rendered above the left edge of BottomInputDock (Zero-Blur).
 * Provides:
 *  - Generation mode switcher bound directly to real LiteRT-LM modes (Chat / Reasoning / Code)
 *  - Execution target segmented switch (Phone / PC Agent, never switches silently)
 *  - Text/document attachment action for ReadmeRagIndexer (`file:*`, NO camera or photos)
 */
@Composable
fun ModePopoverOverlay(
    visible: Boolean,
    activeMode: ChatMode,
    chatTarget: ChatTarget,
    isGenerating: Boolean,
    isTransferring: Boolean,
    onSelectMode: (ChatMode) -> Unit,
    onSelectTarget: (ChatTarget) -> Unit,
    onAttachFileClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val modeLocked = isGenerating || isTransferring

    Box(modifier = modifier.fillMaxSize()) {
        // Soft scrim dismissing popover on outside tap (no blur per Zero-Lag Policy)
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    )
                    .testTag("mode_popover_scrim"),
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = fadeIn() + slideInVertically(initialOffsetY = { it / 6 }) +
                scaleIn(
                    initialScale = 0.92f,
                    transformOrigin = TransformOrigin(0.1f, 1f),
                ),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 6 }) +
                scaleOut(
                    targetScale = 0.92f,
                    transformOrigin = TransformOrigin(0.1f, 1f),
                ),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 14.dp, bottom = 86.dp),
        ) {
            Column(
                modifier = Modifier
                    .width(264.dp)
                    .obsidianBevel(
                        cornerRadius = 20.dp,
                        topColor = Color(0xF0151C27),
                        bottomColor = Color(0xF00D121A),
                    )
                    .padding(horizontal = 12.dp, vertical = 14.dp)
                    .testTag("mode_popover_card"),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "РЕЖИМ ГЕНЕРАЦИИ",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        letterSpacing = 0.9.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = TextMuted,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )

                ModePopoverRow(
                    title = ChatMode.CHAT.label,
                    subtitle = "Qwen 3.5 · без think · 384 tok",
                    icon = Icons.Outlined.ChatBubbleOutline,
                    selected = activeMode == ChatMode.CHAT,
                    enabled = !modeLocked,
                    testTag = "popover_mode_chat",
                    onClick = {
                        onSelectMode(ChatMode.CHAT)
                        onDismiss()
                    },
                )

                ModePopoverRow(
                    title = ChatMode.REASONING.label,
                    subtitle = "Gemma 4 E2B · think 512 · 768 tok",
                    icon = Icons.Outlined.Psychology,
                    selected = activeMode == ChatMode.REASONING,
                    enabled = !modeLocked,
                    testTag = "popover_mode_reasoning",
                    onClick = {
                        onSelectMode(ChatMode.REASONING)
                        onDismiss()
                    },
                )

                ModePopoverRow(
                    title = ChatMode.CODE.label,
                    subtitle = "Gemma 4 E2B · без think · 512 tok",
                    icon = Icons.Outlined.Code,
                    selected = activeMode == ChatMode.CODE,
                    enabled = !modeLocked,
                    testTag = "popover_mode_code",
                    onClick = {
                        onSelectMode(ChatMode.CODE)
                        onDismiss()
                    },
                )

                if (modeLocked) {
                    Text(
                        text = "Смена режима недоступна во время генерации",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = TextMuted,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }

                Spacer(Modifier.height(4.dp))
                HorizontalDivider(thickness = 1.dp, color = TitaniumBorder)
                Spacer(Modifier.height(4.dp))

                Text(
                    text = "ЦЕЛЬ И ВЛОЖЕНИЯ",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        letterSpacing = 0.9.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = TextMuted,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )

                // Segmented Target Toggle: Phone / PC Agent
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF090D14))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TargetSegmentButton(
                        label = "Телефон",
                        icon = Icons.Rounded.PhoneAndroid,
                        selected = chatTarget == ChatTarget.PHONE,
                        enabled = !isGenerating,
                        testTag = "popover_target_phone",
                        onClick = {
                            onSelectTarget(ChatTarget.PHONE)
                        },
                        modifier = Modifier.weight(1f),
                    )
                    TargetSegmentButton(
                        label = "ПК Agent",
                        icon = Icons.Rounded.DesktopWindows,
                        selected = chatTarget == ChatTarget.PC,
                        enabled = !isGenerating,
                        testTag = "popover_target_pc",
                        onClick = {
                            onSelectTarget(ChatTarget.PC)
                        },
                        modifier = Modifier.weight(1f),
                    )
                }

                // File attachment for ReadmeRagIndexer (no camera/photo allowed)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            onDismiss()
                            onAttachFileClick()
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .testTag("popover_attach_file_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Description,
                        contentDescription = "Файл в базу знаний",
                        tint = BioluminescentCyan,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Файл в базу знаний",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Текст / Markdown / код (file:*)",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = TextMuted,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ModePopoverRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) BioluminescentCyan.copy(alpha = 0.09f) else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Active dot indicator matching the reference design
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (selected) BioluminescentCyan else Color.Transparent),
        )
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) TextPrimary else TextSecondary,
            modifier = Modifier.size(18.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = if (selected) TextPrimary else TextPrimary.copy(alpha = 0.85f),
                maxLines = 1,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TargetSegmentButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(9.dp),
        color = if (selected) ObsidianSurface else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, BioluminescentCyan.copy(alpha = 0.45f)) else null,
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) BioluminescentCyan else TextMuted,
                modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = if (selected) TextPrimary else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
