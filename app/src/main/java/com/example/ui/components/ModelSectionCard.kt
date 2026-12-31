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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.ByteFormatter
import com.example.model.LocalModelInfo
import com.example.model.ModelSpec
import com.example.model.ModelTransferState
import com.example.model.ModelVerificationStatus
import com.example.ui.theme.SovereignTheme

@Composable
fun ModelSectionCard(
  modelSpec: ModelSpec,
  localModel: LocalModelInfo,
  availableStorageBytes: Long,
  transferState: ModelTransferState,
  onStartOrResumeDownload: (forceRestart: Boolean) -> Unit,
  onPauseDownload: () -> Unit,
  onImportClick: () -> Unit,
  onDeleteModel: () -> Unit,
  onDeletePartial: () -> Unit,
  onCancelImport: () -> Unit = {},
  modifier: Modifier = Modifier,
  totalRamGb: Int = 0,
) {
  val semantic = SovereignTheme.semanticColors
  val isTransferring = transferState is ModelTransferState.CheckingSpace ||
    transferState is ModelTransferState.Downloading ||
    transferState is ModelTransferState.Verifying ||
    transferState is ModelTransferState.Importing
  val hasModel = !localModel.absolutePath.isNullOrBlank()
  val hasPartial = localModel.partialBytes > 0L && !hasModel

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
      // Header row
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(R.string.section_model_title),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(Modifier.height(2.dp))
          Text(
            text = if (localModel.isImported && hasModel) localModel.fileName else modelSpec.displayName,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }

        if (hasModel) {
          IconButton(
            onClick = onDeleteModel,
            enabled = !isTransferring,
            modifier = Modifier.testTag("delete_model_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.DeleteOutline,
              contentDescription = stringResource(R.string.cd_delete_icon),
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(20.dp),
            )
          }
        }
      }

      // Metadata pills row
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        InfoTag(
          text = ByteFormatter.formatBytes(
            if (hasModel) localModel.sizeBytes else modelSpec.expectedSizeBytes,
          ),
        )
        InfoTag(
          text = modelSpec.license,
        )
        modelSpec.shortRevision?.let { rev ->
          InfoTag(text = "rev $rev")
        }
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Icon(
            imageVector = Icons.Outlined.Storage,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp),
          )
          Text(
            text = stringResource(
              R.string.model_free_space_label,
              ByteFormatter.formatBytes(availableStorageBytes),
            ),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      val lowRamWarning = modelSpec.lowRamWarning(totalRamGb)
      if (!lowRamWarning.isNullOrBlank()) {
        Surface(
          color = semantic.warningContainer,
          shape = RoundedCornerShape(10.dp),
          border = BorderStroke(1.dp, semantic.warning.copy(alpha = 0.45f)),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("model_card_low_ram_warning"),
        ) {
          Text(
            text = lowRamWarning,
            style = MaterialTheme.typography.bodySmall,
            color = semantic.warning,
            modifier = Modifier.padding(10.dp),
          )
        }
      }

      if (!modelSpec.isDownloadMetadataComplete && !hasModel) {
        Surface(
          color = semantic.warningContainer,
          shape = RoundedCornerShape(10.dp),
          border = BorderStroke(1.dp, semantic.warning.copy(alpha = 0.45f)),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("model_card_metadata_todo"),
        ) {
          Text(
            text = "TODO: не зафиксирована ревизия/размер/SHA-256 — скачивание недоступно. Импортируйте локальный .litertlm вручную.",
            style = MaterialTheme.typography.bodySmall,
            color = semantic.warning,
            modifier = Modifier.padding(10.dp),
          )
        }
      }

      // Verification status line
      ModelStatusRow(localModel = localModel, modelSpec = modelSpec)

      // Active transfer progress / error details
      AnimatedVisibility(visible = transferState !is ModelTransferState.Idle) {
        TransferStatusBlock(
          transferState = transferState,
          onRetryDownload = { onStartOrResumeDownload(true) },
          onCancelImport = onCancelImport,
        )
      }

      // Action buttons
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (transferState is ModelTransferState.Downloading || transferState is ModelTransferState.Verifying) {
          OutlinedButton(
            onClick = onPauseDownload,
            modifier = Modifier
              .fillMaxWidth()
              .height(48.dp)
              .testTag("pause_download_button"),
            shape = MaterialTheme.shapes.medium,
          ) {
            Icon(
              imageVector = Icons.Rounded.Pause,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
              text = stringResource(R.string.btn_pause_download),
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        } else if (!hasModel) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Button(
              onClick = { onStartOrResumeDownload(false) },
              enabled = !isTransferring && modelSpec.isDownloadMetadataComplete,
              modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("download_model_button"),
              shape = MaterialTheme.shapes.medium,
            ) {
              Icon(
                imageVector = if (hasPartial) Icons.Rounded.PlayArrow else Icons.Rounded.Download,
                contentDescription = stringResource(R.string.cd_download_icon),
                modifier = Modifier.size(18.dp),
              )
              Spacer(Modifier.width(8.dp))
              Text(
                text = if (hasPartial) {
                  stringResource(R.string.btn_resume_download)
                } else {
                  stringResource(R.string.btn_download_model)
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }

            if (hasPartial) {
              OutlinedButton(
                onClick = onDeletePartial,
                enabled = !isTransferring,
                modifier = Modifier
                  .height(48.dp)
                  .testTag("delete_partial_button"),
                shape = MaterialTheme.shapes.medium,
              ) {
                Icon(
                  imageVector = Icons.Outlined.DeleteOutline,
                  contentDescription = stringResource(R.string.cd_delete_icon),
                  modifier = Modifier.size(18.dp),
                )
              }
            }
          }
        }

        OutlinedButton(
          onClick = onImportClick,
          enabled = !isTransferring,
          modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("import_model_button"),
          shape = MaterialTheme.shapes.medium,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
          Icon(
            imageVector = Icons.Outlined.FolderOpen,
            contentDescription = stringResource(R.string.cd_import_icon),
            modifier = Modifier.size(18.dp),
          )
          Spacer(Modifier.width(8.dp))
          Text(
            text = stringResource(R.string.btn_import_model),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
  }
}

@Composable
private fun InfoTag(text: String) {
  Surface(
    color = MaterialTheme.colorScheme.surfaceVariant,
    shape = RoundedCornerShape(6.dp),
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
      maxLines = 1,
    )
  }
}

@Composable
private fun ModelStatusRow(
  localModel: LocalModelInfo,
  modelSpec: ModelSpec,
) {
  val semantic = SovereignTheme.semanticColors
  val (icon, tint, bgColor, text) = when (localModel.verificationStatus) {
    ModelVerificationStatus.VERIFIED -> StatusStyle(
      icon = Icons.Outlined.VerifiedUser,
      tint = MaterialTheme.colorScheme.primary,
      container = MaterialTheme.colorScheme.primaryContainer,
      label = stringResource(R.string.model_sha_verified),
    )
    ModelVerificationStatus.CUSTOM_HASH_COMPUTED -> StatusStyle(
      icon = Icons.Outlined.ErrorOutline,
      tint = semantic.warning,
      container = semantic.warningContainer,
      label = stringResource(R.string.model_sha_custom),
    )
    ModelVerificationStatus.PARTIAL -> StatusStyle(
      icon = Icons.Rounded.Download,
      tint = semantic.warning,
      container = semantic.warningContainer,
      label = stringResource(
        R.string.model_sha_partial,
        ByteFormatter.formatBytes(localModel.partialBytes),
        ByteFormatter.formatBytes(modelSpec.expectedSizeBytes),
      ),
    )
    ModelVerificationStatus.HASH_MISMATCH -> StatusStyle(
      icon = Icons.Outlined.ErrorOutline,
      tint = MaterialTheme.colorScheme.error,
      container = MaterialTheme.colorScheme.errorContainer,
      label = stringResource(R.string.model_sha_mismatch),
    )
    ModelVerificationStatus.MISSING -> StatusStyle(
      icon = Icons.Outlined.ErrorOutline,
      tint = MaterialTheme.colorScheme.onSurfaceVariant,
      container = MaterialTheme.colorScheme.surfaceVariant,
      label = stringResource(R.string.model_sha_missing),
    )
  }

  Surface(
    color = bgColor,
    shape = MaterialTheme.shapes.small,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 10.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = tint,
        modifier = Modifier.size(16.dp),
      )
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = text,
          style = MaterialTheme.typography.bodySmall,
          color = tint,
        )
        if (!localModel.sha256.isNullOrBlank()) {
          Text(
            text = "SHA256: ${localModel.sha256.take(16)}…${localModel.sha256.takeLast(8)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
  }
}

private data class StatusStyle(
  val icon: androidx.compose.ui.graphics.vector.ImageVector,
  val tint: androidx.compose.ui.graphics.Color,
  val container: androidx.compose.ui.graphics.Color,
  val label: String,
)

@Composable
private fun TransferStatusBlock(
  transferState: ModelTransferState,
  onRetryDownload: () -> Unit,
  onCancelImport: () -> Unit,
) {
  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    when (transferState) {
      ModelTransferState.CheckingSpace -> {
        LinearProgressIndicator(
          modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp)),
        )
        Text(
          text = stringResource(R.string.msg_checking_space),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      is ModelTransferState.Downloading -> {
        val fraction = if (transferState.totalBytes > 0L) {
          (transferState.downloadedBytes.toFloat() / transferState.totalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
          0f
        }
        LinearProgressIndicator(
          progress = { fraction },
          modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp)),
        )
        Text(
          text = stringResource(
            R.string.msg_downloading_progress,
            ByteFormatter.formatBytes(transferState.downloadedBytes),
            ByteFormatter.formatBytes(transferState.totalBytes),
            ByteFormatter.formatSpeed(transferState.bytesPerSecond),
          ),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      is ModelTransferState.Verifying -> {
        LinearProgressIndicator(
          progress = { transferState.progressFraction.coerceIn(0f, 1f) },
          modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp)),
          color = MaterialTheme.colorScheme.secondary,
        )
        Text(
          text = stringResource(
            R.string.msg_verifying_progress,
            (transferState.progressFraction * 100f).toInt().coerceIn(0, 100),
          ),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.secondary,
        )
      }
      is ModelTransferState.Importing -> {
        if (transferState.totalBytes > 0L) {
          LinearProgressIndicator(
            progress = {
              (transferState.copiedBytes.toFloat() / transferState.totalBytes.toFloat()).coerceIn(0f, 1f)
            },
            modifier = Modifier
              .fillMaxWidth()
              .height(6.dp)
              .clip(RoundedCornerShape(3.dp)),
          )
        } else {
          LinearProgressIndicator(
            modifier = Modifier
              .fillMaxWidth()
              .height(6.dp)
              .clip(RoundedCornerShape(3.dp)),
          )
        }
        Text(
          text = if (transferState.totalBytes > 0L) {
            stringResource(
              R.string.msg_importing_progress_total,
              ByteFormatter.formatBytes(transferState.copiedBytes),
              ByteFormatter.formatBytes(transferState.totalBytes),
            )
          } else {
            stringResource(
              R.string.msg_importing_progress,
              ByteFormatter.formatBytes(transferState.copiedBytes),
            )
          },
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(
          onClick = onCancelImport,
          modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("cancel_import_button"),
          shape = MaterialTheme.shapes.medium,
        ) {
          Text(
            text = stringResource(R.string.btn_cancel_import),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
      is ModelTransferState.Paused -> {
        val fraction = if (transferState.totalBytes > 0L) {
          (transferState.downloadedBytes.toFloat() / transferState.totalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
          0f
        }
        LinearProgressIndicator(
          progress = { fraction },
          modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp)),
          color = SovereignTheme.semanticColors.warning,
        )
        Text(
          text = stringResource(R.string.msg_download_cancelled),
          style = MaterialTheme.typography.labelSmall,
          color = SovereignTheme.semanticColors.warning,
        )
      }
      is ModelTransferState.Error -> {
        Surface(
          color = MaterialTheme.colorScheme.errorContainer,
          shape = MaterialTheme.shapes.small,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text = transferState.message,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onErrorContainer,
            )
            if (transferState.isHashMismatch) {
              Button(
                onClick = onRetryDownload,
                colors = ButtonDefaults.buttonColors(
                  containerColor = MaterialTheme.colorScheme.error,
                  contentColor = MaterialTheme.colorScheme.onError,
                ),
                modifier = Modifier
                  .height(48.dp)
                  .testTag("redownload_button"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Refresh,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.btn_redownload))
              }
            }
          }
        }
      }
      ModelTransferState.Idle -> Unit
    }
  }
}
