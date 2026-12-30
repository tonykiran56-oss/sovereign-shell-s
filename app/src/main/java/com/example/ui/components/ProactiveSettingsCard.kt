package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.ProactiveRulesEngine
import com.example.model.ProactiveSettings
import com.example.ui.theme.BioluminescentCyan
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TitaniumBorder

/**
 * Stage R5.2 minimalist settings card for foreground-only proactive alerts.
 * Placed inside SettingsSection.ENGINE to preserve the 7-section accordion structure from R3.
 */
@Composable
fun ProactiveSettingsCard(
    settings: ProactiveSettings,
    onUpdateSettings: (ProactiveSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = Color(0xFF070B11),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, TitaniumBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_proactive_card"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Master switch + explicit foreground-only note directly underneath
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Про-актив",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (settings.enabled) BioluminescentCyan else TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = settings.enabled,
                        onCheckedChange = { enabled ->
                            onUpdateSettings(settings.copy(enabled = enabled))
                        },
                        modifier = Modifier.testTag("settings_proactive_master_toggle"),
                    )
                }
                Text(
                    text = "Работает, только пока приложение запущено на экране. Фоновая служба не используется.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.testTag("settings_proactive_foreground_note"),
                )
            }

            AnimatedVisibility(
                visible = settings.enabled,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalDivider(color = TitaniumBorder)

                    // 1) Battery temperature > 42 °C ("АКБ", not SoC)
                    ProactiveTriggerToggleRow(
                        title = "Температура АКБ выше 42 °C",
                        checked = settings.batteryTempEnabled,
                        tag = "settings_proactive_temp_toggle",
                        onToggle = {
                            onUpdateSettings(settings.copy(batteryTempEnabled = it))
                        },
                    )

                    // 2) Low battery < 15–25% (discharging only)
                    ProactiveTriggerToggleRow(
                        title = "Заряд АКБ ниже ${settings.batteryLowThresholdPercent}% (без зарядки)",
                        checked = settings.batteryLowEnabled,
                        tag = "settings_proactive_low_toggle",
                        onToggle = {
                            onUpdateSettings(settings.copy(batteryLowEnabled = it))
                        },
                    )
                    if (settings.batteryLowEnabled) {
                        IntStepperRow(
                            label = "Порог низкого заряда",
                            valueText = "${settings.batteryLowThresholdPercent}%",
                            canDecrement = settings.batteryLowThresholdPercent > ProactiveRulesEngine.MIN_LOW_BATTERY,
                            canIncrement = settings.batteryLowThresholdPercent < ProactiveRulesEngine.MAX_LOW_BATTERY,
                            decTag = "settings_proactive_low_dec",
                            incTag = "settings_proactive_low_inc",
                            onDecrement = {
                                onUpdateSettings(
                                    settings.copy(
                                        batteryLowThresholdPercent = settings.batteryLowThresholdPercent - 1
                                    ).normalized()
                                )
                            },
                            onIncrement = {
                                onUpdateSettings(
                                    settings.copy(
                                        batteryLowThresholdPercent = settings.batteryLowThresholdPercent + 1
                                    ).normalized()
                                )
                            },
                        )
                    }

                    // 3) Charging reached 75–80%
                    ProactiveTriggerToggleRow(
                        title = "Зарядка АКБ достигла ${settings.batteryChargedThresholdPercent}%",
                        checked = settings.batteryChargedEnabled,
                        tag = "settings_proactive_charged_toggle",
                        onToggle = {
                            onUpdateSettings(settings.copy(batteryChargedEnabled = it))
                        },
                    )
                    if (settings.batteryChargedEnabled) {
                        IntStepperRow(
                            label = "Порог зарядки",
                            valueText = "${settings.batteryChargedThresholdPercent}%",
                            canDecrement = settings.batteryChargedThresholdPercent > ProactiveRulesEngine.MIN_CHARGED_BATTERY,
                            canIncrement = settings.batteryChargedThresholdPercent < ProactiveRulesEngine.MAX_CHARGED_BATTERY,
                            decTag = "settings_proactive_charged_dec",
                            incTag = "settings_proactive_charged_inc",
                            onDecrement = {
                                onUpdateSettings(
                                    settings.copy(
                                        batteryChargedThresholdPercent = settings.batteryChargedThresholdPercent - 1
                                    ).normalized()
                                )
                            },
                            onIncrement = {
                                onUpdateSettings(
                                    settings.copy(
                                        batteryChargedThresholdPercent = settings.batteryChargedThresholdPercent + 1
                                    ).normalized()
                                )
                            },
                        )
                    }

                    // 4) Return greeting after break > 3–6 h
                    ProactiveTriggerToggleRow(
                        title = "Сводка после перерыва > ${settings.returnBreakHours} ч",
                        checked = settings.returnSummaryEnabled,
                        tag = "settings_proactive_return_toggle",
                        onToggle = {
                            onUpdateSettings(settings.copy(returnSummaryEnabled = it))
                        },
                    )
                    if (settings.returnSummaryEnabled) {
                        IntStepperRow(
                            label = "Перерыв",
                            valueText = "${settings.returnBreakHours} ч",
                            canDecrement = settings.returnBreakHours > ProactiveRulesEngine.MIN_RETURN_HOURS,
                            canIncrement = settings.returnBreakHours < ProactiveRulesEngine.MAX_RETURN_HOURS,
                            decTag = "settings_proactive_return_dec",
                            incTag = "settings_proactive_return_inc",
                            onDecrement = {
                                onUpdateSettings(
                                    settings.copy(returnBreakHours = settings.returnBreakHours - 1).normalized()
                                )
                            },
                            onIncrement = {
                                onUpdateSettings(
                                    settings.copy(returnBreakHours = settings.returnBreakHours + 1).normalized()
                                )
                            },
                        )
                    }

                    HorizontalDivider(color = TitaniumBorder)

                    // Quiet hours (default 23:00–08:00)
                    Text(
                        text = "Тихие часы: ${settings.formatQuietHours()}",
                        style = MaterialTheme.typography.labelMedium,
                        color = BioluminescentCyan,
                        modifier = Modifier.testTag("settings_proactive_quiet_hours_label"),
                    )
                    IntStepperRow(
                        label = "Начало (час)",
                        valueText = String.format(java.util.Locale.US, "%02d:00", settings.quietHoursStartHour),
                        canDecrement = true,
                        canIncrement = true,
                        decTag = "settings_proactive_quiet_start_dec",
                        incTag = "settings_proactive_quiet_start_inc",
                        onDecrement = {
                            val next = (settings.quietHoursStartHour + 23) % 24
                            onUpdateSettings(settings.copy(quietHoursStartHour = next, quietHoursStartMinute = 0))
                        },
                        onIncrement = {
                            val next = (settings.quietHoursStartHour + 1) % 24
                            onUpdateSettings(settings.copy(quietHoursStartHour = next, quietHoursStartMinute = 0))
                        },
                    )
                    IntStepperRow(
                        label = "Конец (час)",
                        valueText = String.format(java.util.Locale.US, "%02d:00", settings.quietHoursEndHour),
                        canDecrement = true,
                        canIncrement = true,
                        decTag = "settings_proactive_quiet_end_dec",
                        incTag = "settings_proactive_quiet_end_inc",
                        onDecrement = {
                            val next = (settings.quietHoursEndHour + 23) % 24
                            onUpdateSettings(settings.copy(quietHoursEndHour = next, quietHoursEndMinute = 0))
                        },
                        onIncrement = {
                            val next = (settings.quietHoursEndHour + 1) % 24
                            onUpdateSettings(settings.copy(quietHoursEndHour = next, quietHoursEndMinute = 0))
                        },
                    )
                    Text(
                        text = "В тихие часы — без озвучки и всплывающих сообщений. Повтор одного предупреждения — не чаще раза в 30 мин. Готовые тексты без запуска модели.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun ProactiveTriggerToggleRow(
    title: String,
    checked: Boolean,
    tag: String,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall,
            color = TextPrimary,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
        )
        Switch(
            checked = checked,
            onCheckedChange = onToggle,
            modifier = Modifier.testTag(tag),
        )
    }
}

@Composable
private fun IntStepperRow(
    label: String,
    valueText: String,
    canDecrement: Boolean,
    canIncrement: Boolean,
    decTag: String,
    incTag: String,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            modifier = Modifier.weight(1f),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(
                onClick = onDecrement,
                enabled = canDecrement,
                modifier = Modifier.testTag(decTag),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Remove,
                    contentDescription = "Уменьшить $label",
                    tint = if (canDecrement) TextPrimary else TextMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 12.sp,
                ),
                color = BioluminescentCyan,
            )
            IconButton(
                onClick = onIncrement,
                enabled = canIncrement,
                modifier = Modifier.testTag(incTag),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Увеличить $label",
                    tint = if (canIncrement) TextPrimary else TextMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
