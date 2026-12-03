package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.browser.ActiveDownloadProgress
import com.example.browser.DetectedImageMedia
import com.example.browser.DetectedVideoMedia
import com.example.browser.DownloadFileFilter
import com.example.browser.DownloadSortOrder
import com.example.browser.DownloadTransferStatus
import com.example.browser.DownloadedMediaItem
import com.example.browser.ImageDownloadFormat
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ShieldEmerald
import com.example.ui.theme.WarningAmber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun VideoDownloaderSheet(
    initialTab: Int = 0,
    hasStorageAccess: Boolean = true,
    hasNotificationPermission: Boolean = true,
    detectedVideos: List<DetectedVideoMedia>,
    detectedImages: List<DetectedImageMedia>,
    downloadedVideos: List<DownloadedMediaItem>,
    activeDownloads: List<ActiveDownloadProgress>,
    onRequestStoragePermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenDownloadsFolder: () -> Unit,
    onRescanPage: () -> Unit,
    onDownloadVideo: (url: String, title: String, quality: String) -> Unit,
    onSystemDownload: (url: String, title: String) -> Unit,
    onDownloadImageInFormat: (url: String, title: String, format: ImageDownloadFormat) -> Unit,
    onDownloadAllMedia: (videos: List<DetectedVideoMedia>, images: List<DetectedImageMedia>) -> Unit,
    onCancelDownload: (transferId: String) -> Unit,
    onRetryDownload: (ActiveDownloadProgress) -> Unit,
    onDismissFailedDownload: (transferId: String) -> Unit,
    onPlayStream: (DetectedVideoMedia) -> Unit,
    onPlayDownloaded: (DownloadedMediaItem) -> Unit,
    onShareDownloaded: (DownloadedMediaItem) -> Unit,
    onHideDownloadedInVault: (DownloadedMediaItem) -> Unit,
    onDeleteDownloaded: (DownloadedMediaItem) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    var directUrlInput by remember { mutableStateOf("") }
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var selectedImageFormat by remember { mutableStateOf(ImageDownloadFormat.ORIGINAL) }
    var selectedFileFilter by remember { mutableStateOf(DownloadFileFilter.ALL) }
    var selectedSortOrder by remember { mutableStateOf(DownloadSortOrder.DATE_NEWEST) }
    var sortMenuExpanded by remember { mutableStateOf(false) }

    val ongoingDownloads = remember(activeDownloads) {
        activeDownloads.filter {
            it.status != DownloadTransferStatus.FAILED && it.status != DownloadTransferStatus.SUCCESSFUL
        }
    }
    val hasActiveInAppTransfer = remember(ongoingDownloads) {
        ongoingDownloads.any { !it.isSystemManaged }
    }
    val totalDetectedMedia = detectedVideos.size + detectedImages.size

    val filterCounts = remember(downloadedVideos) {
        mapOf(
            DownloadFileFilter.ALL to downloadedVideos.size,
            DownloadFileFilter.VIDEO to downloadedVideos.count { it.fileCategory == DownloadFileFilter.VIDEO },
            DownloadFileFilter.IMAGE to downloadedVideos.count { it.fileCategory == DownloadFileFilter.IMAGE },
            DownloadFileFilter.PDF to downloadedVideos.count { it.fileCategory == DownloadFileFilter.PDF },
            DownloadFileFilter.OTHER to downloadedVideos.count { it.fileCategory == DownloadFileFilter.OTHER }
        )
    }

    val filteredAndSortedDownloads = remember(downloadedVideos, selectedFileFilter, selectedSortOrder) {
        val filtered = if (selectedFileFilter == DownloadFileFilter.ALL) {
            downloadedVideos
        } else {
            downloadedVideos.filter { it.fileCategory == selectedFileFilter }
        }
        when (selectedSortOrder) {
            DownloadSortOrder.DATE_NEWEST -> filtered.sortedByDescending { it.createdAtMillis }
            DownloadSortOrder.DATE_OLDEST -> filtered.sortedBy { it.createdAtMillis }
            DownloadSortOrder.NAME_ASC -> filtered.sortedBy { it.title.lowercase(Locale.US) }
            DownloadSortOrder.SIZE_DESC -> filtered.sortedByDescending { it.byteSize }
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
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Universal Media & Downloads",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Video & Full-Size Image Downloader • Live Progress",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onRescanPage,
                modifier = Modifier.size(48.dp).testTag("rescan_videos_button")
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Scan page for videos and images")
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(48.dp).testTag("close_video_downloader_button")
            ) {
                Icon(Icons.Default.Close, contentDescription = "Close downloads manager")
            }
        }

        // Public Downloads Storage Banner + 1-Tap "Open Folder"
        Surface(
            color = if (hasStorageAccess) {
                ShieldEmerald.copy(alpha = 0.12f)
            } else {
                WarningAmber.copy(alpha = 0.15f)
            },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .border(
                    1.dp,
                    if (hasStorageAccess) ShieldEmerald.copy(alpha = 0.35f) else WarningAmber.copy(alpha = 0.45f),
                    RoundedCornerShape(14.dp)
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (hasStorageAccess) Icons.Default.CheckCircle else Icons.Default.Storage,
                    contentDescription = null,
                    tint = if (hasStorageAccess) ShieldEmerald else WarningAmber,
                    modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (hasStorageAccess) "Saving to Downloads/Velo" else "Storage Access Needed",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (hasStorageAccess) {
                            "Files appear in your phone's Downloads & Gallery"
                        } else {
                            "Grant storage access to save files in Downloads/Velo"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (hasStorageAccess) {
                    OutlinedButton(
                        onClick = onOpenDownloadsFolder,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("open_system_downloads_folder_button")
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.open_downloads_folder_action),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                } else {
                    Button(
                        onClick = onRequestStoragePermission,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("grant_storage_permission_button")
                    ) {
                        Text(
                            text = stringResource(R.string.grant_storage_permission_action),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }

        // Optional Completion Alerts Banner (Android 13+ when POST_NOTIFICATIONS is not granted)
        if (!hasNotificationPermission) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                        RoundedCornerShape(14.dp)
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.NotificationsActive,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.enable_download_alerts_title),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.enable_download_alerts_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = onRequestNotificationPermission,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("enable_download_notifications_button")
                    ) {
                        Text(
                            text = stringResource(R.string.enable_download_alerts_action),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }

        // Section Filter Tabs (Downloads / Page Videos / Page Images)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val downloadsLabel = if (ongoingDownloads.isNotEmpty()) {
                "Downloads (${ongoingDownloads.size} active • ${downloadedVideos.size})"
            } else {
                "Downloads (${downloadedVideos.size})"
            }
            FilterChip(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                label = { Text(downloadsLabel) },
                modifier = Modifier.testTag("downloader_tab_saved")
            )
            FilterChip(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                label = { Text("Page Videos (${detectedVideos.size})") },
                modifier = Modifier.testTag("downloader_tab_videos")
            )
            FilterChip(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                label = { Text("Page Images (${detectedImages.size})") },
                modifier = Modifier.testTag("downloader_tab_images")
            )
        }

        // Batch "Download All" Action Bar whenever videos or full-size images are detected on the page
        if (totalDetectedMedia > 0) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.42f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                        RoundedCornerShape(14.dp)
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.DownloadForOffline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Page Media Ready ($totalDetectedMedia files)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${detectedVideos.size} video(s) • ${detectedImages.size} full-size image(s)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = {
                            selectedTab = 0
                            onDownloadAllMedia(detectedVideos, detectedImages)
                        },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("download_all_media_button")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "${stringResource(R.string.download_all_action)} ($totalDetectedMedia)",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Compact Pinned Live Progress Summary while browsing Page Videos / Page Images
        if (ongoingDownloads.isNotEmpty() && selectedTab != 0) {
            PinnedDownloadsSummaryBar(
                ongoingDownloads = ongoingDownloads,
                onOpenDownloadsTab = { selectedTab = 0 },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (selectedTab) {
                // TAB 0: DOWNLOADS MANAGER (ACTIVE TRANSFERS + DIRECT URL + COMPLETED FILES)
                0 -> {
                    // Downloading Now Section (Multi-transfer Android DownloadManager + In-App)
                    if (activeDownloads.isNotEmpty()) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Downloading Now (${activeDownloads.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                if (ongoingDownloads.isNotEmpty()) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            text = "LIVE PROGRESS",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                        }
                        items(activeDownloads, key = { it.transferId }) { transfer ->
                            ActiveDownloadTransferCard(
                                transfer = transfer,
                                onCancel = { onCancelDownload(transfer.transferId) },
                                onRetry = { onRetryDownload(transfer) },
                                onDismissFailed = { onDismissFailedDownload(transfer.transferId) }
                            )
                        }
                    }

                    // Direct Any-File URL Downloader
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Download Any File or Stream URL",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                OutlinedTextField(
                                    value = directUrlInput,
                                    onValueChange = { directUrlInput = it },
                                    placeholder = { Text("Paste .mp4, .m3u8, .pdf, .zip, .apk, .mp3, or image link") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().testTag("direct_video_url_input")
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            if (directUrlInput.isNotBlank()) {
                                                onDownloadVideo(directUrlInput.trim(), "", "Auto")
                                                directUrlInput = ""
                                            }
                                        },
                                        enabled = directUrlInput.isNotBlank(),
                                        modifier = Modifier.weight(1f).testTag("start_direct_download_button")
                                    ) {
                                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Download")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            if (directUrlInput.isNotBlank()) {
                                                onSystemDownload(directUrlInput.trim(), "")
                                                directUrlInput = ""
                                            }
                                        },
                                        enabled = directUrlInput.isNotBlank(),
                                        modifier = Modifier.testTag("system_dm_direct_button")
                                    ) {
                                        Text("System DM")
                                    }
                                }
                            }
                        }
                    }

                    // Completed Downloads Section Header + Sort Selector
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Downloaded Files (${filteredAndSortedDownloads.size})",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Box {
                                OutlinedButton(
                                    onClick = { sortMenuExpanded = true },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("downloads_sort_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Sort,
                                        contentDescription = stringResource(R.string.sort_downloads_cd),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = selectedSortOrder.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                DropdownMenu(
                                    expanded = sortMenuExpanded,
                                    onDismissRequest = { sortMenuExpanded = false }
                                ) {
                                    DownloadSortOrder.entries.forEach { order ->
                                        DropdownMenuItem(
                                            text = { Text(order.label) },
                                            trailingIcon = if (selectedSortOrder == order) {
                                                {
                                                    Icon(
                                                        imageVector = Icons.Default.Check,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            } else null,
                                            onClick = {
                                                selectedSortOrder = order
                                                sortMenuExpanded = false
                                            },
                                            modifier = Modifier.testTag("downloads_sort_${order.name.lowercase()}")
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // File Type Filter Chips (All / Video / Image / PDF / Other)
                    if (downloadedVideos.isNotEmpty()) {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                DownloadFileFilter.entries.forEach { filter ->
                                    val count = filterCounts[filter] ?: 0
                                    FilterChip(
                                        selected = selectedFileFilter == filter,
                                        onClick = { selectedFileFilter = filter },
                                        label = {
                                            Text(
                                                text = if (filter == DownloadFileFilter.ALL) {
                                                    "${filter.label} ($count)"
                                                } else {
                                                    "${filter.label} ($count)"
                                                }
                                            )
                                        },
                                        modifier = Modifier.testTag("downloads_filter_${filter.name.lowercase()}")
                                    )
                                }
                            }
                        }
                    }

                    if (downloadedVideos.isEmpty()) {
                        item {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "No downloaded files yet",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = "Tap any file link on a website, paste a URL above, or switch to Page Videos / Page Images. Every saved file appears here and in your phone's Downloads/Velo folder.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else if (filteredAndSortedDownloads.isEmpty()) {
                        item {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "No ${selectedFileFilter.label} files found",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = "Try switching back to All to view your ${downloadedVideos.size} downloaded file(s).",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    OutlinedButton(
                                        onClick = { selectedFileFilter = DownloadFileFilter.ALL },
                                        modifier = Modifier.testTag("reset_downloads_filter_button")
                                    ) {
                                        Text("Show All Files")
                                    }
                                }
                            }
                        }
                    } else {
                        items(filteredAndSortedDownloads, key = { it.id }) { item ->
                            DownloadedVideoCard(
                                item = item,
                                onPlay = { onPlayDownloaded(item) },
                                onShare = { onShareDownloaded(item) },
                                onHideInVault = { onHideDownloadedInVault(item) },
                                onDelete = { onDeleteDownloaded(item) }
                            )
                        }
                    }
                }

                // TAB 1: PAGE VIDEOS
                1 -> {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Detected Videos (${detectedVideos.size})",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            if (detectedVideos.size > 1) {
                                OutlinedButton(
                                    onClick = {
                                        selectedTab = 0
                                        onDownloadAllMedia(detectedVideos, emptyList())
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("download_all_videos_button")
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Download All Videos", style = MaterialTheme.typography.labelSmall)
                                }
                            } else if (detectedVideos.isNotEmpty()) {
                                Surface(
                                    color = ShieldEmerald.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = "READY",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = ShieldEmerald,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (detectedVideos.isEmpty()) {
                        item {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Text(
                                        text = "No videos detected on this tab yet",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Start playing an embedded HTML5/M3U8/MP4 video on a webpage and tap Refresh (top right) to capture its stream. Note: DRM-protected platforms like YouTube restrict third-party video downloads.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        items(detectedVideos, key = { it.url }) { media ->
                            DetectedVideoCard(
                                media = media,
                                isBusy = media.formatLabel == "HLS" && hasActiveInAppTransfer,
                                onDownload = {
                                    selectedTab = 0
                                    onDownloadVideo(media.url, media.title, media.qualityLabel)
                                },
                                onSystemDownload = {
                                    selectedTab = 0
                                    onSystemDownload(media.url, media.title)
                                },
                                onPlay = { onPlayStream(media) }
                            )
                        }
                    }
                }

                // TAB 2: FULL-SIZE MULTI-FORMAT PAGE IMAGE DOWNLOADER
                else -> {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Full-Size Image Output Format",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    if (detectedImages.size > 1) {
                                        OutlinedButton(
                                            onClick = {
                                                selectedTab = 0
                                                onDownloadAllMedia(emptyList(), detectedImages)
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            modifier = Modifier.testTag("download_all_images_button")
                                        ) {
                                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("All (${detectedImages.size})", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                                Text(
                                    text = "Downloads the highest-resolution source image and converts it losslessly into your chosen format:",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ImageDownloadFormat.entries.forEach { fmt ->
                                        FilterChip(
                                            selected = selectedImageFormat == fmt,
                                            onClick = { selectedImageFormat = fmt },
                                            label = { Text(fmt.label) },
                                            modifier = Modifier.testTag("img_format_chip_${fmt.name.lowercase()}")
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (detectedImages.isEmpty()) {
                        item {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Text(
                                        text = "No webpage images scanned yet",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Open any webpage with photos and tap Refresh above, or long-press any image on the page to download in full size.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        items(detectedImages, key = { it.url }) { img ->
                            DetectedImageCard(
                                image = img,
                                selectedFormat = selectedImageFormat,
                                isBusy = hasActiveInAppTransfer,
                                onDownload = {
                                    selectedTab = 0
                                    onDownloadImageInFormat(img.url, img.title, selectedImageFormat)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PinnedDownloadsSummaryBar(
    ongoingDownloads: List<ActiveDownloadProgress>,
    onOpenDownloadsTab: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lead = ongoingDownloads.first()
    val determinate = ongoingDownloads.filter { it.totalBytes > 0L }
    val aggregateFraction = if (determinate.isNotEmpty()) {
        val dl = determinate.sumOf { it.downloadedBytes }
        val tot = determinate.sumOf { it.totalBytes }
        if (tot > 0L) (dl.toFloat() / tot.toFloat()).coerceIn(0f, 1f) else -1f
    } else {
        -1f
    }
    val animatedProgress by animateFloatAsState(
        targetValue = aggregateFraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 280),
        label = "pinned_download_progress"
    )
    val label = if (ongoingDownloads.size == 1) {
        lead.title
    } else {
        "${ongoingDownloads.size} active transfers • ${lead.title}"
    }
    val pctLabel = if (aggregateFraction >= 0f) "${(aggregateFraction * 100f).toInt()}%" else "..."

    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
            .clickable(onClick = onOpenDownloadsTab)
            .testTag("pinned_active_downloads_summary")
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = pctLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (aggregateFraction >= 0f) {
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                )
            }
        }
    }
}

@Composable
private fun ActiveDownloadTransferCard(
    transfer: ActiveDownloadProgress,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDismissFailed: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isFailed = transfer.status == DownloadTransferStatus.FAILED
    val isPaused = transfer.status == DownloadTransferStatus.PAUSED
    val isQueued = transfer.status == DownloadTransferStatus.QUEUED

    val accentColor = when (transfer.status) {
        DownloadTransferStatus.FAILED -> MaterialTheme.colorScheme.error
        DownloadTransferStatus.PAUSED, DownloadTransferStatus.QUEUED -> WarningAmber
        DownloadTransferStatus.SUCCESSFUL -> ShieldEmerald
        DownloadTransferStatus.RUNNING -> MaterialTheme.colorScheme.primary
    }

    val containerColor = when (transfer.status) {
        DownloadTransferStatus.FAILED -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.32f)
        DownloadTransferStatus.PAUSED, DownloadTransferStatus.QUEUED -> WarningAmber.copy(alpha = 0.12f)
        else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f)
    }

    val animatedFraction by animateFloatAsState(
        targetValue = transfer.fraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 300),
        label = "transfer_progress_${transfer.transferId}"
    )

    val pct = transfer.progressPercent
    val sizeText = when {
        transfer.totalBytes > 0L -> "${formatTransferBytes(transfer.downloadedBytes)} / ${formatTransferBytes(transfer.totalBytes)}"
        transfer.downloadedBytes > 0L -> "${formatTransferBytes(transfer.downloadedBytes)} downloaded..."
        isQueued -> "Waiting to start..."
        isFailed -> transfer.statusDetail ?: "Transfer interrupted"
        else -> "Connecting..."
    }

    Surface(
        color = containerColor,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            .testTag("active_download_card_${transfer.transferId}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .background(accentColor.copy(alpha = 0.16f), RoundedCornerShape(11.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    when (transfer.status) {
                        DownloadTransferStatus.FAILED -> Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = "Download failed",
                            tint = accentColor,
                            modifier = Modifier.size(20.dp)
                        )
                        DownloadTransferStatus.PAUSED -> Icon(
                            imageVector = Icons.Default.PauseCircle,
                            contentDescription = "Download paused",
                            tint = accentColor,
                            modifier = Modifier.size(20.dp)
                        )
                        DownloadTransferStatus.QUEUED -> Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = "Download queued",
                            tint = accentColor,
                            modifier = Modifier.size(20.dp)
                        )
                        else -> CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.4.dp,
                            color = accentColor
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = transfer.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            color = accentColor.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = transfer.status.label.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = accentColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Text(
                            text = if (transfer.isSystemManaged) "DownloadManager" else "In-App",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Bold Monospace Percentage Pill
                Surface(
                    color = accentColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = when {
                            isFailed -> "ERR"
                            pct != null -> "$pct%"
                            isQueued -> "0%"
                            else -> "..."
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = accentColor,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            // Determinate / Indeterminate Smooth Linear Progress Bar
            if (!isFailed) {
                if (transfer.fraction >= 0f && !isQueued) {
                    LinearProgressIndicator(
                        progress = { animatedFraction },
                        color = accentColor,
                        trackColor = accentColor.copy(alpha = 0.2f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .testTag("download_progress_bar_${transfer.transferId}")
                    )
                } else {
                    LinearProgressIndicator(
                        color = accentColor,
                        trackColor = accentColor.copy(alpha = 0.2f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .testTag("download_progress_bar_${transfer.transferId}")
                    )
                }
            }

            // Byte Telemetry + Status Detail + Action Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = sizeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = if (isFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                    )
                    val detail = transfer.statusDetail
                    if (!detail.isNullOrBlank() && !isFailed) {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (isFailed) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = onRetry,
                            modifier = Modifier.testTag("retry_download_${transfer.transferId}")
                        ) {
                            Text("Retry", color = MaterialTheme.colorScheme.primary)
                        }
                        TextButton(
                            onClick = onDismissFailed,
                            modifier = Modifier.testTag("dismiss_download_${transfer.transferId}")
                        ) {
                            Text("Dismiss", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    TextButton(
                        onClick = onCancel,
                        modifier = Modifier.testTag("cancel_download_${transfer.transferId}")
                    ) {
                        Text(
                            text = if (isPaused || isQueued) "Remove" else "Cancel",
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}

private fun formatTransferBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val mb = 1024.0 * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> "${"%.2f".format(bytes / gb)} GB"
        bytes >= mb -> "${"%.2f".format(bytes / mb)} MB"
        else -> "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    }
}

@Composable
private fun DetectedImageCard(
    image: DetectedImageMedia,
    selectedFormat: ImageDownloadFormat,
    isBusy: Boolean,
    onDownload: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Image, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = image.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (image.url.startsWith("data:")) "Inline Image Data" else image.url,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    color = ShieldEmerald.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "${image.formatLabel} • ${image.resolutionLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = ShieldEmerald,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            Button(
                onClick = onDownload,
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth().testTag("download_detected_image_button")
            ) {
                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Download Full Size (${selectedFormat.label})")
            }
        }
    }
}

@Composable
private fun DetectedVideoCard(
    media: DetectedVideoMedia,
    isBusy: Boolean,
    onDownload: () -> Unit,
    onSystemDownload: () -> Unit,
    onPlay: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Movie, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = media.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = media.url,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    color = WarningAmber.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "${media.formatLabel} • ${media.qualityLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = WarningAmber,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onDownload,
                    enabled = !isBusy,
                    modifier = Modifier.weight(1f).testTag("download_detected_video_button")
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Download")
                }
                if (media.formatLabel != "HLS") {
                    OutlinedButton(
                        onClick = onSystemDownload,
                        modifier = Modifier.testTag("system_dm_detected_video_button")
                    ) {
                        Text("DM")
                    }
                }
                OutlinedButton(
                    onClick = onPlay,
                    modifier = Modifier.testTag("play_detected_video_button")
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Play")
                }
            }
        }
    }
}

@Composable
private fun DownloadedVideoCard(
    item: DownloadedMediaItem,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onHideInVault: () -> Unit,
    onDelete: () -> Unit
) {
    val lowerMime = item.mimeType.lowercase()
    val fmt = item.formatLabel.uppercase()
    val isPdf = lowerMime == "application/pdf" || fmt == "PDF"
    val isImage = lowerMime.startsWith("image/") || fmt in setOf("PNG", "JPG", "JPEG", "WEBP", "GIF", "BMP", "AVIF", "IMAGE")
    val isAudio = lowerMime.startsWith("audio/") || fmt in setOf("MP3", "M4A", "WAV", "OGG", "FLAC", "AAC", "OPUS", "AUDIO")
    val isVideo = lowerMime.startsWith("video/") || fmt in setOf("MP4", "WEBM", "MKV", "MOV", "M4V", "3GP", "TS", "HLS", "HLS/TS", "HLS/MP4", "VIDEO")

    val itemIcon = when {
        isPdf -> Icons.Default.PictureAsPdf
        isImage -> Icons.Default.Image
        isAudio -> Icons.Default.MusicNote
        isVideo -> Icons.Default.VideoFile
        else -> Icons.Default.Description
    }
    val actionLabel = when {
        isPdf -> "Open PDF"
        isImage -> "View"
        isAudio -> "Play"
        isVideo -> "Play"
        else -> "Open"
    }
    val actionIcon = if (isVideo || isAudio) Icons.Default.PlayArrow else Icons.Default.OpenInNew

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(ShieldEmerald.copy(alpha = 0.16f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(itemIcon, contentDescription = null, tint = ShieldEmerald)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val sizeText = if (item.byteSize >= 1024L * 1024L) {
                        "${"%.1f".format(item.byteSize / (1024.0 * 1024.0))} MB"
                    } else {
                        "${(item.byteSize / 1024L).coerceAtLeast(1L)} KB"
                    }
                    val dateText = remember(item.createdAtMillis) {
                        formatDownloadTimestamp(item.createdAtMillis)
                    }
                    Text(
                        text = "${item.formatLabel} • $sizeText • $dateText",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onShare,
                    modifier = Modifier.size(48.dp).testTag("share_downloaded_video_${item.id}")
                ) {
                    Icon(Icons.Default.Share, contentDescription = "Share file", tint = MaterialTheme.colorScheme.primary)
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(48.dp).testTag("delete_downloaded_video_${item.id}")
                ) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete download", tint = MaterialTheme.colorScheme.error)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onPlay,
                    modifier = Modifier.weight(1f).testTag("play_downloaded_video_${item.id}")
                ) {
                    Icon(actionIcon, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(actionLabel)
                }
                if (isPdf || isImage || isAudio || isVideo) {
                    OutlinedButton(
                        onClick = onHideInVault,
                        modifier = Modifier.weight(1f).testTag("hide_downloaded_video_${item.id}")
                    ) {
                        Icon(Icons.Default.EnhancedEncryption, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Hide in Vault")
                    }
                }
            }
        }
    }
}

private fun formatDownloadTimestamp(millis: Long): String {
    if (millis <= 0L) return ""
    return try {
        SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(millis))
    } catch (_: Exception) {
        ""
    }
}

