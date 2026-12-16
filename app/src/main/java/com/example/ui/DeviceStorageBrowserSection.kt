package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.media.DeviceStorageEntry
import com.example.media.DeviceStorageUiState
import com.example.media.StorageConnectionStatus
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ShieldEmerald
import com.example.ui.theme.WarningAmber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class StorageCategoryFilter(val label: String) {
    ALL("All"),
    VIDEO("Videos"),
    AUDIO("Audio"),
    IMAGE("Images"),
    PDF("PDFs"),
    OTHER("Other")
}

@Composable
fun DeviceStorageBrowserSection(
    storageState: DeviceStorageUiState,
    textFilePreview: Pair<String, String>?,
    onConnectFolder: () -> Unit,
    onDisconnectFolder: () -> Unit,
    onBrowseSystemFilePicker: () -> Unit,
    onRefreshFolder: () -> Unit,
    onToggleMirrorDownloads: (Boolean) -> Unit,
    onNavigateBreadcrumb: (Int) -> Unit,
    onOpenEntry: (DeviceStorageEntry) -> Unit,
    onShareEntry: (DeviceStorageEntry) -> Unit,
    onHideEntryInVault: (DeviceStorageEntry) -> Unit,
    onDeleteEntry: (DeviceStorageEntry) -> Unit,
    onCloseTextPreview: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedCategory by remember { mutableStateOf(StorageCategoryFilter.ALL) }
    var pendingDeleteEntry by remember { mutableStateOf<DeviceStorageEntry?>(null) }

    val filteredEntries = remember(storageState.entries, selectedCategory) {
        if (selectedCategory == StorageCategoryFilter.ALL) {
            storageState.entries
        } else {
            storageState.entries.filter { entry ->
                entry.isDirectory || entryMatchesFilter(entry, selectedCategory)
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        when (storageState.status) {
            StorageConnectionStatus.NOT_CONNECTED,
            StorageConnectionStatus.PERMISSION_REVOKED -> {
                item {
                    StorageOnboardingCard(
                        isPermissionRevoked = storageState.status == StorageConnectionStatus.PERMISSION_REVOKED,
                        previousFolderLabel = storageState.rootLabel,
                        errorMessage = storageState.errorMessage,
                        onConnectFolder = onConnectFolder,
                        onBrowseSystemFilePicker = onBrowseSystemFilePicker
                    )
                }
            }

            StorageConnectionStatus.CONNECTED -> {
                // Connected Folder Status & Mirror Toggle Card
                item {
                    ConnectedStorageHeaderCard(
                        storageState = storageState,
                        onSwitchFolder = onConnectFolder,
                        onBrowseSystemFilePicker = onBrowseSystemFilePicker,
                        onRefreshFolder = onRefreshFolder,
                        onDisconnectFolder = onDisconnectFolder,
                        onToggleMirrorDownloads = onToggleMirrorDownloads
                    )
                }

                // Breadcrumb Path Navigation
                if (storageState.breadcrumbs.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            storageState.breadcrumbs.forEachIndexed { idx, crumb ->
                                val isCurrent = idx == storageState.breadcrumbs.lastIndex
                                Surface(
                                    onClick = { onNavigateBreadcrumb(idx) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isCurrent) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                                    },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("storage_breadcrumb_$idx")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (idx == 0) {
                                            Icon(
                                                imageVector = Icons.Default.Storage,
                                                contentDescription = null,
                                                tint = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                        Text(
                                            text = crumb.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (!isCurrent) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Category Filter Chips
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StorageCategoryFilter.entries.forEach { filter ->
                            FilterChip(
                                selected = selectedCategory == filter,
                                onClick = { selectedCategory = filter },
                                label = { Text(filter.label) },
                                modifier = Modifier.testTag("storage_filter_${filter.name.lowercase(Locale.US)}")
                            )
                        }
                    }
                }

                // Error Banner if any
                if (!storageState.errorMessage.isNullOrBlank()) {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WarningAmber,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                                Text(
                                    text = storageState.errorMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // Loading / Empty / File Rows
                if (storageState.isLoading) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 36.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(32.dp))
                                Text(
                                    text = "Reading internal storage folder…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else if (filteredEntries.isEmpty()) {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FolderOpen,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(34.dp)
                                )
                                Text(
                                    text = if (selectedCategory == StorageCategoryFilter.ALL) {
                                        "This folder is empty"
                                    } else {
                                        "No ${selectedCategory.label.lowercase(Locale.US)} in this folder"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Tap System Picker to open a file from anywhere else on your device, or switch to another folder.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    items(filteredEntries, key = { it.documentId }) { entry ->
                        DeviceStorageEntryRow(
                            entry = entry,
                            onClick = { onOpenEntry(entry) },
                            onShare = { onShareEntry(entry) },
                            onHideInVault = { onHideEntryInVault(entry) },
                            onRequestDelete = { pendingDeleteEntry = entry }
                        )
                    }
                }
            }
        }
    }

    // Delete Confirmation Dialog
    pendingDeleteEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingDeleteEntry = null },
            title = { Text("Delete from device storage?") },
            text = {
                Text("\"${entry.displayName}\" will be permanently removed from your connected folder.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteEntry = null
                        onDeleteEntry(entry)
                    },
                    modifier = Modifier.testTag("confirm_delete_storage_entry_button")
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteEntry = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // In-App Text / JSON / Log Preview Dialog
    textFilePreview?.let { (fileTitle, fileContent) ->
        AlertDialog(
            onDismissRequest = onCloseTextPreview,
            title = {
                Text(
                    text = fileTitle,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp)
                ) {
                    Text(
                        text = fileContent.ifBlank { "(Empty file)" },
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = onCloseTextPreview,
                    modifier = Modifier.testTag("close_text_preview_button")
                ) {
                    Text("Close")
                }
            }
        )
    }
}

@Composable
private fun StorageOnboardingCard(
    isPermissionRevoked: Boolean,
    previousFolderLabel: String,
    errorMessage: String?,
    onConnectFolder: () -> Unit,
    onBrowseSystemFilePicker: () -> Unit
) {
    val accentColor = if (isPermissionRevoked) WarningAmber else MaterialTheme.colorScheme.primary
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, accentColor.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPermissionRevoked) Icons.Default.WarningAmber else Icons.Default.CreateNewFolder,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isPermissionRevoked) {
                            stringResource(R.string.storage_permission_revoked_title)
                        } else {
                            stringResource(R.string.storage_connect_title)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isPermissionRevoked && previousFolderLabel.isNotBlank()) {
                            "Previous folder: $previousFolderLabel"
                        } else {
                            "Android Storage Access Framework (SAF) • No extra permissions needed"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Text(
                text = errorMessage ?: stringResource(R.string.storage_connect_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onConnectFolder,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("connect_internal_folder_button")
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isPermissionRevoked) {
                            stringResource(R.string.storage_reconnect_folder_action)
                        } else {
                            stringResource(R.string.storage_connect_folder_action)
                        },
                        fontWeight = FontWeight.SemiBold
                    )
                }
                FilledTonalButton(
                    onClick = onBrowseSystemFilePicker,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("open_system_file_picker_button")
                ) {
                    Icon(Icons.Default.Storage, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = stringResource(R.string.storage_system_picker_action))
                }
            }
        }
    }
}

@Composable
private fun ConnectedStorageHeaderCard(
    storageState: DeviceStorageUiState,
    onSwitchFolder: () -> Unit,
    onBrowseSystemFilePicker: () -> Unit,
    onRefreshFolder: () -> Unit,
    onDisconnectFolder: () -> Unit,
    onToggleMirrorDownloads: (Boolean) -> Unit
) {
    Surface(
        color = ShieldEmerald.copy(alpha = 0.09f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, ShieldEmerald.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(ShieldEmerald)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Connected: ${storageState.rootLabel.ifBlank { "Internal Storage" }}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${storageState.entries.size} item(s) in current folder",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onRefreshFolder,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("refresh_connected_storage_button")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh connected folder")
                }
                IconButton(
                    onClick = onDisconnectFolder,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("disconnect_storage_folder_button")
                ) {
                    Icon(Icons.Default.LinkOff, contentDescription = "Disconnect storage folder")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onSwitchFolder,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("switch_connected_folder_button")
                ) {
                    Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Switch Folder", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                FilledTonalButton(
                    onClick = onBrowseSystemFilePicker,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("connected_system_picker_button")
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("System Picker", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = stringResource(R.string.storage_mirror_downloads_title),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = stringResource(R.string.storage_mirror_downloads_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = storageState.mirrorDownloadsToConnectedFolder,
                    onCheckedChange = onToggleMirrorDownloads,
                    modifier = Modifier.testTag("mirror_downloads_to_folder_switch")
                )
            }
        }
    }
}

@Composable
private fun DeviceStorageEntryRow(
    entry: DeviceStorageEntry,
    onClick: () -> Unit,
    onShare: () -> Unit,
    onHideInVault: () -> Unit,
    onRequestDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val (icon, tint) = iconForStorageEntry(entry)

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                RoundedCornerShape(14.dp)
            )
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("storage_entry_${entry.documentId.hashCode()}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(tint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(22.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                val metaText = if (entry.isDirectory) {
                    "Folder • Tap to open"
                } else {
                    val sizeText = formatStorageBytes(entry.byteSize)
                    val dateText = formatStorageDate(entry.lastModifiedMillis)
                    if (dateText.isNotBlank()) "$sizeText • $dateText" else sizeText
                }
                Text(
                    text = metaText,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (entry.isDirectory) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "Open folder",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 10.dp)
                )
            } else {
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "More actions for ${entry.displayName}"
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Open in Velo") },
                            leadingIcon = { Icon(Icons.Default.FolderOpen, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onClick()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Share") },
                            leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onShare()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Hide in Secret Vault") },
                            leadingIcon = { Icon(Icons.Default.EnhancedEncryption, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onHideInVault()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onRequestDelete()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun iconForStorageEntry(entry: DeviceStorageEntry): Pair<ImageVector, Color> {
    if (entry.isDirectory) return Icons.Default.Folder to WarningAmber
    val mime = entry.mimeType.lowercase(Locale.US)
    val name = entry.displayName.lowercase(Locale.US)
    return when {
        mime.startsWith("video/") || listOf(".mp4", ".mkv", ".webm", ".mov", ".avi", ".m4v", ".ts").any { name.endsWith(it) } ->
            Icons.Default.VideoFile to MaterialTheme.colorScheme.primary
        mime.startsWith("audio/") || listOf(".mp3", ".m4a", ".wav", ".ogg", ".flac", ".aac", ".opus").any { name.endsWith(it) } ->
            Icons.Default.AudioFile to MaterialTheme.colorScheme.tertiary
        mime.startsWith("image/") || listOf(".jpg", ".jpeg", ".png", ".webp", ".gif", ".heic", ".bmp").any { name.endsWith(it) } ->
            Icons.Default.Image to ShieldEmerald
        mime == "application/pdf" || name.endsWith(".pdf") ->
            Icons.Default.PictureAsPdf to MaterialTheme.colorScheme.error
        else ->
            Icons.Default.Description to MaterialTheme.colorScheme.secondary
    }
}

private fun entryMatchesFilter(entry: DeviceStorageEntry, filter: StorageCategoryFilter): Boolean {
    val mime = entry.mimeType.lowercase(Locale.US)
    val name = entry.displayName.lowercase(Locale.US)
    val isVideo = mime.startsWith("video/") || listOf(".mp4", ".mkv", ".webm", ".mov", ".avi", ".m4v", ".ts").any { name.endsWith(it) }
    val isAudio = !isVideo && (mime.startsWith("audio/") || listOf(".mp3", ".m4a", ".wav", ".ogg", ".flac", ".aac", ".opus").any { name.endsWith(it) })
    val isImage = mime.startsWith("image/") || listOf(".jpg", ".jpeg", ".png", ".webp", ".gif", ".heic", ".bmp").any { name.endsWith(it) }
    val isPdf = mime == "application/pdf" || name.endsWith(".pdf")
    return when (filter) {
        StorageCategoryFilter.ALL -> true
        StorageCategoryFilter.VIDEO -> isVideo
        StorageCategoryFilter.AUDIO -> isAudio
        StorageCategoryFilter.IMAGE -> isImage
        StorageCategoryFilter.PDF -> isPdf
        StorageCategoryFilter.OTHER -> !isVideo && !isAudio && !isImage && !isPdf
    }
}

private fun formatStorageBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
        mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
        else -> "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    }
}

private fun formatStorageDate(millis: Long): String {
    if (millis <= 0L) return ""
    return try {
        SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(millis))
    } catch (_: Throwable) {
        ""
    }
}
