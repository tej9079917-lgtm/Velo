package com.example.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val VeloDarkColors = darkColorScheme(
    primary = ElectricTeal,
    onPrimary = Color(0xFF042F2E),
    primaryContainer = ElectricTealContainerDark,
    onPrimaryContainer = Color(0xFF99F6E4),
    secondary = CyanAccent,
    onSecondary = Color(0xFF082F49),
    secondaryContainer = Color(0xFF13293D),
    onSecondaryContainer = Color(0xFFBAE6FD),
    tertiary = ShieldEmerald,
    onTertiary = Color(0xFF022C22),
    background = ObsidianBg,
    onBackground = InkWhite,
    surface = ObsidianSurface,
    onSurface = InkWhite,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = InkMutedDark,
    surfaceContainerHigh = ObsidianSurfaceHigh,
    outline = ObsidianBorder,
    outlineVariant = Color(0xFF1E293B),
    error = DangerCoral,
    onError = Color.White
)

private val VeloLightColors = lightColorScheme(
    primary = ElectricTealLight,
    onPrimary = Color.White,
    primaryContainer = ElectricTealContainerLight,
    onPrimaryContainer = Color(0xFF115E59),
    secondary = Color(0xFF0284C7),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0F2FE),
    onSecondaryContainer = Color(0xFF075985),
    tertiary = ShieldEmerald,
    onTertiary = Color.White,
    background = AlabasterBg,
    onBackground = InkSlate,
    surface = AlabasterSurface,
    onSurface = InkSlate,
    surfaceVariant = AlabasterSurfaceVariant,
    onSurfaceVariant = InkMutedLight,
    surfaceContainerHigh = Color(0xFFE2E8F0),
    outline = AlabasterBorder,
    outlineVariant = Color(0xFFE2E8F0),
    error = DangerCoral,
    onError = Color.White
)

@Composable
fun VeloBrowserTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) VeloDarkColors else VeloLightColors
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

    MaterialTheme(
        colorScheme = colorScheme,
        typography = VeloTypography,
        content = content
    )
}
