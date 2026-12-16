package com.example.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.browser.AccentColorPreset
import com.example.browser.BrowserAppearanceConfig
import com.example.browser.BrowserUiStyle
import com.example.browser.SearchBarPosition
import com.example.browser.SearchBarStyle
import com.example.browser.ThemeMode
import com.example.browser.ToolbarDensity
import com.example.browser.WallpaperPreset
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalVeloUiTokens
import kotlin.math.roundToInt

/**
 * Full-screen Appearance, UI Style, Layout Placement & Wallpaper Customization Studio.
 * Lets users switch seamlessly among Original Velo, iPhone Glossy, Android Chrome, and Opera Gaming
 * styles, reposition the search bar, toggle toolbar chrome items, pick accents, and set bundled
 * or zero-permission Photo Picker wallpapers with live preview.
 */
@Composable
fun AppearanceStudioSheet(
    appearanceConfig: BrowserAppearanceConfig,
    themeMode: ThemeMode,
    onSelectUiStyle: (BrowserUiStyle) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onUpdateConfig: ((BrowserAppearanceConfig) -> BrowserAppearanceConfig) -> Unit,
    onImportCustomWallpaper: (Uri) -> Unit,
    onResetDefaults: () -> Unit,
    onBeforeLaunchSystemPicker: () -> Unit = {},
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val tokens = LocalVeloUiTokens.current

    // Zero-permission Android Photo Picker + SAF fallback (Google Play policy compliant)
    val wallpaperPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onImportCustomWallpaper(uri)
        }
    }

    val wallpaperDocumentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportCustomWallpaper(uri)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars)
            .navigationBarsPadding()
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(tokens.chipCornerDp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Palette,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(8.dp).size(20.dp)
                    )
                }
                Column {
                    Text(
                        text = "UI & Wallpaper Studio",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "${appearanceConfig.uiStyle.label} • ${appearanceConfig.searchBarPosition.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("close_appearance_studio")
            ) {
                Icon(Icons.Default.Close, contentDescription = "Close Appearance Studio")
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Live Interactive Mini Browser Preview
            item {
                LiveBrowserPreviewCard(appearanceConfig = appearanceConfig)
            }

            // 2. Four Distinct Browser UI/UX Styles
            item {
                StudioSectionCard(
                    title = "Browser UI & UX Style",
                    subtitle = "Transforms chrome geometry, tabs, sheets, and start page"
                ) {
                    val styles = BrowserUiStyle.entries
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        styles.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                pair.forEach { style ->
                                    UiStylePresetCard(
                                        style = style,
                                        selected = appearanceConfig.uiStyle == style,
                                        onClick = { onSelectUiStyle(style) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. Light / Dark / System Mode
            item {
                StudioSectionCard(
                    title = "Color Brightness",
                    subtitle = "Pairs with all four UI themes"
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            val selected = themeMode == mode
                            StudioPillOption(
                                label = when (mode) {
                                    ThemeMode.DARK -> "Dark"
                                    ThemeMode.LIGHT -> "Light"
                                    ThemeMode.SYSTEM -> "System"
                                },
                                selected = selected,
                                onClick = { onSetThemeMode(mode) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("studio_theme_${mode.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            // 4. Search Bar & Layout Placement
            item {
                StudioSectionCard(
                    title = "Search Bar & Toolbar Layout",
                    subtitle = "Move the address bar and tune toolbar shape and size"
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Search Bar Placement",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                SearchBarPosition.entries.forEach { pos ->
                                    StudioPillOption(
                                        label = pos.label,
                                        selected = appearanceConfig.searchBarPosition == pos,
                                        onClick = {
                                            onUpdateConfig { it.copy(searchBarPosition = pos) }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("search_pos_${pos.name.lowercase()}")
                                    )
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Address Bar Style",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                SearchBarStyle.entries.forEach { barStyle ->
                                    StudioPillOption(
                                        label = barStyle.label,
                                        selected = appearanceConfig.searchBarStyle == barStyle,
                                        onClick = {
                                            onUpdateConfig { it.copy(searchBarStyle = barStyle) }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("bar_style_${barStyle.name.lowercase()}")
                                    )
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Toolbar Sizing",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ToolbarDensity.entries.forEach { density ->
                                    StudioPillOption(
                                        label = density.label,
                                        selected = appearanceConfig.toolbarDensity == density,
                                        onClick = {
                                            onUpdateConfig { it.copy(toolbarDensity = density) }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("density_${density.name.lowercase()}")
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 5. Custom Accent Swatches
            item {
                StudioSectionCard(
                    title = "Accent Color",
                    subtitle = "Highlight buttons, active tabs, and focus borders"
                ) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(vertical = 2.dp)
                    ) {
                        items(AccentColorPreset.entries) { preset ->
                            val selected = appearanceConfig.accentPreset == preset
                            val swatchColor = if (preset == AccentColorPreset.STYLE_DEFAULT) {
                                defaultAccentPreviewForStyle(appearanceConfig.uiStyle)
                            } else {
                                Color(preset.previewHex)
                            }
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .width(64.dp)
                                    .clickable {
                                        onUpdateConfig { it.copy(accentPreset = preset) }
                                    }
                                    .testTag("accent_${preset.name.lowercase()}")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(swatchColor)
                                        .border(
                                            width = if (selected) 3.dp else 1.dp,
                                            color = if (selected) MaterialTheme.colorScheme.onSurface else Color.White.copy(alpha = 0.28f),
                                            shape = CircleShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = "Selected accent",
                                            tint = Color.White,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = if (preset == AccentColorPreset.STYLE_DEFAULT) "Auto" else preset.label.substringBefore(" "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // 6. Wallpaper & Glass Studio
            item {
                StudioSectionCard(
                    title = "Background Wallpaper & Glass",
                    subtitle = "Built-in themed art or your own device photo (zero permissions)"
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val builtInOrder = listOf(
                                WallpaperPreset.NONE,
                                WallpaperPreset.VELO_AURORA,
                                WallpaperPreset.IPHONE_GLASS,
                                WallpaperPreset.CHROME_MATERIAL,
                                WallpaperPreset.OPERA_NEON
                            )
                            items(builtInOrder) { preset ->
                                WallpaperThumbnailCard(
                                    preset = preset,
                                    selected = appearanceConfig.wallpaperPreset == preset,
                                    onClick = {
                                        onUpdateConfig { it.copy(wallpaperPreset = preset) }
                                    }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    onBeforeLaunchSystemPicker()
                                    try {
                                        wallpaperPhotoPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    } catch (_: Throwable) {
                                        try {
                                            wallpaperDocumentPicker.launch(arrayOf("image/*"))
                                        } catch (_: Throwable) {
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(tokens.chipCornerDp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("pick_custom_wallpaper_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AddPhotoAlternate,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (appearanceConfig.wallpaperPreset == WallpaperPreset.CUSTOM_PHOTO) {
                                        "Change Photo"
                                    } else {
                                        "Pick Photo"
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    onBeforeLaunchSystemPicker()
                                    try {
                                        wallpaperDocumentPicker.launch(arrayOf("image/*"))
                                    } catch (_: Throwable) {
                                    }
                                },
                                shape = RoundedCornerShape(tokens.chipCornerDp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("browse_wallpaper_storage_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FolderOpen,
                                    contentDescription = "Browse storage for wallpaper image",
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Files")
                            }
                            if (appearanceConfig.hasActiveWallpaper) {
                                FilledTonalButton(
                                    onClick = {
                                        onUpdateConfig { it.copy(wallpaperPreset = WallpaperPreset.NONE) }
                                    },
                                    shape = RoundedCornerShape(tokens.chipCornerDp),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("clear_wallpaper_button")
                                ) {
                                    Text("Off")
                                }
                            }
                        }

                        // Blur Slider
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Wallpaper Blur", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = "${appearanceConfig.wallpaperBlurDp.roundToInt()} dp",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Slider(
                                value = appearanceConfig.wallpaperBlurDp,
                                onValueChange = { v ->
                                    onUpdateConfig { it.copy(wallpaperBlurDp = v.coerceIn(0f, 24f)) }
                                },
                                valueRange = 0f..24f,
                                modifier = Modifier.testTag("wallpaper_blur_slider")
                            )
                        }

                        // Dim / Scrim Slider
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Background Dim / Readability", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = "${(appearanceConfig.wallpaperDimAlpha * 100f).roundToInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Slider(
                                value = appearanceConfig.wallpaperDimAlpha,
                                onValueChange = { v ->
                                    onUpdateConfig { it.copy(wallpaperDimAlpha = v.coerceIn(0f, 0.85f)) }
                                },
                                valueRange = 0f..0.85f,
                                modifier = Modifier.testTag("wallpaper_dim_slider")
                            )
                        }

                        StudioToggleRow(
                            title = "Translucent Chrome Over Wallpaper",
                            subtitle = "Tint top & bottom bars over wallpaper on Start Page",
                            checked = appearanceConfig.applyWallpaperToChrome,
                            onCheckedChange = { enabled ->
                                onUpdateConfig { it.copy(applyWallpaperToChrome = enabled) }
                            },
                            testTag = "toggle_wallpaper_chrome"
                        )
                    }
                }
            }

            // 7. Toolbar & Start Page Element Toggles
            item {
                StudioSectionCard(
                    title = "Customize Toolbar & Home Items",
                    subtitle = "Show only the controls you use every day"
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        StudioToggleRow(
                            title = "Apps Hub Strip",
                            subtitle = "Quick-launch bar for WhatsApp, YouTube, Spotify & more",
                            checked = appearanceConfig.showAppsHub,
                            onCheckedChange = { v -> onUpdateConfig { it.copy(showAppsHub = v) } },
                            testTag = "toggle_show_apps_hub"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                        StudioToggleRow(
                            title = "Translate Button",
                            subtitle = "Quick page translation icon in address bar",
                            checked = appearanceConfig.showTranslateButton,
                            onCheckedChange = { v -> onUpdateConfig { it.copy(showTranslateButton = v) } },
                            testTag = "toggle_show_translate"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                        StudioToggleRow(
                            title = "VPN Button",
                            subtitle = "In-browser country VPN shortcut in address bar",
                            checked = appearanceConfig.showVpnButton,
                            onCheckedChange = { v -> onUpdateConfig { it.copy(showVpnButton = v) } },
                            testTag = "toggle_show_vpn"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                        StudioToggleRow(
                            title = "Password Vault Button",
                            subtitle = "Encrypted credential vault shortcut in address bar",
                            checked = appearanceConfig.showVaultButton,
                            onCheckedChange = { v -> onUpdateConfig { it.copy(showVaultButton = v) } },
                            testTag = "toggle_show_vault"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                        StudioToggleRow(
                            title = "Voice Search Microphone",
                            subtitle = "Hands-free search button inside the omnibox",
                            checked = appearanceConfig.showVoiceSearchButton,
                            onCheckedChange = { v -> onUpdateConfig { it.copy(showVoiceSearchButton = v) } },
                            testTag = "toggle_show_voice"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                        StudioToggleRow(
                            title = "Downloads Shortcut",
                            subtitle = "Downloads manager icon in bottom navigation bar",
                            checked = appearanceConfig.showDownloadsButton,
                            onCheckedChange = { v -> onUpdateConfig { it.copy(showDownloadsButton = v) } },
                            testTag = "toggle_show_downloads"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                        StudioToggleRow(
                            title = "Start Page Privacy Telemetry",
                            subtitle = "Tracker count & Vault summary cards on Speed Dial",
                            checked = appearanceConfig.showHomeTelemetry,
                            onCheckedChange = { v -> onUpdateConfig { it.copy(showHomeTelemetry = v) } },
                            testTag = "toggle_show_home_telemetry"
                        )
                    }
                }
            }

            // 8. Reset Button
            item {
                OutlinedButton(
                    onClick = onResetDefaults,
                    shape = RoundedCornerShape(tokens.chipCornerDp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("reset_appearance_defaults_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Reset to ${appearanceConfig.uiStyle.label} Defaults")
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun LiveBrowserPreviewCard(
    appearanceConfig: BrowserAppearanceConfig
) {
    val tokens = LocalVeloUiTokens.current
    val borderColor = if (tokens.uiStyle == BrowserUiStyle.OPERA_GAMING) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.78f)
    } else if (tokens.useSpecularHighlight) {
        Color.White.copy(alpha = 0.34f)
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
    }

    Surface(
        shape = RoundedCornerShape(tokens.cardCornerDp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .height(176.dp)
            .border(tokens.borderWidthDp, borderColor, RoundedCornerShape(tokens.cardCornerDp))
            .clip(RoundedCornerShape(tokens.cardCornerDp))
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            VeloWallpaperBackground(
                appearanceConfig = appearanceConfig,
                modifier = Modifier.fillMaxSize()
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                val barComposable: @Composable () -> Unit = {
                    val isPill = appearanceConfig.searchBarStyle == SearchBarStyle.FLOATING_PILL
                    val barShape = RoundedCornerShape(if (isPill) tokens.pillCornerDp else tokens.barCornerDp)
                    val barBg = MaterialTheme.colorScheme.surface.copy(
                        alpha = if (appearanceConfig.hasActiveWallpaper && appearanceConfig.applyWallpaperToChrome) {
                            tokens.glassSurfaceAlpha
                        } else {
                            0.96f
                        }
                    )
                    Surface(
                        color = barBg,
                        shape = barShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = if (isPill) 8.dp else 0.dp)
                            .height(if (tokens.isCompact) 30.dp else 36.dp)
                            .border(tokens.borderWidthDp, borderColor, barShape)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "velo.browser • ${appearanceConfig.uiStyle.label}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = if (tokens.useMonospaceAccents) JetBrainsMonoFontFamily else MaterialTheme.typography.labelSmall.fontFamily,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
                    }
                }

                if (appearanceConfig.searchBarPosition == SearchBarPosition.TOP) {
                    barComposable()
                }

                // Miniature Speed Dial Tiles Preview
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    listOf("VELO", "APPS", "VAULT", "MEDIA").forEach { label ->
                        Surface(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = tokens.glassSurfaceAlpha),
                            shape = RoundedCornerShape(tokens.chipCornerDp),
                            modifier = Modifier
                                .size(width = 56.dp, height = 44.dp)
                                .border(tokens.borderWidthDp, borderColor, RoundedCornerShape(tokens.chipCornerDp))
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = if (tokens.useMonospaceAccents) JetBrainsMonoFontFamily else MaterialTheme.typography.labelSmall.fontFamily,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                if (appearanceConfig.searchBarPosition == SearchBarPosition.BOTTOM) {
                    barComposable()
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "LIVE PREVIEW",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Default.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(13.dp))
                            Text(
                                text = "${appearanceConfig.searchBarStyle.label} • ${appearanceConfig.toolbarDensity.label}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UiStylePresetCard(
    style: BrowserUiStyle,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = defaultAccentPreviewForStyle(style)
    val cardCorner = when (style) {
        BrowserUiStyle.VELO_ORIGINAL -> 14.dp
        BrowserUiStyle.IPHONE_GLOSSY -> 20.dp
        BrowserUiStyle.ANDROID_CHROME -> 18.dp
        BrowserUiStyle.OPERA_GAMING -> 6.dp
    }
    val shape = RoundedCornerShape(cardCorner)
    val borderColor = if (selected) accent else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)

    Surface(
        color = if (selected) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        shape = shape,
        modifier = modifier
            .border(if (selected) 2.dp else 1.dp, borderColor, shape)
            .clip(shape)
            .clickable(onClick = onClick)
            .testTag("ui_style_${style.name.lowercase()}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Signature mini-bar motif
                Surface(
                    color = accent.copy(alpha = 0.24f),
                    shape = RoundedCornerShape(
                        when (style) {
                            BrowserUiStyle.IPHONE_GLOSSY, BrowserUiStyle.ANDROID_CHROME -> 99.dp
                            BrowserUiStyle.OPERA_GAMING -> 3.dp
                            BrowserUiStyle.VELO_ORIGINAL -> 8.dp
                        }
                    ),
                    modifier = Modifier
                        .height(14.dp)
                        .width(46.dp)
                        .border(1.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(
                            when (style) {
                                BrowserUiStyle.IPHONE_GLOSSY, BrowserUiStyle.ANDROID_CHROME -> 99.dp
                                BrowserUiStyle.OPERA_GAMING -> 3.dp
                                BrowserUiStyle.VELO_ORIGINAL -> 8.dp
                            }
                        ))
                ) {}

                if (selected) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(accent),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Active style",
                            tint = Color.White,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = style.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = style.tagline,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun WallpaperThumbnailCard(
    preset: WallpaperPreset,
    selected: Boolean,
    onClick: () -> Unit
) {
    val tokens = LocalVeloUiTokens.current
    val shape = RoundedCornerShape(tokens.chipCornerDp)
    val resId = drawableResForWallpaperPreset(preset)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier
            .width(78.dp)
            .clickable(onClick = onClick)
            .testTag("wallpaper_preset_${preset.name.lowercase()}")
    ) {
        Box(
            modifier = Modifier
                .size(width = 78.dp, height = 104.dp)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(
                    width = if (selected) 2.5.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                    shape = shape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (resId != null) {
                Image(
                    painter = painterResource(id = resId),
                    contentDescription = preset.label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Wallpaper,
                    contentDescription = preset.label,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp)
                )
            }
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Selected wallpaper",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
        Text(
            text = preset.label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun StudioSectionCard(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit
) {
    val tokens = LocalVeloUiTokens.current
    val shape = RoundedCornerShape(tokens.cardCornerDp)
    val borderColor = if (tokens.uiStyle == BrowserUiStyle.OPERA_GAMING) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
    } else if (tokens.useSpecularHighlight) {
        Color.White.copy(alpha = 0.18f)
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = shape,
        modifier = Modifier
            .fillMaxWidth()
            .border(tokens.borderWidthDp, borderColor, shape)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            content()
        }
    }
}

@Composable
private fun StudioPillOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalVeloUiTokens.current
    val shape = RoundedCornerShape(tokens.chipCornerDp)
    Surface(
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        shape = shape,
        modifier = modifier
            .height(44.dp)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                shape = shape
            )
            .clip(shape)
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun StudioToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

private fun defaultAccentPreviewForStyle(style: BrowserUiStyle): Color = when (style) {
    BrowserUiStyle.VELO_ORIGINAL -> Color(0xFF2DD4BF)
    BrowserUiStyle.IPHONE_GLOSSY -> Color(0xFF0A84FF)
    BrowserUiStyle.ANDROID_CHROME -> Color(0xFF4C8DF6)
    BrowserUiStyle.OPERA_GAMING -> Color(0xFFFA1E4E)
}
