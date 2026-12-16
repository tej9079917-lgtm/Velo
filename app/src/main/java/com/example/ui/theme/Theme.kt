package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.browser.AccentColorPreset
import com.example.browser.BrowserAppearanceConfig
import com.example.browser.BrowserUiStyle
import com.example.browser.SearchBarPosition
import com.example.browser.SearchBarStyle
import com.example.browser.ThemeMode
import com.example.browser.ToolbarDensity

/**
 * Style-authentic visual geometry, glass/neon surface tokens, and density dimensions
 * shared across browser chrome, start page, tab switcher, and modal sheets.
 */
@Immutable
data class VeloUiTokens(
    val uiStyle: BrowserUiStyle = BrowserUiStyle.VELO_ORIGINAL,
    val isDark: Boolean = true,
    val cardCornerDp: Dp = 16.dp,
    val barCornerDp: Dp = 14.dp,
    val pillCornerDp: Dp = 24.dp,
    val chipCornerDp: Dp = 12.dp,
    val borderWidthDp: Dp = 1.dp,
    val borderGlowAlpha: Float = 0.35f,
    val glassSurfaceAlpha: Float = 0.92f,
    val useSpecularHighlight: Boolean = false,
    val useMonospaceAccents: Boolean = false,
    val omniboxHeightDp: Dp = 44.dp,
    val bottomBarHeightDp: Dp = 56.dp,
    val iconSizeDp: Dp = 20.dp,
    val isCompact: Boolean = false,
    val isFloatingBar: Boolean = false,
    val isBottomBar: Boolean = false
)

val LocalVeloUiTokens = staticCompositionLocalOf { VeloUiTokens() }

// --- 1. Original Velo Schemes ---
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

// --- 2. iPhone Glossy Schemes ---
private val IphoneGlossyDarkColors = darkColorScheme(
    primary = GlassBlueDark,
    onPrimary = Color(0xFF03233A),
    primaryContainer = GlassBlueContainerDark,
    onPrimaryContainer = Color(0xFFD6F1FF),
    secondary = Color(0xFF60A5FA),
    onSecondary = Color(0xFF092147),
    secondaryContainer = Color(0xFF193052),
    onSecondaryContainer = Color(0xFFDBEAFE),
    tertiary = Color(0xFF34D399),
    onTertiary = Color(0xFF022C22),
    background = GlassDarkBg,
    onBackground = Color(0xFFF5F9FF),
    surface = GlassDarkSurface,
    onSurface = Color(0xFFF5F9FF),
    surfaceVariant = GlassDarkSurfaceVariant,
    onSurfaceVariant = Color(0xFFA8C0DF),
    surfaceContainerHigh = GlassDarkSurfaceHigh,
    outline = GlassDarkBorder,
    outlineVariant = Color(0xFF283D5C),
    error = DangerCoral,
    onError = Color.White
)

private val IphoneGlossyLightColors = lightColorScheme(
    primary = GlassBlueLight,
    onPrimary = Color.White,
    primaryContainer = GlassBlueContainerLight,
    onPrimaryContainer = Color(0xFF004999),
    secondary = Color(0xFF5856D6),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE7E6FF),
    onSecondaryContainer = Color(0xFF2F2D8A),
    tertiary = Color(0xFF34C759),
    onTertiary = Color.White,
    background = GlassLightBg,
    onBackground = Color(0xFF0B192C),
    surface = GlassLightSurface,
    onSurface = Color(0xFF0B192C),
    surfaceVariant = GlassLightSurfaceVariant,
    onSurfaceVariant = Color(0xFF47607E),
    surfaceContainerHigh = GlassLightSurfaceHigh,
    outline = GlassLightBorder,
    outlineVariant = Color(0xFFD4E2F4),
    error = DangerCoral,
    onError = Color.White
)

// --- 3. Android Chrome Material You Schemes ---
private val AndroidChromeDarkColors = darkColorScheme(
    primary = ChromeBlueDark,
    onPrimary = Color(0xFF0A2A5E),
    primaryContainer = ChromeBlueContainerDark,
    onPrimaryContainer = Color(0xFFD3E3FD),
    secondary = Color(0xFF7FCFB8),
    onSecondary = Color(0xFF08382B),
    secondaryContainer = Color(0xFF1B3A33),
    onSecondaryContainer = Color(0xFFC4F1E3),
    tertiary = Color(0xFFFDD663),
    onTertiary = Color(0xFF3B2C00),
    background = ChromeDarkBg,
    onBackground = Color(0xFFE8EAED),
    surface = ChromeDarkSurface,
    onSurface = Color(0xFFE8EAED),
    surfaceVariant = ChromeDarkSurfaceVariant,
    onSurfaceVariant = Color(0xFF9AA0A6),
    surfaceContainerHigh = ChromeDarkSurfaceHigh,
    outline = ChromeDarkBorder,
    outlineVariant = Color(0xFF2D3440),
    error = DangerCoral,
    onError = Color.White
)

