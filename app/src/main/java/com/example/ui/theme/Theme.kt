package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

val LocalNeumorphicColors = staticCompositionLocalOf { LightNeumorphicColors }

private val NexusLightColorScheme = lightColorScheme(
    primary = NexusCobalt,
    onPrimary = Color.White,
    primaryContainer = NexusCobaltSoft,
    onPrimaryContainer = NexusCobaltDeep,
    secondary = NexusEmerald,
    onSecondary = Color.White,
    secondaryContainer = NexusEmeraldSoft,
    onSecondaryContainer = Color(0xFF0A5C3D),
    tertiary = NexusAmber,
    onTertiary = Color.White,
    error = NexusCrimson,
    onError = Color.White,
    errorContainer = NexusCrimsonSoft,
    onErrorContainer = Color(0xFF8B1725),
    background = LightBase,
    onBackground = LightInkPrimary,
    surface = LightBase,
    onSurface = LightInkPrimary,
    surfaceVariant = LightSurfaceRecessed,
    onSurfaceVariant = LightInkSecondary,
    outline = LightShadowDark,
    outlineVariant = Color(0xFFD0D8E3)
)

private val NexusDarkColorScheme = darkColorScheme(
    primary = Color(0xFF5A91FF),
    onPrimary = Color(0xFF0A1B3D),
    primaryContainer = Color(0xFF1D2D4E),
    onPrimaryContainer = Color(0xFFD6E4FF),
    secondary = Color(0xFF34CE93),
    onSecondary = Color(0xFF06291B),
    secondaryContainer = Color(0xFF15382B),
    onSecondaryContainer = Color(0xFFB5F5DC),
    tertiary = Color(0xFFF5A93D),
    onTertiary = Color(0xFF332004),
    error = Color(0xFFFF6173),
    onError = Color(0xFF3E0A10),
    errorContainer = Color(0xFF431E25),
    onErrorContainer = Color(0xFFFFD0D5),
    background = DarkBase,
    onBackground = DarkInkPrimary,
    surface = DarkBase,
    onSurface = DarkInkPrimary,
    surfaceVariant = DarkSurfaceRecessed,
    onSurfaceVariant = DarkInkSecondary,
    outline = DarkShadowLight,
    outlineVariant = Color(0xFF2B3443)
)

val NexusShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun NexusDeviceLabTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val neuColors = if (darkTheme) DarkNeumorphicColors else LightNeumorphicColors
    val colorScheme = if (darkTheme) NexusDarkColorScheme else NexusLightColorScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
        }
    }

    CompositionLocalProvider(LocalNeumorphicColors provides neuColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = NexusTypography,
            shapes = NexusShapes,
            content = content
        )
    }
}

object NexusTheme {
    val colors: NeumorphicColors
        @Composable
        get() = LocalNeumorphicColors.current
}
