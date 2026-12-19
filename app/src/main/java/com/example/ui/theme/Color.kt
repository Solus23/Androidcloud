package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Signal accents
val NexusCobalt = Color(0xFF2B6CF6)
val NexusCobaltDeep = Color(0xFF1A4FD0)
val NexusCobaltSoft = Color(0xFFDCE7FE)
val NexusEmerald = Color(0xFF12A16C)
val NexusEmeraldSoft = Color(0xFFD4F2E7)
val NexusAmber = Color(0xFFD9820F)
val NexusAmberSoft = Color(0xFFFBEAD2)
val NexusCrimson = Color(0xFFD63649)
val NexusCrimsonSoft = Color(0xFFFADCE0)

// Soft Cool Mist (Light Neomorphism Palette)
val LightBase = Color(0xFFE6EBF2)
val LightSurfaceElevated = Color(0xFFEDF1F7)
val LightSurfaceRecessed = Color(0xFFDDE3EC)
val LightShadowDark = Color(0xFFC0CAD8)
val LightShadowLight = Color(0xFFFFFFFF)
val LightRimBorder = Color(0x99FFFFFF)
val LightInkPrimary = Color(0xFF1A2332)
val LightInkSecondary = Color(0xFF4A5B72)
val LightInkMuted = Color(0xFF6B7B91)

// Deep Anodized Slate (Dark Neomorphism Palette)
val DarkBase = Color(0xFF1E242E)
val DarkSurfaceElevated = Color(0xFF242B37)
val DarkSurfaceRecessed = Color(0xFF171C24)
val DarkShadowDark = Color(0xFF10141A)
val DarkShadowLight = Color(0xFF2E3747)
val DarkRimBorder = Color(0x28FFFFFF)
val DarkInkPrimary = Color(0xFFECF1F8)
val DarkInkSecondary = Color(0xFF9EADC2)
val DarkInkMuted = Color(0xFF7B8BA3)

@Immutable
data class NeumorphicColors(
    val isDark: Boolean,
    val base: Color,
    val surfaceElevated: Color,
    val surfaceRecessed: Color,
    val shadowDark: Color,
    val shadowLight: Color,
    val rimBorder: Color,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val inkMuted: Color,
    val accentPrimary: Color,
    val accentSuccess: Color,
    val accentWarning: Color,
    val accentDanger: Color,
    val badgePrimaryBg: Color,
    val badgeSuccessBg: Color,
    val badgeWarningBg: Color,
    val badgeDangerBg: Color
)

val LightNeumorphicColors = NeumorphicColors(
    isDark = false,
    base = LightBase,
    surfaceElevated = LightSurfaceElevated,
    surfaceRecessed = LightSurfaceRecessed,
    shadowDark = LightShadowDark,
    shadowLight = LightShadowLight,
    rimBorder = LightRimBorder,
    inkPrimary = LightInkPrimary,
    inkSecondary = LightInkSecondary,
    inkMuted = LightInkMuted,
    accentPrimary = NexusCobalt,
    accentSuccess = NexusEmerald,
    accentWarning = NexusAmber,
    accentDanger = NexusCrimson,
    badgePrimaryBg = NexusCobaltSoft,
    badgeSuccessBg = NexusEmeraldSoft,
    badgeWarningBg = NexusAmberSoft,
    badgeDangerBg = NexusCrimsonSoft
)

val DarkNeumorphicColors = NeumorphicColors(
    isDark = true,
    base = DarkBase,
    surfaceElevated = DarkSurfaceElevated,
    surfaceRecessed = DarkSurfaceRecessed,
    shadowDark = DarkShadowDark,
    shadowLight = DarkShadowLight,
    rimBorder = DarkRimBorder,
    inkPrimary = DarkInkPrimary,
    inkSecondary = DarkInkSecondary,
    inkMuted = DarkInkMuted,
    accentPrimary = Color(0xFF5A91FF),
    accentSuccess = Color(0xFF34CE93),
    accentWarning = Color(0xFFF5A93D),
    accentDanger = Color(0xFFFF6173),
    badgePrimaryBg = Color(0xFF1D2D4E),
    badgeSuccessBg = Color(0xFF15382B),
    badgeWarningBg = Color(0xFF3D2C15),
    badgeDangerBg = Color(0xFF431E25)
)
