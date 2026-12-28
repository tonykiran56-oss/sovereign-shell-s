package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.audio.StreamingTtsManager
import com.example.audio.TtsAvailability
import com.example.audio.TtsUiState
import com.example.audio.TtsVoiceMode
import com.example.ui.theme.SovereignTheme
import java.util.Locale

@Composable
fun TtsSectionCard(
    ttsState: TtsUiState,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectVoiceMode: (TtsVoiceMode) -> Unit,
    onRateChange: (Float) -> Unit,
    onPitchChange: (Float) -> Unit,
    onTestVoice: () -> Unit,
    onOpenTtsSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = SovereignTheme.semanticColors
    val isRuntimeError = !ttsState.lastErrorMessage.isNullOrBlank() && !ttsState.hasVoiceIssue
    val bannerColor = when {
        isRuntimeError -> MaterialTheme.colorScheme.errorContainer
        ttsState.hasVoiceIssue -> semantic.warningContainer
        ttsState.isSpeaking -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.background
    }
    val bannerFg = when {
        isRuntimeError -> MaterialTheme.colorScheme.onErrorContainer
        ttsState.hasVoiceIssue -> semantic.warning
        ttsState.isSpeaking -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    androidx.compose.material3.Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = when {
                isRuntimeError -> MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                ttsState.hasVoiceIssue -> semantic.warning.copy(alpha = 0.5f)
                else -> semantic.borderSubtle
            },
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = if (ttsState.enabled && !ttsState.hasVoiceIssue) {
                            Icons.AutoMirrored.Rounded.VolumeUp
                        } else {
                            Icons.AutoMirrored.Rounded.VolumeOff
                        },
                        contentDescription = stringResource(R.string.cd_tts_icon),
                        tint = if (ttsState.hasVoiceIssue) semantic.warning else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.section_tts_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.tts_enable_label),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Switch(
                    checked = ttsState.enabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("tts_enabled_switch"),
                )
            }

            // Explicit Offline / Online voice mode selector (Online requires user consent).
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    TtsVoiceMode.OFFLINE to stringResource(R.string.tts_mode_offline),
                    TtsVoiceMode.ONLINE to stringResource(R.string.tts_mode_online),
                ).forEach { (mode, label) ->
                    val selected = ttsState.voiceMode == mode
                    val isOnlineSelected = selected && mode == TtsVoiceMode.ONLINE
                    Surface(
                        onClick = { onSelectVoiceMode(mode) },
                        shape = RoundedCornerShape(10.dp),
                        color = when {
                            isOnlineSelected -> semantic.warningContainer
                            selected -> MaterialTheme.colorScheme.primaryContainer
                            else -> MaterialTheme.colorScheme.background
                        },
                        border = BorderStroke(
                            width = 1.dp,
                            color = when {
                                isOnlineSelected -> semantic.warning
                                selected -> MaterialTheme.colorScheme.primary
                                else -> semantic.borderSubtle
                            },
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("tts_mode_${mode.name.lowercase()}"),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 8.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                color = when {
                                    isOnlineSelected -> semantic.warning
                                    selected -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            ttsState.statusMessage?.let { statusText ->
                androidx.compose.material3.Surface(
                    color = bannerColor,
                    shape = RoundedCornerShape(10.dp),
                    border = when {
                        isRuntimeError -> BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f))
                        ttsState.hasVoiceIssue -> BorderStroke(1.dp, semantic.warning.copy(alpha = 0.4f))
                        else -> null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tts_status_banner"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (ttsState.hasError) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = stringResource(R.string.cd_error_icon),
                                tint = if (isRuntimeError) MaterialTheme.colorScheme.error else semantic.warning,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = bannerFg,
                        )
                    }
                }
            }

            if (ttsState.hasVoiceIssue) {
                OutlinedButton(
                    onClick = onOpenTtsSettings,
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("open_tts_settings_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = stringResource(R.string.cd_tts_settings_icon),
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.btn_open_tts_settings),
                        maxLines = 1,
                    )
                }
            }

            if (!ttsState.selectedVoiceName.isNullOrBlank()) {
                val netLabel = when (ttsState.selectedVoiceRequiresNetwork) {
                    true -> "да"
                    false -> "нет"
                    null -> "—"
                }
                Text(
                    text = stringResource(R.string.tts_voice_info_line, ttsState.selectedVoiceName, netLabel),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("tts_voice_info"),
                )
            }

            ttsState.lastFirstAudioMs?.let { firstAudioMs ->
                Text(
                    text = stringResource(R.string.tts_first_audio_line, "$firstAudioMs мс"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("tts_first_audio_info"),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(
                        R.string.tts_rate_label,
                        String.format(Locale.US, "%.2f", ttsState.speechRate),
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    value = ttsState.speechRate,
                    onValueChange = onRateChange,
                    valueRange = StreamingTtsManager.MIN_SPEECH_RATE..StreamingTtsManager.MAX_SPEECH_RATE,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tts_rate_slider"),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(
                        R.string.tts_pitch_label,
                        String.format(Locale.US, "%.2f", ttsState.pitch),
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    value = ttsState.pitch,
                    onValueChange = onPitchChange,
                    valueRange = StreamingTtsManager.MIN_PITCH..StreamingTtsManager.MAX_PITCH,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tts_pitch_slider"),
                )
            }

            OutlinedButton(
                onClick = onTestVoice,
                enabled = ttsState.availability != TtsAvailability.INITIALIZING,
                shape = MaterialTheme.shapes.medium,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("test_tts_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(R.string.cd_test_voice_icon),
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.btn_test_voice),
                    maxLines = 1,
                )
            }
        }
    }
}
