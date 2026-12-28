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
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.ChatTarget
import com.example.model.PcAgentUiState
import com.example.ui.theme.SovereignTheme

@Composable
fun PcAgentSectionCard(
  chatTarget: ChatTarget,
  pcState: PcAgentUiState,
  isGenerating: Boolean,
  onSelectTarget: (ChatTarget) -> Unit,
  onHostChange: (String) -> Unit,
  onTokenDraftChange: (String) -> Unit,
  onSaveToken: () -> Unit,
  onClearToken: () -> Unit,
  onTestConnection: () -> Unit,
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
          text = stringResource(R.string.section_target_title),
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        if (chatTarget == ChatTarget.PC) {
          Surface(
            color = if (pcState.isReachable) {
              MaterialTheme.colorScheme.secondaryContainer
            } else {
              semantic.warningContainer
            },
            shape = RoundedCornerShape(6.dp),
          ) {
            Text(
              text = stringResource(R.string.pc_agent_badge),
              style = MaterialTheme.typography.labelSmall,
              color = if (pcState.isReachable) {
                MaterialTheme.colorScheme.secondary
              } else {
                semantic.warning
              },
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            )
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        ChatTarget.entries.forEach { target ->
          val selected = chatTarget == target
          val icon = when (target) {
            ChatTarget.PHONE -> Icons.Outlined.Smartphone
            ChatTarget.PC -> Icons.Outlined.Computer
          }
          val tag = when (target) {
            ChatTarget.PHONE -> "target_phone_button"
            ChatTarget.PC -> "target_pc_button"
          }
          Surface(
            onClick = { onSelectTarget(target) },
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
              .testTag(tag),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.Center,
              modifier = Modifier.padding(horizontal = 8.dp),
            ) {
              Icon(
                imageVector = icon,
                contentDescription = target.label,
                tint = if (selected) {
                  MaterialTheme.colorScheme.primary
                } else {
                  MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(18.dp),
              )
              Spacer(Modifier.width(6.dp))
              Text(
                text = target.label,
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

      AnimatedVisibility(visible = chatTarget == ChatTarget.PC) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Text(
            text = stringResource(R.string.pc_agent_http_policy_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )

          OutlinedTextField(
            value = pcState.host,
            onValueChange = onHostChange,
            enabled = !isGenerating,
            singleLine = true,
            label = { Text(stringResource(R.string.pc_host_label)) },
            placeholder = { Text(stringResource(R.string.pc_host_placeholder)) },
            shape = MaterialTheme.shapes.medium,
            colors = OutlinedTextFieldDefaults.colors(
              focusedBorderColor = MaterialTheme.colorScheme.primary,
              unfocusedBorderColor = MaterialTheme.colorScheme.outline,
              focusedContainerColor = MaterialTheme.colorScheme.background,
              unfocusedContainerColor = MaterialTheme.colorScheme.background,
            ),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("pc_host_input"),
          )

          OutlinedTextField(
            value = pcState.tokenDraft,
            onValueChange = onTokenDraftChange,
            enabled = !isGenerating,
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            leadingIcon = {
              Icon(
                imageVector = Icons.Outlined.Key,
                contentDescription = stringResource(R.string.cd_pc_token_icon),
                modifier = Modifier.size(18.dp),
              )
            },
            label = { Text(stringResource(R.string.pc_token_label)) },
            placeholder = {
              Text(
                if (pcState.hasSavedToken) {
                  stringResource(R.string.pc_token_saved_placeholder)
                } else {
                  stringResource(R.string.pc_token_empty_placeholder)
                },
              )
            },
            supportingText = {
              Text(
                text = if (pcState.hasSavedToken) {
                  stringResource(R.string.pc_token_keystore_saved)
                } else {
                  stringResource(R.string.pc_token_keystore_missing)
                },
                style = MaterialTheme.typography.labelSmall,
              )
            },
            shape = MaterialTheme.shapes.medium,
            colors = OutlinedTextFieldDefaults.colors(
              focusedBorderColor = MaterialTheme.colorScheme.primary,
              unfocusedBorderColor = MaterialTheme.colorScheme.outline,
              focusedContainerColor = MaterialTheme.colorScheme.background,
              unfocusedContainerColor = MaterialTheme.colorScheme.background,
            ),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("pc_token_input"),
          )

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedButton(
              onClick = onSaveToken,
              enabled = !isGenerating && pcState.tokenDraft.isNotBlank(),
              shape = MaterialTheme.shapes.medium,
              contentPadding = PaddingValues(horizontal = 12.dp),
              modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("pc_save_token_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.Save,
                contentDescription = stringResource(R.string.cd_save_pc_token),
                modifier = Modifier.size(18.dp),
              )
              Spacer(Modifier.width(6.dp))
              Text(
                text = stringResource(R.string.btn_save_token),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }

            if (pcState.hasSavedToken) {
              OutlinedButton(
                onClick = onClearToken,
                enabled = !isGenerating,
                shape = MaterialTheme.shapes.medium,
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier
                  .height(48.dp)
                  .testTag("pc_clear_token_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.DeleteOutline,
                  contentDescription = stringResource(R.string.cd_clear_pc_token),
                  modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                  text = stringResource(R.string.btn_clear_token),
                  maxLines = 1,
                )
              }
            }
          }

          Button(
            onClick = onTestConnection,
            enabled = !isGenerating && !pcState.isChecking,
            shape = MaterialTheme.shapes.medium,
            contentPadding = PaddingValues(horizontal = 16.dp),
            modifier = Modifier
              .fillMaxWidth()
              .height(48.dp)
              .testTag("pc_test_connection_button"),
          ) {
            if (pcState.isChecking) {
              CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary,
              )
            } else {
              Icon(
                imageVector = Icons.Outlined.NetworkCheck,
                contentDescription = stringResource(R.string.cd_test_pc_connection),
                modifier = Modifier.size(18.dp),
              )
            }
            Spacer(Modifier.width(8.dp))
            Text(
              text = stringResource(R.string.btn_pc_test_connection),
              maxLines = 1,
            )
          }

          val statusText = pcState.errorMessage ?: pcState.connectionStatus
          if (!statusText.isNullOrBlank()) {
            val isError = !pcState.errorMessage.isNullOrBlank()
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = if (isError) {
                MaterialTheme.colorScheme.errorContainer
              } else {
                MaterialTheme.colorScheme.secondaryContainer
              },
              border = BorderStroke(
                1.dp,
                if (isError) {
                  MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                } else {
                  MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                },
              ),
              modifier = Modifier
                .fillMaxWidth()
                .testTag("pc_status_text"),
            ) {
              Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(
                  imageVector = if (isError) {
                    Icons.Outlined.ErrorOutline
                  } else {
                    Icons.Outlined.CheckCircle
                  },
                  contentDescription = if (isError) {
                    stringResource(R.string.cd_error_icon)
                  } else {
                    stringResource(R.string.cd_verified_icon)
                  },
                  tint = if (isError) {
                    MaterialTheme.colorScheme.error
                  } else {
                    MaterialTheme.colorScheme.secondary
                  },
                  modifier = Modifier.size(18.dp),
                )
                Text(
                  text = statusText,
                  style = MaterialTheme.typography.bodySmall,
                  color = if (isError) {
                    MaterialTheme.colorScheme.onErrorContainer
                  } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                  },
                )
              }
            }
          }

          Text(
            text = stringResource(R.string.pc_agent_zero_trust_note),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}
