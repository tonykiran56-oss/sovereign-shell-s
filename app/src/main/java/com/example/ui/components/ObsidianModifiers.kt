package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.ObsidianGradientBottom
import com.example.ui.theme.ObsidianGradientTop
import com.example.ui.theme.TitaniumBevelTop
import com.example.ui.theme.TitaniumBorder

/**
 * Stage R1 obsidian surface with 1.dp machined bevel highlight.
 * Zero RenderEffect/blur for guaranteed smoothness across API 24–37+.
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
            brush = Brush.verticalGradient(colors = listOf(topColor, bottomColor)),
            shape = shape,
        )
        .border(
            width = borderWidth,
            brush = Brush.verticalGradient(
                0f to topBevelColor,
                0.35f to edgeBorderColor,
                1f to edgeBorderColor.copy(alpha = edgeBorderColor.alpha * 0.6f),
            ),
            shape = shape,
        )
}
