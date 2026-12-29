package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Sovereign Shell S — Stage R1 OLED Palette
val OledBlack = Color(0xFF000000)
val ObsidianSurface = Color(0xFF0E131B)
val ObsidianSurface90 = Color(0xE60E131B)      // #0E131B @ 90%
val ObsidianCodeBg = Color(0xFF0B1520)         // subtle dark code pill / block background
val ObsidianGradientTop = Color(0xE6131924)    // subtle vertical bevel sheen @ 90%
val ObsidianGradientBottom = Color(0xE60B0F17) // #0B0F17 @ 90%
val TitaniumBevelTop = Color(0x2EFFFFFF)       // 1dp top bevel highlight
val TitaniumBorder = Color(0x1AFFFFFF)         // 1dp subtle hairline border
val BioluminescentCyan = Color(0xFF2CE6FF)     // primary accent
val EmeraldReady = Color(0xFF34D399)           // ready / OFF-GRID (phone + offline TTS)
val AmberWarmup = Color(0xFFFBBF24)            // loading / thinking / warning
val SlateInactive = Color(0xFF64748B)          // unloaded
val CrimsonOffline = Color(0xFFF87171)         // error / stop

// Dark theme palette (OLED Obsidian)
val GraphiteBackground = OledBlack
val GraphiteSurface = ObsidianSurface
val GraphiteSurfaceVariant = Color(0xFF151C27)
val GraphiteSurfaceHigh = Color(0xFF1B2432)
val GraphiteOutline = Color(0xFF273242)
val GraphiteOutlineSubtle = TitaniumBorder
val GraphiteOnSurface = Color(0xFFEBF2F7)
val GraphiteOnSurfaceMuted = Color(0xFF8B9BAE)

val TealPrimaryDark = BioluminescentCyan
val TealOnPrimaryDark = Color(0xFF001C22)
val TealContainerDark = Color(0xFF092A33)
val TealOnContainerDark = Color(0xFF9DF2FF)

val SteelSecondaryDark = Color(0xFF7DD3FC)
val SteelContainerDark = Color(0xFF112636)
val SteelOnContainerDark = Color(0xFFBAE6FD)

val AmberWarningDark = AmberWarmup
val AmberContainerDark = Color(0xFF2E2208)
val AmberOnContainerDark = Color(0xFFFDE68A)

val CrimsonErrorDark = CrimsonOffline
val CrimsonOnErrorDark = Color(0xFF3F0D0D)
val CrimsonContainerDark = Color(0xFF3A1619)
val CrimsonOnContainerDark = Color(0xFFFECACA)

// Light theme palette (Porcelain Slate — retained for compatibility)
val PorcelainBackground = Color(0xFFF4F6F9)
val PorcelainSurface = Color(0xFFFFFFFF)
val PorcelainSurfaceVariant = Color(0xFFEBEEF3)
val PorcelainSurfaceHigh = Color(0xFFE2E6ED)
val PorcelainOutline = Color(0xFFC5CDD8)
val PorcelainOutlineSubtle = Color(0xFFDCE2EA)
val PorcelainOnSurface = Color(0xFF111827)
val PorcelainOnSurfaceMuted = Color(0xFF4B5563)

val TealPrimaryLight = Color(0xFF0F766E)
val TealOnPrimaryLight = Color(0xFFFFFFFF)
val TealContainerLight = Color(0xFFCCFBF1)
val TealOnContainerLight = Color(0xFF115E59)

val SteelSecondaryLight = Color(0xFF0369A1)
val SteelContainerLight = Color(0xFFE0F2FE)
val SteelOnContainerLight = Color(0xFF0C4A6E)

val AmberWarningLight = Color(0xFFB45309)
val AmberContainerLight = Color(0xFFFEF3C7)
val AmberOnContainerLight = Color(0xFF78350F)

val CrimsonErrorLight = Color(0xFFB91C1C)
val CrimsonOnErrorLight = Color(0xFFFFFFFF)
val CrimsonContainerLight = Color(0xFFFEE2E2)
val CrimsonOnContainerLight = Color(0xFF7F1D1D)

// Colors retained for MemoryScreen compatibility
val ObsidianBg = OledBlack
val ObsidianSurfaceElevated = Color(0xFF141C27)
val ObsidianCardBorder = TitaniumBorder

val CoreWhiteCyan = Color(0xFFE0FBFC)
val CyanElectric = BioluminescentCyan
val CyanBright = Color(0xFF38BDF8)
val CyanTealDark = Color(0xFF092A33)
val CyanGlow = Color(0xFF06B6D4)

val GoldAmber = AmberWarmup
val GoldWarm = Color(0xFFF59E0B)

val EmeraldOk = EmeraldReady
val CoralError = CrimsonOffline

val TextPrimary = Color(0xFFEBF2F7)
val TextSecondary = Color(0xFF8FA6B8)
val TextMuted = Color(0xFF607488)
