package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import com.example.model.BenchmarkMetrics
import com.example.model.ByteFormatter
import com.example.model.ComputeBackend
import com.example.model.EngineState
import com.example.ui.theme.SovereignTheme

@Composable
fun BackendSectionCard(
  selectedBackend: ComputeBackend,
  engineState: EngineState,
  canLoadModel: Boolean,
  onSelectBackend: (ComputeBackend) -> Unit,
  onLoadEngine: () -> Unit,
  onUnloadEngine: () -> Unit,
  onSwitchToCpu: () -> Unit,
  allowedBackends: List<ComputeBackend> = ComputeBackend.entries,
  restrictionNote: String? = null,
  modifier: Modifier = Modifier,
) {
  val semantic = SovereignTheme.semanticColors
  val isBusy = engineState is EngineState.Loading || engineState is EngineState.Generating
  val isReady = engineState is EngineState.Ready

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
          text = stringResource(R.string.section_backend_title),
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )

        if (engineState is EngineState.Loading) {
          CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.primary,
          )
        } else {
          Text(
            text = when (engineState) {
              is EngineState.Ready -> engineState.backend.label
              is EngineState.Generating -> "${engineState.backend.label} · ●"
              is EngineState.Error -> "Ошибка"
              else -> "—"
            },
            style = MaterialTheme.typography.labelMedium,
            color = when (engineState) {
              is EngineState.Ready, is EngineState.Generating -> MaterialTheme.colorScheme.primary
              is EngineState.Error -> MaterialTheme.colorScheme.error
              else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
          )
        }
      }

      // CPU / GPU segmented selector
      SingleChoiceSegmentedButtonRow(
        modifier = Modifier.fillMaxWidth(),
      ) {
        val entries = ComputeBackend.entries
        entries.forEachIndexed { index, backend ->
          val backendAllowed = backend in allowedBackends
          SegmentedButton(
            selected = selectedBackend == backend,
            onClick = { onSelectBackend(backend) },
            enabled = !isBusy && backendAllowed,
            shape = SegmentedButtonDefaults.itemShape(index = index, count = entries.size),
            modifier = Modifier
              .height(48.dp)
              .testTag("backend_${backend.name.lowercase()}_button"),
            icon = {
              Icon(
                imageVector = if (backend == ComputeBackend.CPU) Icons.Outlined.Memory else Icons.Rounded.Bolt,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
              )
            },
          ) {
            Text(
              text = backend.label,
              style = MaterialTheme.typography.labelLarge,
              maxLines = 1,
            )
          }
        }
      }

      if (!restrictionNote.isNullOrBlank()) {
        Surface(
          color = semantic.warningContainer,
          shape = MaterialTheme.shapes.small,
          modifier = Modifier
            .fillMaxWidth()
            .testTag("backend_restriction_note"),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Outlined.ErrorOutline,
              contentDescription = stringResource(R.string.cd_error_icon),
              tint = semantic.warning,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = restrictionNote,
              style = MaterialTheme.typography.bodySmall,
              color = semantic.warning,
            )
          }
        }
      }

      // Status caption
      val caption = when (engineState) {
        EngineState.Unloaded -> stringResource(R.string.backend_hint_unloaded)
        is EngineState.Loading -> stringResource(R.string.backend_hint_loading, engineState.backend.label)
        is EngineState.Ready -> stringResource(
          R.string.backend_hint_ready,
          engineState.backend.label,
          ByteFormatter.formatDurationMs(engineState.loadDurationMs),
        )
        is EngineState.Generating -> stringResource(R.string.backend_hint_generating, engineState.backend.label)
        is EngineState.Error -> stringResource(R.string.backend_hint_gpu_error)
      }
      if (engineState !is EngineState.Error) {
        Text(
          text = caption,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      // Explicit GPU / Engine error banner with optional CPU switch (never silent fallback)
      AnimatedVisibility(visible = engineState is EngineState.Error) {
        val err = engineState as? EngineState.Error
        if (err != null) {
          Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier
              .fillMaxWidth()
              .testTag("engine_error_banner"),
          ) {
            Column(
              modifier = Modifier.padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(
                  imageVector = Icons.Outlined.ErrorOutline,
                  contentDescription = stringResource(R.string.cd_error_icon),
                  tint = MaterialTheme.colorScheme.error,
                  modifier = Modifier
                    .padding(top = 2.dp)
                    .size(18.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  if (err.offerCpuSwitch) {
                    Text(
                      text = stringResource(R.string.backend_hint_gpu_error),
                      style = MaterialTheme.typography.titleSmall,
                      color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                  }
                  Text(
                    text = err.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                  )
                }
              }
              if (err.offerCpuSwitch) {
                Button(
                  onClick = onSwitchToCpu,
                  colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                  ),
                  modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("switch_to_cpu_button"),
                  shape = MaterialTheme.shapes.medium,
                ) {
                  Text(
                    text = stringResource(R.string.btn_switch_to_cpu),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }
            }
          }
        }
      }

      // Load / Unload buttons
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (isReady || engineState is EngineState.Generating) {
          OutlinedButton(
            onClick = onUnloadEngine,
            modifier = Modifier
              .fillMaxWidth()
              .height(48.dp)
              .testTag("unload_engine_button"),
            shape = MaterialTheme.shapes.medium,
          ) {
            Icon(
              imageVector = Icons.Rounded.PowerSettingsNew,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
              text = stringResource(R.string.btn_unload_engine),
              maxLines = 1,
            )
          }
        } else {
          Button(
            onClick = onLoadEngine,
            enabled = canLoadModel && engineState !is EngineState.Loading,
            modifier = Modifier
              .fillMaxWidth()
              .height(48.dp)
              .testTag("load_engine_button"),
            shape = MaterialTheme.shapes.medium,
          ) {
            Text(
              text = stringResource(R.string.btn_load_engine),
              maxLines = 1,
            )
          }
        }
      }
    }
  }
}

