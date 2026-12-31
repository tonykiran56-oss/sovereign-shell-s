package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.ByteFormatter
import com.example.model.ChatMode
import com.example.model.EngineState
import com.example.model.LocalModelInfo
import com.example.model.ModelSpec
import com.example.ui.theme.SovereignTheme

@Composable
fun ChatModeSectionCard(
    catalog: List<ModelSpec>,
    activeMode: ChatMode,
    modeModelAssignments: Map<ChatMode, String>,
    localModelsById: Map<String, LocalModelInfo>,
    engineState: EngineState,
    isGenerating: Boolean,
    isTransferring: Boolean,
    onSelectMode: (ChatMode) -> Unit,
    onAssignModel: (String) -> Unit,
    onDownloadActiveModel: () -> Unit,
    modifier: Modifier = Modifier,
    totalRamGb: Int = 0,
) {
    val semantic = SovereignTheme.semanticColors
    val assignedModelId = modeModelAssignments[activeMode] ?: activeMode.defaultModelId
    val activeSpec = catalog.firstOrNull { it.id == assignedModelId } ?: catalog.firstOrNull()
    val activeLocalModel = activeSpec?.let { localModelsById[it.id] }
    val isModelInstalled = !activeLocalModel?.absolutePath.isNullOrBlank()
    val isLoading = engineState is EngineState.Loading

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, semantic.borderSubtle),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.section_chat_modes_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .size(18.dp)
                            .testTag("mode_loading_indicator"),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            // 3 modes only: Chat, Reasoning, Code (no Photo mode).
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ChatMode.entries.forEach { mode ->
                    val selected = activeMode == mode
                    val icon = when (mode) {
                        ChatMode.CHAT -> Icons.Rounded.ChatBubbleOutline
                        ChatMode.REASONING -> Icons.Rounded.Psychology
                        ChatMode.CODE -> Icons.Outlined.Code
                    }
                    Surface(
                        onClick = { onSelectMode(mode) },
                        enabled = !isGenerating,
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.background
                        },
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else semantic.borderSubtle,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("chat_mode_${mode.name.lowercase()}"),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 6.dp),
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = mode.label,
                                tint = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (isGenerating) {
                Text(
                    text = stringResource(R.string.chat_mode_generating_lock),
                    style = MaterialTheme.typography.bodySmall,
                    color = semantic.warning,
                    modifier = Modifier.testTag("mode_generating_lock_hint"),
                )
            }

            // Selectable model assigned to the current mode.
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.chat_mode_model_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // 2-column grid so 4+ catalog models remain legible on compact phones.
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    catalog.chunked(2).forEach { rowSpecs ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowSpecs.forEach { spec ->
                                val selected = spec.id == activeSpec?.id
                                val installed = !localModelsById[spec.id]?.absolutePath.isNullOrBlank()
                                val hasLowRamWarning = spec.lowRamWarning(totalRamGb) != null
                                Surface(
                                    onClick = { onAssignModel(spec.id) },
                                    enabled = !isGenerating,
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.background
                                    },
                                    border = BorderStroke(
                                        width = 1.dp,
                                        color = when {
                                            selected -> MaterialTheme.colorScheme.secondary
                                            hasLowRamWarning -> semantic.warning.copy(alpha = 0.45f)
                                            else -> semantic.borderSubtle
                                        },
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(52.dp)
                                        .testTag("mode_model_${spec.id}"),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalArrangement = Arrangement.Center,
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Text(
                                            text = spec.displayName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.onSecondaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = when {
                                                installed -> stringResource(R.string.model_status_downloaded)
                                                hasLowRamWarning -> "${ByteFormatter.formatBytes(spec.expectedSizeBytes)} · <${spec.recommendedMinRamGb} ГБ"
                                                else -> ByteFormatter.formatBytes(spec.expectedSizeBytes)
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = when {
                                                installed -> MaterialTheme.colorScheme.secondary
                                                hasLowRamWarning -> semantic.warning
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            if (rowSpecs.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            val lowRamMessage = activeSpec?.lowRamWarning(totalRamGb)
            if (!lowRamMessage.isNullOrBlank()) {
                Surface(
                    color = semantic.warningContainer,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, semantic.warning.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("model_low_ram_warning"),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = "Предупреждение об ОЗУ",
                            tint = semantic.warning,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = lowRamMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = semantic.warning,
                        )
                    }
                }
            }

            if (isLoading && activeSpec != null) {
                val backendLabel = (engineState as EngineState.Loading).backend.label
                Text(
                    text = stringResource(
                        R.string.chat_mode_loading_model,
                        activeSpec.displayName,
                        backendLabel,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            AnimatedVisibility(visible = activeSpec != null && !isModelInstalled && !isTransferring) {
                activeSpec?.let { spec ->
                    val sizeText = ByteFormatter.formatBytes(spec.expectedSizeBytes)
                    Surface(
                        color = semantic.warningContainer,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, semantic.warning.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("mode_missing_model_banner"),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = stringResource(R.string.cd_error_icon),
                                    tint = semantic.warning,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = if (spec.isDownloadMetadataComplete) {
                                        stringResource(
                                            R.string.chat_mode_missing_model_hint,
                                            spec.displayName,
                                            sizeText,
                                        )
                                    } else {
                                        "${spec.displayName}: не зафиксирована ревизия (TODO) — скачивание отключено, используйте импорт файла."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = semantic.warning,
                                )
                            }
                            Button(
                                onClick = onDownloadActiveModel,
                                enabled = spec.isDownloadMetadataComplete,
                                shape = MaterialTheme.shapes.medium,
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("mode_download_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = stringResource(R.string.cd_download_icon),
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = if (spec.isDownloadMetadataComplete) {
                                        stringResource(R.string.btn_download_with_size, sizeText)
                                    } else {
                                        "Скачивание недоступно (TODO)"
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
