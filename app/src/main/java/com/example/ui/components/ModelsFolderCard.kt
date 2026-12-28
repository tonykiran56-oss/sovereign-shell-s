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
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import com.example.model.FolderModelEntry
import com.example.model.ModelTransferState
import com.example.model.ModelsFolderState
import com.example.ui.theme.SovereignTheme

@Composable
fun ModelsFolderCard(
  folderState: ModelsFolderState,
  transferState: ModelTransferState,
  isTransferring: Boolean,
  onChooseFolder: () -> Unit,
  onRefreshFolder: () -> Unit,
  onImportEntry: (FolderModelEntry) -> Unit,
  onCancelImport: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val semantic = SovereignTheme.semanticColors
  val hasFolder = !folderState.folderUriString.isNullOrBlank()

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
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(R.string.folder_section_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          if (hasFolder && !folderState.folderDisplayName.isNullOrBlank()) {
            Text(
              text = folderState.folderDisplayName,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }

        if (hasFolder) {
          IconButton(
            onClick = onRefreshFolder,
            enabled = !folderState.isScanning && !isTransferring,
            modifier = Modifier.testTag("refresh_folder_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Refresh,
              contentDescription = stringResource(R.string.btn_refresh_folder),
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(20.dp),
            )
          }
        }
      }

      OutlinedButton(
        onClick = onChooseFolder,
        enabled = !isTransferring,
        modifier = Modifier
          .fillMaxWidth()
          .height(48.dp)
          .testTag("choose_models_folder_button"),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
      ) {
        Icon(
          imageVector = Icons.Outlined.FolderOpen,
          contentDescription = stringResource(R.string.cd_folder_icon),
          modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
          text = stringResource(R.string.btn_choose_models_folder),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      if (!hasFolder && folderState.errorMessage.isNullOrBlank()) {
        Text(
          text = stringResource(R.string.folder_not_selected_hint),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      if (folderState.isScanning) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.primary,
          )
          Text(
            text = stringResource(R.string.folder_scanning),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      if (!folderState.errorMessage.isNullOrBlank()) {
        Surface(
          color = semantic.warningContainer,
          shape = MaterialTheme.shapes.small,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Outlined.ErrorOutline,
              contentDescription = stringResource(R.string.cd_error_icon),
              tint = semantic.warning,
              modifier = Modifier.size(18.dp),
            )
            Text(
              text = folderState.errorMessage,
              style = MaterialTheme.typography.bodySmall,
              color = semantic.warning,
            )
          }
        }
      }

      if (hasFolder && !folderState.isScanning && folderState.errorMessage.isNullOrBlank() && folderState.files.isEmpty()) {
        Text(
          text = stringResource(R.string.folder_empty_hint),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      folderState.files.forEachIndexed { index, entry ->
        val isImportingThis = transferState is ModelTransferState.Importing &&
          folderState.activeImportUriString == entry.uriString
        FolderModelRow(
          entry = entry,
          index = index,
          isImportingThis = isImportingThis,
          importingState = if (isImportingThis) transferState else null,
          isTransferring = isTransferring,
          onImportClick = { onImportEntry(entry) },
          onCancelImport = onCancelImport,
        )
      }
    }
  }
}

@Composable
private fun FolderModelRow(
  entry: FolderModelEntry,
  index: Int,
  isImportingThis: Boolean,
  importingState: ModelTransferState.Importing?,
  isTransferring: Boolean,
  onImportClick: () -> Unit,
  onCancelImport: () -> Unit,
) {
  val semantic = SovereignTheme.semanticColors
  Surface(
    color = MaterialTheme.colorScheme.background,
    shape = RoundedCornerShape(10.dp),
    border = BorderStroke(1.dp, semantic.borderSubtle),
    modifier = Modifier
      .fillMaxWidth()
      .testTag("folder_model_row_$index"),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = entry.displayName,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          val sizeText = if (entry.sizeBytes > 0L) ByteFormatter.formatBytes(entry.sizeBytes) else "—"
          Text(
            text = if (!entry.matchedCatalogName.isNullOrBlank()) {
              "$sizeText · ${entry.matchedCatalogName}"
            } else {
              sizeText
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }

        Spacer(Modifier.width(8.dp))

        Surface(
          color = if (entry.isInstalled) {
            MaterialTheme.colorScheme.primaryContainer
          } else {
            MaterialTheme.colorScheme.surfaceVariant
          },
          shape = RoundedCornerShape(6.dp),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            if (entry.isInstalled) {
              Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = stringResource(R.string.cd_verified_icon),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(12.dp),
              )
            }
            Text(
              text = stringResource(
                if (entry.isInstalled) R.string.folder_item_installed else R.string.folder_item_not_installed,
              ),
              style = MaterialTheme.typography.labelSmall,
              color = if (entry.isInstalled) {
                MaterialTheme.colorScheme.primary
              } else {
                MaterialTheme.colorScheme.onSurfaceVariant
              },
              maxLines = 1,
            )
          }
        }
      }

      if (isImportingThis && importingState != null) {
        if (importingState.totalBytes > 0L) {
          LinearProgressIndicator(
            progress = {
              (importingState.copiedBytes.toFloat() / importingState.totalBytes.toFloat()).coerceIn(0f, 1f)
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
          text = if (importingState.totalBytes > 0L) {
            stringResource(
              R.string.msg_importing_progress_total,
              ByteFormatter.formatBytes(importingState.copiedBytes),
              ByteFormatter.formatBytes(importingState.totalBytes),
            )
          } else {
            stringResource(
              R.string.msg_importing_progress,
              ByteFormatter.formatBytes(importingState.copiedBytes),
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
            .testTag("folder_cancel_import_button"),
          shape = MaterialTheme.shapes.medium,
        ) {
          Text(
            text = stringResource(R.string.btn_cancel_import),
            maxLines = 1,
          )
        }
      } else {
        Button(
          onClick = onImportClick,
          enabled = !isTransferring,
          shape = MaterialTheme.shapes.medium,
          contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
          modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("folder_import_button_$index"),
        ) {
          Text(
            text = stringResource(R.string.btn_import_file),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
  }
}