private val AndroidChromeLightColors = lightColorScheme(
    primary = ChromeBlueLight,
    onPrimary = Color.White,
    primaryContainer = ChromeBlueContainerLight,
    onPrimaryContainer = Color(0xFF0B4394),
    secondary = Color(0xFF188038),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCEEAD6),
    onSecondaryContainer = Color(0xFF0D5223),
    tertiary = Color(0xFFE37400),
    onTertiary = Color.White,
    background = ChromeLightBg,
    onBackground = Color(0xFF1F242D),
    surface = ChromeLightSurface,
    onSurface = Color(0xFF1F242D),
    surfaceVariant = ChromeLightSurfaceVariant,
    onSurfaceVariant = Color(0xFF5F6368),
    surfaceContainerHigh = ChromeLightSurfaceHigh,
    outline = ChromeLightBorder,
    outlineVariant = Color(0xFFDEE5F0),
    error = DangerCoral,
    onError = Color.White
)

// --- 4. Opera Gaming GX Cyber Neon Schemes ---
private val OperaGamingDarkColors = darkColorScheme(
    primary = OperaNeonCrimson,
    onPrimary = Color.White,
    primaryContainer = OperaNeonCrimsonContainerDark,
    onPrimaryContainer = Color(0xFFFFC1D0),
    secondary = OperaCyberCyan,
    onSecondary = Color(0xFF00323A),
    secondaryContainer = Color(0xFF08313D),
    onSecondaryContainer = Color(0xFFA7F7FF),
    tertiary = Color(0xFFA855F7),
    onTertiary = Color.White,
    background = OperaDarkBg,
    onBackground = Color(0xFFF9F5FF),
    surface = OperaDarkSurface,
    onSurface = Color(0xFFF9F5FF),
    surfaceVariant = OperaDarkSurfaceVariant,
    onSurfaceVariant = Color(0xFFB3A4C8),
    surfaceContainerHigh = OperaDarkSurfaceHigh,
    outline = OperaDarkBorder,
    outlineVariant = Color(0xFF331D40),
    error = Color(0xFFFF4D6D),
    onError = Color.White
)

private val OperaGamingLightColors = lightColorScheme(
    primary = OperaCrimsonLight,
    onPrimary = Color.White,
    primaryContainer = OperaCrimsonContainerLight,
    onPrimaryContainer = Color(0xFF881337),
    secondary = Color(0xFF0891B2),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCFFAFE),
    onSecondaryContainer = Color(0xFF155E75),
    tertiary = Color(0xFF7C3AED),
    onTertiary = Color.White,
    background = OperaLightBg,
    onBackground = Color(0xFF161024),
    surface = OperaLightSurface,
    onSurface = Color(0xFF161024),
    surfaceVariant = OperaLightSurfaceVariant,
    onSurfaceVariant = Color(0xFF594D70),
    surfaceContainerHigh = OperaLightSurfaceHigh,
    outline = OperaLightBorder,
    outlineVariant = Color(0xFFE2D7F2),
    error = DangerCoral,
    onError = Color.White
)

// --- Stealth Private Mode ---
private val PrivateStealthColors = darkColorScheme(
    primary = StealthAccent,
    onPrimary = StealthOnAccent,
    primaryContainer = StealthAccentContainer,
    onPrimaryContainer = Color(0xFFEDE9FE),
    secondary = ElectricTeal,
    onSecondary = Color(0xFF042F2E),
    secondaryContainer = Color(0xFF1E1B4B),
    onSecondaryContainer = Color(0xFFE0E7FF),
    tertiary = ShieldEmerald,
    onTertiary = Color(0xFF022C22),
    background = StealthBg,
    onBackground = Color(0xFFF5F3FF),
    surface = StealthSurface,
    onSurface = Color(0xFFF5F3FF),
    surfaceVariant = StealthSurfaceVariant,
    onSurfaceVariant = Color(0xFFC4B5FD),
    surfaceContainerHigh = Color(0xFF2E254D),
    outline = Color(0xFF3F3366),
    outlineVariant = Color(0xFF2B214A),
    error = DangerCoral,
    onError = Color.White
)

