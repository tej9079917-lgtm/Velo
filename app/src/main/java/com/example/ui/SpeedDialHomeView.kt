package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.toColorInt
import com.example.R
import com.example.browser.BrowserAppearanceConfig
import com.example.browser.BrowserSettings
import com.example.browser.BrowserUiStyle
import com.example.browser.ShortcutItem
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalVeloUiTokens
import com.example.ui.theme.ShieldEmerald
import com.example.ui.theme.WarningAmber

@Composable
fun SpeedDialHomeView(
    isPrivateMode: Boolean,
    isOnline: Boolean,
    isCloudSynced: Boolean,
    settings: BrowserSettings,
    appearanceConfig: BrowserAppearanceConfig = BrowserAppearanceConfig(),
    shortcuts: List<ShortcutItem>,
    savedOfflineCount: Int,
    vaultCount: Int,
    onFocusSearch: () -> Unit,
    onVoiceSearch: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onAddShortcut: (title: String, url: String, accentHex: String) -> Unit,
    onDeleteShortcut: (String) -> Unit,
    onOpenVault: () -> Unit,
    onOpenOfflineReading: () -> Unit,
    onOpenNewPrivateTab: () -> Unit,
    onOpenPowerTools: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAppearanceStudio: () -> Unit = {},
    onOpenStorageHub: () -> Unit = {}
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var isEditingShortcuts by remember { mutableStateOf(false) }
    val tokens = LocalVeloUiTokens.current
    val hasWallpaper = !isPrivateMode && appearanceConfig.hasActiveWallpaper
    val cardAlpha = if (hasWallpaper) tokens.glassSurfaceAlpha else 1f
    val cardBorderColor = when {
        tokens.uiStyle == BrowserUiStyle.OPERA_GAMING -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
        tokens.useSpecularHighlight -> Color.White.copy(alpha = 0.28f)
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(if (hasWallpaper && appearanceConfig.applyWallpaperToChrome) Color.Transparent else MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        if (hasWallpaper && !appearanceConfig.applyWallpaperToChrome) {
            VeloWallpaperBackground(
                appearanceConfig = appearanceConfig,
                isPrivateMode = isPrivateMode,
                modifier = Modifier.fillMaxSize()
            )
        }
        val columns = when {
            maxWidth >= 720.dp -> 4
            maxWidth >= 480.dp -> 3
            else -> 2
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
        ) {
            // Brand Header + Minimalist Telemetry
            item(span = { GridItemSpan(columns) }) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    isPrivateMode -> "VELO // PRIVATE"
                                    tokens.uiStyle == BrowserUiStyle.OPERA_GAMING -> "VELO // GX"
                                    else -> "VELO"
                                },
                                style = MaterialTheme.typography.displaySmall,
                                fontFamily = if (tokens.useMonospaceAccents) JetBrainsMonoFontFamily else MaterialTheme.typography.displaySmall.fontFamily,
                                color = if (isPrivateMode || tokens.uiStyle == BrowserUiStyle.OPERA_GAMING) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = when {
                                    isPrivateMode -> "Zero history • Zero cookies • Ephemeral cache"
                                    else -> appearanceConfig.uiStyle.tagline
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // 1-Tap UI Style & Wallpaper Studio Pill
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = cardAlpha),
                                shape = RoundedCornerShape(tokens.chipCornerDp),
                                modifier = Modifier
                                    .height(34.dp)
                                    .border(
                                        tokens.borderWidthDp,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                                        RoundedCornerShape(tokens.chipCornerDp)
                                    )
                                    .clickable(onClick = onOpenAppearanceStudio)
                                    .testTag("home_customize_ui_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Palette,
                                        contentDescription = stringResource(R.string.customize_ui_cd),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "Style",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }

                            // Live Status Pill
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = cardAlpha),
                                shape = RoundedCornerShape(tokens.chipCornerDp),
                                modifier = Modifier
                                    .height(34.dp)
                                    .border(
                                        tokens.borderWidthDp,
                                        cardBorderColor,
                                        RoundedCornerShape(tokens.chipCornerDp)
                                    )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isOnline) Icons.Default.CloudDone else Icons.Default.CloudOff,
                                        contentDescription = if (isOnline) "Online" else "Offline",
                                        tint = if (isOnline) ShieldEmerald else WarningAmber,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = when {
                                            !isOnline -> "Offline"
                                            isCloudSynced -> "E2EE"
                                            else -> "Local"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    // Private Mode Notice Card
                    if (isPrivateMode) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                                    RoundedCornerShape(16.dp)
                                )
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.VisibilityOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Column {
                                    Text(
                                        text = "Stealth Private Session Active",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Text(
                                        text = "Third-party cookies, form data, and DOM storage are disabled and wiped when closed.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    // Quick Search & Voice Hero Pill
                    val heroPillShape = RoundedCornerShape(
                        if (tokens.uiStyle == BrowserUiStyle.ANDROID_CHROME || tokens.uiStyle == BrowserUiStyle.IPHONE_GLOSSY) {
                            tokens.pillCornerDp
                        } else {
                            tokens.barCornerDp
                        }
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = cardAlpha),
                        shape = heroPillShape,
                        tonalElevation = 2.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                tokens.borderWidthDp,
                                cardBorderColor,
                                heroPillShape
                            )
                            .clickable(onClick = onFocusSearch)
                            .testTag("home_search_pill")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "Search ${settings.searchEngine.label} or enter URL",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (appearanceConfig.showVoiceSearchButton) {
                                IconButton(
                                    onClick = onVoiceSearch,
                                    modifier = Modifier.testTag("home_voice_search_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Mic,
                                        contentDescription = stringResource(R.string.voice_search_cd),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.height(44.dp))
                            }
                        }
                    }

                    // Minimalist Privacy Telemetry Strip (user-toggleable in Appearance Studio)
                    if (appearanceConfig.showHomeTelemetry) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            TelemetryCard(
                                icon = Icons.Default.Shield,
                                value = settings.trackersBlockedTotal.toString(),
                                label = "Trackers Blocked",
                                tint = MaterialTheme.colorScheme.primary,
                                surfaceAlpha = cardAlpha,
                                onClick = onOpenSettings,
                                modifier = Modifier.weight(1f)
                            )
                            TelemetryCard(
                                icon = Icons.Default.Key,
                                value = vaultCount.toString(),
                                label = "Vault Logins",
                                tint = ShieldEmerald,
                                surfaceAlpha = cardAlpha,
                                onClick = onOpenVault,
                                modifier = Modifier.weight(1f)
                            )
                            TelemetryCard(
                                icon = Icons.Default.OfflinePin,
                                value = savedOfflineCount.toString(),
                                label = "Offline Pages",
                                tint = MaterialTheme.colorScheme.secondary,
                                surfaceAlpha = cardAlpha,
                                onClick = onOpenOfflineReading,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // Shortcuts Section Header
            item(span = { GridItemSpan(columns) }) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isCloudSynced) "ENCRYPTED SHORTCUTS" else "HOMEPAGE SHORTCUTS",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (shortcuts.isNotEmpty()) {
                            TextButton(
                                onClick = { isEditingShortcuts = !isEditingShortcuts },
                                modifier = Modifier.testTag("edit_shortcuts_button")
                            ) {
                                Text(if (isEditingShortcuts) "Done" else "Edit")
                            }
                        }
                        TextButton(
                            onClick = { showAddDialog = true },
                            modifier = Modifier.testTag("add_shortcut_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Add")
                        }
                    }
                }
            }

            // Shortcut Cards
            items(shortcuts, key = { it.id }) { shortcut ->
                ShortcutTile(
                    item = shortcut,
                    isEditing = isEditingShortcuts,
                    surfaceAlpha = cardAlpha,
                    onClick = { onOpenUrl(shortcut.url) },
                    onDelete = { onDeleteShortcut(shortcut.id) }
                )
            }

            // Quick Actions Footer Row
            item(span = { GridItemSpan(columns) }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "POWER TOOLS",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        QuickToolChip(
                            icon = Icons.Default.Storage,
                            label = stringResource(R.string.storage_hub_shortcut_label),
                            surfaceAlpha = cardAlpha,
                            onClick = onOpenStorageHub,
                            modifier = Modifier.weight(1f).testTag("home_storage_hub_chip")
                        )
                        QuickToolChip(
                            icon = Icons.Default.Palette,
                            label = "UI Studio",
                            surfaceAlpha = cardAlpha,
                            onClick = onOpenAppearanceStudio,
                            modifier = Modifier.weight(1f).testTag("home_ui_studio_chip")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        QuickToolChip(
                            icon = Icons.Default.Shield,
                            label = "Power Hub",
                            surfaceAlpha = cardAlpha,
                            onClick = onOpenPowerTools,
                            modifier = Modifier.weight(1f).testTag("home_power_tools_button")
                        )
                        QuickToolChip(
                            icon = Icons.Default.PrivacyTip,
                            label = "Private",
                            surfaceAlpha = cardAlpha,
                            onClick = onOpenNewPrivateTab,
                            modifier = Modifier.weight(1f).testTag("home_private_tab_button")
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddShortcutDialog(
            onDismiss = { showAddDialog = false },
            onSave = { title, url, accent ->
                onAddShortcut(title, url, accent)
                showAddDialog = false
            }
        )
    }
}

@Composable
private fun TelemetryCard(
    icon: ImageVector,
    value: String,
    label: String,
    tint: Color,
    surfaceAlpha: Float = 1f,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalVeloUiTokens.current
    val shape = RoundedCornerShape(tokens.cardCornerDp)
    val borderColor = when {
        tokens.uiStyle == BrowserUiStyle.OPERA_GAMING -> tint.copy(alpha = 0.55f)
        tokens.useSpecularHighlight -> Color.White.copy(alpha = 0.25f)
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    }
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = surfaceAlpha),
        shape = shape,
        modifier = modifier
            .border(tokens.borderWidthDp, borderColor, shape)
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontFamily = if (tokens.useMonospaceAccents) JetBrainsMonoFontFamily else MaterialTheme.typography.titleLarge.fontFamily,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ShortcutTile(
    item: ShortcutItem,
    isEditing: Boolean,
    surfaceAlpha: Float = 1f,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val tokens = LocalVeloUiTokens.current
    val tileShape = RoundedCornerShape(tokens.cardCornerDp)
    val badgeShape = when (tokens.uiStyle) {
        BrowserUiStyle.ANDROID_CHROME -> CircleShape
        BrowserUiStyle.OPERA_GAMING -> RoundedCornerShape(4.dp)
        BrowserUiStyle.IPHONE_GLOSSY -> RoundedCornerShape(14.dp)
        BrowserUiStyle.VELO_ORIGINAL -> RoundedCornerShape(11.dp)
    }
    val borderColor = when {
        tokens.uiStyle == BrowserUiStyle.OPERA_GAMING -> MaterialTheme.colorScheme.primary.copy(alpha = 0.48f)
        tokens.useSpecularHighlight -> Color.White.copy(alpha = 0.26f)
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    }
    val accentColor = remember(item.accentHex) {
        try {
            Color(item.accentHex.toColorInt())
        } catch (_: Exception) {
            Color(0xFF2DD4BF)
        }
    }
    val domain = remember(item.url) {
        item.url.removePrefix("https://").removePrefix("http://").removePrefix("www.").substringBefore("/")
    }

    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = surfaceAlpha),
        shape = tileShape,
        modifier = Modifier
            .fillMaxWidth()
            .border(tokens.borderWidthDp, borderColor, tileShape)
            .clickable(enabled = !isEditing, onClick = onClick)
            .testTag("shortcut_tile_${item.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(badgeShape)
                    .background(accentColor.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = item.title.take(1).uppercase(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = accentColor
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = domain,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isEditing) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Remove shortcut ${item.title}",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickToolChip(
    icon: ImageVector,
    label: String,
    surfaceAlpha: Float = 1f,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalVeloUiTokens.current
    val shape = RoundedCornerShape(tokens.chipCornerDp)
    val borderColor = when {
        tokens.uiStyle == BrowserUiStyle.OPERA_GAMING -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
        tokens.useSpecularHighlight -> Color.White.copy(alpha = 0.24f)
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = surfaceAlpha),
        shape = shape,
        modifier = modifier
            .height(48.dp)
            .border(tokens.borderWidthDp, borderColor, shape)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun AddShortcutDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    val accents = listOf("#2DD4BF", "#38BDF8", "#A78BFA", "#10B981", "#F59E0B", "#FB7185")
    var selectedAccent by remember { mutableStateOf(accents.first()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_shortcut_action)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Name") },
                    placeholder = { Text("e.g., Signal") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("shortcut_title_input")
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL") },
                    placeholder = { Text("https://signal.org") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("shortcut_url_input")
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    accents.forEach { hex ->
                        val color = Color(hex.toColorInt())
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(color)
                                .border(
                                    width = if (selectedAccent == hex) 3.dp else 0.dp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    shape = CircleShape
                                )
                                .clickable { selectedAccent = hex }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title, url, selectedAccent) },
                enabled = title.isNotBlank() && url.isNotBlank(),
                modifier = Modifier.testTag("save_shortcut_confirm")
            ) {
                Text("Save Encrypted")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
