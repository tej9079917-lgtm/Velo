package com.example.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.browser.BrowserTab
import com.example.browser.UserAgentMode
import com.example.media.QrCodeGenerator
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ShieldEmerald
import com.example.ui.theme.WarningAmber

@Composable
fun QrCodeShareDialog(
    url: String,
    pageTitle: String,
    onSaveQrBitmap: (Bitmap, String) -> Unit,
    onCopyUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val safeUrl = url.ifBlank { "https://velobrowser.app" }
    val qrBitmap = remember(safeUrl) {
        QrCodeGenerator.generateBitmap(safeUrl, pixelSize = 640)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.QrCode2, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("Share via QR Code") },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(220.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White)
                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                        .padding(10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "QR code for $safeUrl",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(200.dp)
                        )
                    } else {
                        Text(
                            text = "URL too long for QR code",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.Black,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                Text(
                    text = pageTitle.ifBlank { safeUrl },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = safeUrl,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (qrBitmap != null) {
                        onSaveQrBitmap(qrBitmap, pageTitle.ifBlank { "Link" })
                    }
                    onDismiss()
                },
                enabled = qrBitmap != null,
                modifier = Modifier.testTag("qr_save_png_button")
            ) {
                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Save PNG")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(
                    onClick = { onCopyUrl(safeUrl) },
                    modifier = Modifier.testTag("qr_copy_url_button")
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Copy")
                }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    )
}

@Composable
fun PageControlsDialog(
    tab: BrowserTab,
    darkWebPagesEnabled: Boolean,
    onZoomChange: (Int) -> Unit,
    onToggleMute: () -> Unit,
    onToggleDarkWebPages: (Boolean) -> Unit,
    onSelectUserAgent: (UserAgentMode) -> Unit,
    onSelectAutoRefresh: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Page Controls") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                // 1. Page Zoom (50% - 200%)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Page Zoom", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(
                            onClick = { onZoomChange((tab.zoomPercent - 10).coerceAtLeast(50)) },
                            modifier = Modifier.size(44.dp).testTag("page_zoom_out_button")
                        ) {
                            Icon(Icons.Default.ZoomOut, contentDescription = "Zoom out")
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = "${tab.zoomPercent}%",
                                style = MaterialTheme.typography.titleSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                        }
                        IconButton(
                            onClick = { onZoomChange((tab.zoomPercent + 10).coerceAtMost(200)) },
                            modifier = Modifier.size(44.dp).testTag("page_zoom_in_button")
                        ) {
                            Icon(Icons.Default.ZoomIn, contentDescription = "Zoom in")
                        }
                        TextButton(
                            onClick = { onZoomChange(100) },
                            modifier = Modifier.testTag("page_zoom_reset_button")
                        ) {
                            Text("Reset")
                        }
                    }
                }

                HorizontalDivider()

                // 2. Mute Tab & Smart Force Dark Webpages
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            imageVector = if (tab.isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = null,
                            tint = if (tab.isMuted) WarningAmber else MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text("Mute Tab Audio", style = MaterialTheme.typography.titleSmall)
                            Text("Silence videos & audio on this tab", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Switch(
                        checked = tab.isMuted,
                        onCheckedChange = { onToggleMute() },
                        modifier = Modifier.testTag("page_mute_tab_switch")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            imageVector = Icons.Default.DarkMode,
                            contentDescription = null,
                            tint = if (darkWebPagesEnabled) ShieldEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Column {
                            Text("Dark Mode for Webpages", style = MaterialTheme.typography.titleSmall)
                            Text("Force dark theme preserving images", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Switch(
                        checked = darkWebPagesEnabled,
                        onCheckedChange = onToggleDarkWebPages,
                        modifier = Modifier.testTag("page_dark_web_switch")
                    )
                }

                HorizontalDivider()

                // 3. User-Agent Switcher
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("User-Agent Profile", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        UserAgentMode.entries.forEach { mode ->
                            FilterChip(
                                selected = tab.userAgentMode == mode,
                                onClick = { onSelectUserAgent(mode) },
                                label = { Text(mode.shortLabel) },
                                modifier = Modifier.testTag("ua_chip_${mode.name.lowercase()}")
                            )
                        }
                    }
                }

                HorizontalDivider()

                // 4. Per-Tab Auto-Refresh Timer
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Auto-Refresh Timer", style = MaterialTheme.typography.labelLarge)
                        if (tab.autoRefreshSec > 0) {
                            Text(
                                text = "Next in ${tab.autoRefreshRemaining}s",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = ShieldEmerald,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    val intervals = listOf(0 to "Off", 15 to "15s", 30 to "30s", 60 to "1m", 300 to "5m", 600 to "10m")
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        intervals.forEach { (sec, label) ->
                            FilterChip(
                                selected = tab.autoRefreshSec == sec,
                                onClick = { onSelectAutoRefresh(sec) },
                                label = { Text(label) },
                                modifier = Modifier.testTag("autorefresh_chip_$sec")
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Done") }
        }
    )
}

@Composable
fun ScreenshotChooserDialog(
    pageTitle: String,
    onCaptureVisible: (useJpeg: Boolean) -> Unit,
    onCaptureFullPage: (useJpeg: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var useJpeg by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.PhotoCamera, contentDescription = null, tint = ShieldEmerald) },
        title = { Text("Webpage Screenshot") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = pageTitle.ifBlank { "Current Webpage" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !useJpeg,
                        onClick = { useJpeg = false },
                        label = { Text("PNG (Lossless)") }
                    )
                    FilterChip(
                        selected = useJpeg,
                        onClick = { useJpeg = true },
                        label = { Text("JPG (Compact)") }
                    )
                }
                Button(
                    onClick = {
                        onDismiss()
                        onCaptureVisible(useJpeg)
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("screenshot_visible_button")
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Capture Visible Screen")
                }
                FilledTonalButton(
                    onClick = {
                        onDismiss()
                        onCaptureFullPage(useJpeg)
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("screenshot_fullpage_button")
                ) {
                    Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Capture Full Webpage")
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun SiteDataCleanerDialog(
    currentHost: String,
    hasActiveSite: Boolean,
    onClearCurrentSite: () -> Unit,
    onClearAllData: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.CleaningServices, contentDescription = null, tint = WarningAmber) },
        title = { Text("Site Data & Cookie Cleaner") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = if (hasActiveSite && currentHost.isNotBlank()) {
                        "Clear cookies, localStorage, and cached files for $currentHost, or wipe all browsing data."
                    } else {
                        "Clear all cookies, site storage, form data, and browser cache across Velo."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (hasActiveSite && currentHost.isNotBlank()) {
                    Button(
                        onClick = {
                            onDismiss()
                            onClearCurrentSite()
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("clear_current_site_data_button")
                    ) {
                        Text("Clear $currentHost Data")
                    }
                }
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onClearAllData()
                    },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("clear_all_site_data_button")
                ) {
                    Text("Clear All Browsing Data")
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
