package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.ChatMode
import com.example.model.GenerationParamsSettings
import com.example.ui.theme.BioluminescentCyan
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TitaniumBorder
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Stage 6.3 generation controls inside Settings -> Engine.
 * Clearly distinguishes Conversation-level parameters from Engine-level context size (`maxNumTokens`).
 */
@Composable
fun GenerationParamsCard(
    params: GenerationParamsSettings,
    activeMode: ChatMode,
    isGenerating: Boolean,
    onUpdateParams: (GenerationParamsSettings) -> Unit,
    onResetParams: () -> Unit,
    modifier: Modifier = Modifier,
    autoContextTokens: Int = 2048,
) {
    val clean = params.normalized()
    val effectiveMaxOutputTokens = clean.maxOutputTokenOverride ?: activeMode.generationConfig.maxOutputToken
    val isDefault = clean.isDefault()

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("engine_params_card"),
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF070B11),
        border = BorderStroke(1.dp, TitaniumBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Параметры генерации",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                )
                ValueBadge(
                    text = if (isDefault) {
                        "по умолч."
                    } else {
                        "изменено"
                    },
                )
            }

            // Temperature (ConversationConfig.samplerConfig.temperature)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Temperature",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                    ValueBadge(
                        text = String.format(Locale.US, "%.2f", clean.temperature),
                        tag = "engine_param_temperature_value",
                    )
                }
                Slider(
                    value = clean.temperature.toFloat(),
                    onValueChange = { raw ->
                        val stepped = (raw * 20f).roundToInt() / 20.0
                        onUpdateParams(clean.copy(temperature = stepped))
                    },
                    valueRange = GenerationParamsSettings.MIN_TEMPERATURE.toFloat()..
                        GenerationParamsSettings.MAX_TEMPERATURE.toFloat(),
                    steps = 29,
                    enabled = !isGenerating,
                    colors = SliderDefaults.colors(
                        thumbColor = BioluminescentCyan,
                        activeTrackColor = BioluminescentCyan,
                        inactiveTrackColor = TitaniumBorder,
                    ),
                    modifier = Modifier.testTag("engine_param_temperature_slider"),
                )
            }

            // Top-K (ConversationConfig.samplerConfig.topK)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Top-K",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                    ValueBadge(
                        text = clean.topK.toString(),
                        tag = "engine_param_topk_value",
                    )
                }
                Slider(
                    value = clean.topK.toFloat(),
                    onValueChange = { raw ->
                        onUpdateParams(clean.copy(topK = raw.roundToInt()))
                    },
                    valueRange = GenerationParamsSettings.MIN_TOP_K.toFloat()..
                        GenerationParamsSettings.MAX_TOP_K.toFloat(),
                    steps = 98,
                    enabled = !isGenerating,
                    colors = SliderDefaults.colors(
                        thumbColor = BioluminescentCyan,
                        activeTrackColor = BioluminescentCyan,
                        inactiveTrackColor = TitaniumBorder,
                    ),
                    modifier = Modifier.testTag("engine_param_topk_slider"),
                )
            }

            // Top-P (ConversationConfig.samplerConfig.topP)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Top-P",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                    ValueBadge(
                        text = String.format(Locale.US, "%.2f", clean.topP),
                        tag = "engine_param_topp_value",
                    )
                }
                Slider(
                    value = clean.topP.toFloat(),
                    onValueChange = { raw ->
                        val stepped = (raw * 20f).roundToInt() / 20.0
                        onUpdateParams(clean.copy(topP = stepped))
                    },
                    valueRange = GenerationParamsSettings.MIN_TOP_P.toFloat()..
                        GenerationParamsSettings.MAX_TOP_P.toFloat(),
                    steps = 17,
                    enabled = !isGenerating,
                    colors = SliderDefaults.colors(
                        thumbColor = BioluminescentCyan,
                        activeTrackColor = BioluminescentCyan,
                        inactiveTrackColor = TitaniumBorder,
                    ),
                    modifier = Modifier.testTag("engine_param_topp_slider"),
                )
            }

            // Max output tokens (ConversationConfig.maxOutputToken / sendMessageAsync maxOutputToken)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Лимит токенов ответа",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                    ValueBadge(
                        text = if (clean.maxOutputTokenOverride == null) {
                            "$effectiveMaxOutputTokens (${activeMode.label})"
                        } else {
                            "$effectiveMaxOutputTokens ток."
                        },
                        tag = "engine_param_max_tokens_value",
                    )
                }
                Slider(
                    value = effectiveMaxOutputTokens.toFloat(),
                    onValueChange = { raw ->
                        val step = GenerationParamsSettings.MAX_OUTPUT_TOKENS_STEP
                        val rounded = (raw / step).roundToInt() * step
                        onUpdateParams(clean.copy(maxOutputTokenOverride = rounded))
                    },
                    valueRange = GenerationParamsSettings.MIN_MAX_OUTPUT_TOKENS.toFloat()..
                        GenerationParamsSettings.MAX_MAX_OUTPUT_TOKENS.toFloat(),
                    steps = ((GenerationParamsSettings.MAX_MAX_OUTPUT_TOKENS -
                        GenerationParamsSettings.MIN_MAX_OUTPUT_TOKENS) /
                        GenerationParamsSettings.MAX_OUTPUT_TOKENS_STEP) - 1,
                    enabled = !isGenerating,
                    colors = SliderDefaults.colors(
                        thumbColor = BioluminescentCyan,
                        activeTrackColor = BioluminescentCyan,
                        inactiveTrackColor = TitaniumBorder,
                    ),
                    modifier = Modifier.testTag("engine_param_max_tokens_slider"),
                )
            }

            HorizontalDivider(color = TitaniumBorder)

            // Context window size (EngineConfig.maxNumTokens) — strictly separate from maxOutputToken!
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.testTag("engine_param_context_section"),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "Контекст (maxNumTokens)",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                        )
                        Text(
                            text = "Уровень Engine — перезагрузит модель",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                        )
                    }
                    ValueBadge(
                        text = clean.contextWindowOverride?.let { "$it ток." } ?: "Авто ($autoContextTokens)",
                        tag = "engine_param_context_value",
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val options: List<Pair<Int?, String>> = listOf(
                        null to "Авто",
                        1024 to "1024",
                        2048 to "2048",
                        4096 to "4096",
                    )
                    options.forEach { (preset, label) ->
                        val selected = clean.contextWindowOverride == preset
                        Surface(
                            onClick = { onUpdateParams(clean.copy(contextWindowOverride = preset)) },
                            enabled = !isGenerating,
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) BioluminescentCyan.copy(alpha = 0.14f) else ObsidianSurface,
                            border = BorderStroke(
                                1.dp,
                                if (selected) BioluminescentCyan.copy(alpha = 0.65f) else TitaniumBorder,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("engine_param_context_${preset ?: "auto"}"),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = JetBrainsMonoFamily,
                                    ),
                                    color = if (selected) BioluminescentCyan else TextSecondary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = TitaniumBorder)

            Text(
                text = "LiteRT-LM 0.20.0: Temperature, Top-K и Top-P задаются в SamplerConfig на уровне Conversation — " +
                    "пересоздаётся только Conversation с сохранением истории (initialMessages), без перезагрузки Engine. " +
                    "Лимит токенов ответа (maxOutputToken) передаётся на каждый запрос. " +
                    "Размер контекста (EngineConfig.maxNumTokens) — отдельный параметр уровня Engine: " +
                    "его изменение перезагружает модель.",
                style = MaterialTheme.typography.labelSmall.copy(lineHeight = 15.sp),
                color = TextMuted,
                modifier = Modifier.testTag("engine_param_api_note"),
            )

            OutlinedButton(
                onClick = onResetParams,
                enabled = !isGenerating && !isDefault,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, TitaniumBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("engine_param_reset_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.RestartAlt,
                    contentDescription = null,
                    tint = if (!isGenerating && !isDefault) BioluminescentCyan else TextMuted,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Сбросить",
                    color = if (!isGenerating && !isDefault) TextPrimary else TextMuted,
                )
            }
        }
    }
}

@Composable
private fun ValueBadge(
    text: String,
    tag: String? = null,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(ObsidianSurface)
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .then(if (tag != null) Modifier.testTag(tag) else Modifier),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = JetBrainsMonoFamily,
                fontSize = 11.sp,
            ),
            color = BioluminescentCyan,
            maxLines = 1,
        )
    }
}
