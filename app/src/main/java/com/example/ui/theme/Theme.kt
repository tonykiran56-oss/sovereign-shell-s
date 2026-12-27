package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class SemanticColors(
  val warning: Color,
  val warningContainer: Color,
  val onWarningContainer: Color,
  val borderSubtle: Color,
  val surfaceHigh: Color,
)

private val DarkSemanticColors = SemanticColors(
  warning = AmberWarningDark,
  warningContainer = AmberContainerDark,
  onWarningContainer = AmberOnContainerDark,
  borderSubtle = GraphiteOutlineSubtle,
  surfaceHigh = GraphiteSurfaceHigh,
)

private val LightSemanticColors = SemanticColors(
  warning = AmberWarningLight,
  warningContainer = AmberContainerLight,
  onWarningContainer = AmberOnContainerLight,
  borderSubtle = PorcelainOutlineSubtle,
  surfaceHigh = PorcelainSurfaceHigh,
)

val LocalSemanticColors = staticCompositionLocalOf { DarkSemanticColors }

private val DarkColorScheme = darkColorScheme(
  primary = TealPrimaryDark,
  onPrimary = TealOnPrimaryDark,
  primaryContainer = TealContainerDark,
  onPrimaryContainer = TealOnContainerDark,
  secondary = SteelSecondaryDark,
  secondaryContainer = SteelContainerDark,
  onSecondaryContainer = SteelOnContainerDark,
  background = GraphiteBackground,
  onBackground = GraphiteOnSurface,
  surface = GraphiteSurface,
  onSurface = GraphiteOnSurface,
  surfaceVariant = GraphiteSurfaceVariant,
  onSurfaceVariant = GraphiteOnSurfaceMuted,
  outline = GraphiteOutline,
  outlineVariant = GraphiteOutlineSubtle,
  error = CrimsonErrorDark,
  onError = CrimsonOnErrorDark,
  errorContainer = CrimsonContainerDark,
  onErrorContainer = CrimsonOnContainerDark,
)

private val LightColorScheme = lightColorScheme(
  primary = TealPrimaryLight,
  onPrimary = TealOnPrimaryLight,
  primaryContainer = TealContainerLight,
  onPrimaryContainer = TealOnContainerLight,
  secondary = SteelSecondaryLight,
  secondaryContainer = SteelContainerLight,
  onSecondaryContainer = SteelOnContainerLight,
  background = PorcelainBackground,
  onBackground = PorcelainOnSurface,
  surface = PorcelainSurface,
  onSurface = PorcelainOnSurface,
  surfaceVariant = PorcelainSurfaceVariant,
  onSurfaceVariant = PorcelainOnSurfaceMuted,
  outline = PorcelainOutline,
  outlineVariant = PorcelainOutlineSubtle,
  error = CrimsonErrorLight,
  onError = CrimsonOnErrorLight,
  errorContainer = CrimsonContainerLight,
  onErrorContainer = CrimsonOnContainerLight,
)

private val SovereignShapes = Shapes(
  small = RoundedCornerShape(8.dp),
  medium = RoundedCornerShape(12.dp),
  large = RoundedCornerShape(16.dp),
)

@Composable
fun SovereignShellSTheme(
  darkTheme: Boolean = isSystemInDarkTheme(),
  content: @Composable () -> Unit,
) {
  val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
  val semanticColors = if (darkTheme) DarkSemanticColors else LightSemanticColors

  CompositionLocalProvider(LocalSemanticColors provides semanticColors) {
    MaterialTheme(
      colorScheme = colorScheme,
      typography = SovereignTypography,
      shapes = SovereignShapes,
      content = content,
    )
  }
}

object SovereignTheme {
  val semanticColors: SemanticColors
    @Composable get() = LocalSemanticColors.current
}