private fun applyAccentOverride(
    base: ColorScheme,
    preset: AccentColorPreset,
    isDark: Boolean
): ColorScheme {
    if (preset == AccentColorPreset.STYLE_DEFAULT) return base
    val (accent, onAccent, container, onContainer) = when (preset) {
        AccentColorPreset.STYLE_DEFAULT -> return base
        AccentColorPreset.ELECTRIC_TEAL -> if (isDark) {
            listOf(ElectricTeal, Color(0xFF042F2E), ElectricTealContainerDark, Color(0xFF99F6E4))
        } else {
            listOf(ElectricTealLight, Color.White, ElectricTealContainerLight, Color(0xFF115E59))
        }
        AccentColorPreset.SAPPHIRE_BLUE -> if (isDark) {
            listOf(Color(0xFF38BDF8), Color(0xFF03233A), Color(0xFF0E3454), Color(0xFFD6F1FF))
        } else {
            listOf(Color(0xFF007AFF), Color.White, Color(0xFFD6ECFF), Color(0xFF004999))
        }
        AccentColorPreset.GOOGLE_BLUE -> if (isDark) {
            listOf(ChromeBlueDark, Color(0xFF0A2A5E), ChromeBlueContainerDark, Color(0xFFD3E3FD))
        } else {
            listOf(ChromeBlueLight, Color.White, ChromeBlueContainerLight, Color(0xFF0B4394))
        }
        AccentColorPreset.NEON_CRIMSON -> if (isDark) {
            listOf(OperaNeonCrimson, Color.White, OperaNeonCrimsonContainerDark, Color(0xFFFFC1D0))
        } else {
            listOf(OperaCrimsonLight, Color.White, OperaCrimsonContainerLight, Color(0xFF881337))
        }
        AccentColorPreset.VIOLET_PULSE -> if (isDark) {
            listOf(Color(0xFFA78BFA), Color(0xFF1B1033), Color(0xFF2E2252), Color(0xFFEDE9FE))
        } else {
            listOf(Color(0xFF7C3AED), Color.White, Color(0xFFEDE9FE), Color(0xFF4C1D95))
        }
        AccentColorPreset.EMERALD -> if (isDark) {
            listOf(Color(0xFF34D399), Color(0xFF022C22), Color(0xFF064E3B), Color(0xFFA7F3D0))
        } else {
            listOf(Color(0xFF059669), Color.White, Color(0xFFD1FAE5), Color(0xFF065F46))
        }
        AccentColorPreset.AMBER_GOLD -> if (isDark) {
            listOf(Color(0xFFFBBF24), Color(0xFF382200), Color(0xFF452703), Color(0xFFFEF3C7))
        } else {
            listOf(Color(0xFFD97706), Color.White, Color(0xFFFEF3C7), Color(0xFF78350F))
        }
        AccentColorPreset.CYBER_CYAN -> if (isDark) {
            listOf(OperaCyberCyan, Color(0xFF002B33), Color(0xFF073642), Color(0xFFB2F8FF))
        } else {
            listOf(Color(0xFF0891B2), Color.White, Color(0xFFCFFAFE), Color(0xFF155E75))
        }
    }
    return base.copy(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = container,
        onPrimaryContainer = onContainer
    )
}

