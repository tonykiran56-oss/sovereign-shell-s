package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.model.ByteFormatter
import com.example.model.ChatMode
import com.example.model.ChatTarget
import com.example.model.ComputeBackend
import com.example.model.EngineState
import com.example.ui.BenchmarkUiState
import com.example.ui.theme.AmberWarmup
import com.example.ui.theme.BioluminescentCyan
import com.example.ui.theme.EmeraldReady
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TitaniumBorder

/**
 * Compact obsidian dialog triggered by tapping the top status capsule.
 * Reuses existing BenchmarkViewModel actions without modifying business logic.
 */
@Composable
fun OrbQuickModelDialog(
    uiState: BenchmarkUiState,
    onDismiss: () -> Unit,
    onSelectMode: (ChatMode) -> Unit,
    onAssignModel: (String) -> Unit,
    onSelectBackend: (ComputeBackend) -> Unit,
    onLoadEngine: () -> Unit,
    onUnloadEngine: () -> Unit,
    onDownloadActiveModel: () -> Unit,
    onSelectTarget: (ChatTarget) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val isLoading = uiState.engineState is EngineState.Loading
    val isModelInstalled = !uiState.localModel.absolutePath.isNullOrBlank()

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .obsidianBevel(cornerRadius = 22.dp)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Модель и режим",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("quick_model_dialog_close"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Закрыть",
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // Target selector: Phone / PC
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(ChatTarget.PHONE to "Телефон", ChatTarget.PC to "ПК Agent").forEach { (target, label) ->
                    val selected = uiState.chatTarget == target
                    Surface(
                        onClick = { onSelectTarget(target) },
                        enabled = !uiState.isGenerating,
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) BioluminescentCyan.copy(alpha = 0.14f) else Color(0xFF0A0E15),
                        border = BorderStroke(
                            1.dp,
                            if (selected) BioluminescentCyan.copy(alpha = 0.55f) else TitaniumBorder,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("quick_target_${target.name.lowercase()}"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) BioluminescentCyan else TextSecondary,
                            )
                        }
                    }
                }
            }

            if (uiState.chatTarget == ChatTarget.PHONE) {
                // Mode selector (Chat, Reasoning, Code)
                Text(
                    text = "Режим чата",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ChatMode.entries.forEach { mode ->
                        val selected = uiState.activeMode == mode
                        Surface(
                            onClick = { onSelectMode(mode) },
                            enabled = !uiState.isGenerating && !uiState.isTransferring,
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) BioluminescentCyan.copy(alpha = 0.16f) else Color(0xFF0A0E15),
                            border = BorderStroke(
                                1.dp,
                                if (selected) BioluminescentCyan.copy(alpha = 0.55f) else TitaniumBorder,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("quick_mode_${mode.name.lowercase()}"),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            ) {
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (selected) TextPrimary else TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // Models list
                Text(
                    text = "Модель режима",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    uiState.modelCatalog.forEach { spec ->
                        val selected = spec.id == uiState.modelSpec.id
                        val installed = !uiState.localModelsById[spec.id]?.absolutePath.isNullOrBlank()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (selected) BioluminescentCyan.copy(alpha = 0.10f) else Color(0xFF0A0E15),
                                )
                                .clickable(enabled = !uiState.isGenerating && !uiState.isTransferring) {
                                    onAssignModel(spec.id)
                                }
                                .heightIn(min = 48.dp)
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("quick_model_${spec.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                selected && uiState.isEngineLoaded -> EmeraldReady
                                                selected && isLoading -> AmberWarmup
                                                installed -> TextSecondary
                                                else -> TextMuted.copy(alpha = 0.45f)
                                            },
                                        ),
                                )
                                Column {
                                    Text(
                                        text = spec.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (selected) TextPrimary else TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = if (installed) {
                                            "Установлена · ${ByteFormatter.formatBytes(spec.expectedSizeBytes)}"
                                        } else {
                                            "Не скачана · ${ByteFormatter.formatBytes(spec.expectedSizeBytes)}"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted,
                                    )
                                }
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Выбрана",
                                    tint = BioluminescentCyan,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                // Backend selector (CPU / GPU obeying BackendPolicy)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ComputeBackend.entries.forEach { backend ->
                        val allowed = backend in uiState.allowedBackends
                        val selected = uiState.selectedBackend == backend
                        Surface(
                            onClick = { onSelectBackend(backend) },
                            enabled = allowed && !uiState.isGenerating && !isLoading,
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) ObsidianSurface else Color(0xFF0A0E15),
                            border = BorderStroke(
                                1.dp,
                                if (selected) EmeraldReady.copy(alpha = 0.60f) else TitaniumBorder,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("quick_backend_${backend.name.lowercase()}"),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = backend.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = when {
                                        !allowed -> TextMuted.copy(alpha = 0.4f)
                                        selected -> EmeraldReady
                                        else -> TextSecondary
                                    },
                                )
                            }
                        }
                    }
                }

                if (!isModelInstalled) {
                    Button(
                        onClick = {
                            onDownloadActiveModel()
                            onDismiss()
                        },
                        enabled = !uiState.isTransferring,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BioluminescentCyan,
                            contentColor = Color(0xFF001C22),
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("quick_download_model_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = "Скачать (${ByteFormatter.formatBytes(uiState.modelSpec.expectedSizeBytes)})",
                            maxLines = 1,
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                onLoadEngine()
                                onDismiss()
                            },
                            enabled = !isLoading && !uiState.isGenerating,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BioluminescentCyan,
                                contentColor = Color(0xFF001C22),
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("quick_load_engine_button"),
                        ) {
                            if (isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = Color(0xFF001C22),
                                )
                            } else {
                                Text(text = if (uiState.isEngineLoaded) "Перезагрузить" else "Загрузить")
                            }
                        }

                        if (uiState.isEngineLoaded) {
                            OutlinedButton(
                                onClick = {
                                    onUnloadEngine()
                                    onDismiss()
                                },
                                enabled = !uiState.isGenerating,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, TitaniumBorder),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("quick_unload_engine_button"),
                            ) {
                                Text(text = "Выгрузить", color = TextSecondary)
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = TitaniumBorder)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Surface(
                    onClick = {
                        onDismiss()
                        onOpenSettings()
                    },
                    shape = RoundedCornerShape(10.dp),
                    color = Color.Transparent,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("quick_open_settings_button"),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    ) {
                        Text(
                            text = "Все настройки и модели →",
                            style = MaterialTheme.typography.labelMedium,
                            color = BioluminescentCyan,
                        )
                    }
                }
            }
        }
    }
}