@Composable
fun MetricsSectionCard(
  metrics: BenchmarkMetrics,
  onCopyReport: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val semantic = SovereignTheme.semanticColors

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
          text = stringResource(R.string.section_metrics_title),
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )

        OutlinedButton(
          onClick = onCopyReport,
          modifier = Modifier
            .height(48.dp)
            .testTag("copy_report_button"),
          shape = MaterialTheme.shapes.medium,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
          Icon(
            imageVector = Icons.Outlined.ContentCopy,
            contentDescription = stringResource(R.string.cd_copy_report_icon),
            modifier = Modifier.size(16.dp),
          )
          Spacer(Modifier.width(6.dp))
          Text(
            text = stringResource(R.string.btn_copy_report),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      // 2-column metric grid
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        MetricTile(
          label = stringResource(R.string.metric_engine_load),
          value = ByteFormatter.formatDurationMs(metrics.engineLoadMs),
          modifier = Modifier.weight(1f),
        )
        MetricTile(
          label = stringResource(R.string.metric_ttft),
          value = ByteFormatter.formatDurationMs(metrics.timeToFirstTokenMs),
          modifier = Modifier.weight(1f),
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        MetricTile(
          label = stringResource(R.string.metric_total_time),
          value = ByteFormatter.formatDurationMs(metrics.totalGenerationMs),
          modifier = Modifier.weight(1f),
        )
        MetricTile(
          label = stringResource(R.string.metric_chars),
          value = if (metrics.responseCharCount > 0) metrics.responseCharCount.toString() else "—",
          modifier = Modifier.weight(1f),
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        MetricTile(
          label = stringResource(R.string.metric_prompt_chars),
          value = if (metrics.promptCharCount > 0) "${metrics.promptCharCount}" else "—",
          modifier = Modifier.weight(1f),
        )
        MetricTile(
          label = stringResource(R.string.metric_backend),
          value = metrics.actualBackend ?: stringResource(R.string.metric_empty),
          accent = metrics.actualBackend != null,
          modifier = Modifier.weight(1f),
        )
      }
    }
  }
}

@Composable
private fun MetricTile(
  label: String,
  value: String,
  modifier: Modifier = Modifier,
  accent: Boolean = false,
) {
  Surface(
    modifier = modifier,
    shape = MaterialTheme.shapes.small,
    color = if (accent) {
      MaterialTheme.colorScheme.primaryContainer
    } else {
      MaterialTheme.colorScheme.surfaceVariant
    },
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.bodySmall,
        color = if (accent) {
          MaterialTheme.colorScheme.onPrimaryContainer
        } else {
          MaterialTheme.colorScheme.onSurfaceVariant
        },
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = value,
        style = MaterialTheme.typography.labelMedium,
        color = if (accent) {
          MaterialTheme.colorScheme.primary
        } else {
          MaterialTheme.colorScheme.onSurface
        },
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}