private fun buildUiTokens(
    config: BrowserAppearanceConfig,
    isDark: Boolean
): VeloUiTokens {
    val isCompact = config.toolbarDensity == ToolbarDensity.COMPACT
    val isFloating = config.searchBarStyle == SearchBarStyle.FLOATING_PILL
    val isBottom = config.searchBarPosition == SearchBarPosition.BOTTOM
    val omniboxHeight = if (isCompact) 38.dp else 44.dp
    val bottomBarHeight = if (isCompact) 48.dp else 56.dp
    val iconSize = if (isCompact) 18.dp else 20.dp

    return when (config.uiStyle) {
        BrowserUiStyle.VELO_ORIGINAL -> VeloUiTokens(
            uiStyle = BrowserUiStyle.VELO_ORIGINAL,
            isDark = isDark,
            cardCornerDp = 16.dp,
            barCornerDp = if (isFloating) 22.dp else 14.dp,
            pillCornerDp = 24.dp,
            chipCornerDp = 12.dp,
            borderWidthDp = 1.dp,
            borderGlowAlpha = 0.42f,
            glassSurfaceAlpha = 0.88f,
            useSpecularHighlight = false,
            useMonospaceAccents = false,
            omniboxHeightDp = omniboxHeight,
            bottomBarHeightDp = bottomBarHeight,
            iconSizeDp = iconSize,
            isCompact = isCompact,
            isFloatingBar = isFloating,
            isBottomBar = isBottom
        )
        BrowserUiStyle.IPHONE_GLOSSY -> VeloUiTokens(
            uiStyle = BrowserUiStyle.IPHONE_GLOSSY,
            isDark = isDark,
            cardCornerDp = 22.dp,
            barCornerDp = if (isFloating) 26.dp else 18.dp,
            pillCornerDp = 28.dp,
            chipCornerDp = 18.dp,
            borderWidthDp = 0.9.dp,
            borderGlowAlpha = 0.55f,
            glassSurfaceAlpha = if (isDark) 0.74f else 0.78f,
            useSpecularHighlight = true,
            useMonospaceAccents = false,
            omniboxHeightDp = if (isCompact) 40.dp else 46.dp,
            bottomBarHeightDp = bottomBarHeight,
            iconSizeDp = iconSize,
            isCompact = isCompact,
            isFloatingBar = isFloating,
            isBottomBar = isBottom
        )
        BrowserUiStyle.ANDROID_CHROME -> VeloUiTokens(
            uiStyle = BrowserUiStyle.ANDROID_CHROME,
            isDark = isDark,
            cardCornerDp = 20.dp,
            barCornerDp = if (isFloating) 28.dp else 22.dp,
            pillCornerDp = 28.dp,
            chipCornerDp = 16.dp,
            borderWidthDp = 0.75.dp,
            borderGlowAlpha = 0.25f,
            glassSurfaceAlpha = 0.90f,
            useSpecularHighlight = false,
            useMonospaceAccents = false,
            omniboxHeightDp = omniboxHeight,
            bottomBarHeightDp = bottomBarHeight,
            iconSizeDp = iconSize,
            isCompact = isCompact,
            isFloatingBar = isFloating,
            isBottomBar = isBottom
        )
        BrowserUiStyle.OPERA_GAMING -> VeloUiTokens(
            uiStyle = BrowserUiStyle.OPERA_GAMING,
            isDark = isDark,
            cardCornerDp = 6.dp,
            barCornerDp = if (isFloating) 10.dp else 5.dp,
            pillCornerDp = 8.dp,
            chipCornerDp = 5.dp,
            borderWidthDp = 1.4.dp,
            borderGlowAlpha = 0.78f,
            glassSurfaceAlpha = 0.86f,
            useSpecularHighlight = false,
            useMonospaceAccents = true,
            omniboxHeightDp = omniboxHeight,
            bottomBarHeightDp = bottomBarHeight,
            iconSizeDp = iconSize,
            isCompact = isCompact,
            isFloatingBar = isFloating,
            isBottomBar = isBottom
        )
    }
}

@Composable
fun VeloBrowserTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    isPrivateMode: Boolean = false,
    appearanceConfig: BrowserAppearanceConfig = BrowserAppearanceConfig(),
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when {
        isPrivateMode -> true
        themeMode == ThemeMode.DARK -> true
        themeMode == ThemeMode.LIGHT -> false
        else -> systemDark
    }

    val baseScheme = when {
        isPrivateMode -> PrivateStealthColors
        appearanceConfig.uiStyle == BrowserUiStyle.IPHONE_GLOSSY ->
            if (useDark) IphoneGlossyDarkColors else IphoneGlossyLightColors
        appearanceConfig.uiStyle == BrowserUiStyle.ANDROID_CHROME ->
            if (useDark) AndroidChromeDarkColors else AndroidChromeLightColors
        appearanceConfig.uiStyle == BrowserUiStyle.OPERA_GAMING ->
            if (useDark) OperaGamingDarkColors else OperaGamingLightColors
        else ->
            if (useDark) VeloDarkColors else VeloLightColors
    }

    val colorScheme = if (isPrivateMode) {
        baseScheme
    } else {
        applyAccentOverride(baseScheme, appearanceConfig.accentPreset, useDark)
    }

    val uiTokens = buildUiTokens(appearanceConfig, useDark)

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !useDark
                    isAppearanceLightNavigationBars = !useDark
                }
            }
        }
    }

    CompositionLocalProvider(LocalVeloUiTokens provides uiTokens) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = VeloTypography,
            content = content
        )
    }
}
