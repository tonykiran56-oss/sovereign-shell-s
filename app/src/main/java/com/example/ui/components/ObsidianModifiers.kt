package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.ObsidianGradientBottom
import com.example.ui.theme.ObsidianGradientTop
import com.example.ui.theme.ObsidianSheetBg
import com.example.ui.theme.TitaniumBevelTop
import com.example.ui.theme.TitaniumBorder

/**
 * Obsidian glass-bevel surface without real-time blur (Zero-Lag Policy).
 * Applies a translucent vertical gradient (#131924 -> #0B0F17 @ 0.92f),
 * rounded clipping, and a 1.dp machined titanium border accented along the top edge.
 */
fun Modifier.obsidianBevel(
    cornerRadius: Dp,
    topColor: Color = ObsidianGradientTop,
    bottomColor: Color = ObsidianGradientBottom,
    borderWidth: Dp = 1.dp,
    topBevelColor: Color = TitaniumBevelTop,
    edgeBorderColor: Color = TitaniumBorder,
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    return this
        .clip(shape)
        .background(
            brush = Brush.verticalGradient(
                colors = listOf(topColor, bottomColor),
            ),
            shape = shape,
        )
        .border(
            width = borderWidth,
            brush = Brush.verticalGradient(
                0f to topBevelColor,
                0.35f to edgeBorderColor,
                1f to edgeBorderColor.copy(alpha = edgeBorderColor.alpha * 0.65f),
            ),
            shape = shape,
        )
}

/**
 * Translucent obsidian sheet surface with rounded top corners and a crisp
 * 1.dp top titanium bevel highlight, avoiding any RenderEffect blur overhead.
 */
fun Modifier.obsidianSheetBevel(
    topCornerRadius: Dp = 24.dp,
    backgroundColor: Color = ObsidianSheetBg,
    topBevelColor: Color = TitaniumBevelTop,
    edgeBorderColor: Color = TitaniumBorder,
): Modifier {
    val shape = RoundedCornerShape(
        topStart = topCornerRadius,
        topEnd = topCornerRadius,
        bottomStart = 0.dp,
        bottomEnd = 0.dp,
    )
    return this
        .clip(shape)
        .background(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color(0xF20F141D),
                    backgroundColor.copy(alpha = 0.98f),
                ),
            ),
            shape = shape,
        )
        .drawWithContent {
            drawContent()
            val strokePx = 1.dp.toPx()
            val radiusPx = topCornerRadius.toPx()
            val halfStroke = strokePx / 2f
            drawRoundRect(
                brush = Brush.verticalGradient(
                    0f to topBevelColor,
                    0.18f to edgeBorderColor,
                    0.55f to edgeBorderColor.copy(alpha = 0.04f),
                    1f to Color.Transparent,
                ),
                topLeft = Offset(halfStroke, halfStroke),
                size = Size(size.width - strokePx, size.height + radiusPx),
                cornerRadius = CornerRadius(radiusPx, radiusPx),
                style = Stroke(width = strokePx),
            )
        }
}
