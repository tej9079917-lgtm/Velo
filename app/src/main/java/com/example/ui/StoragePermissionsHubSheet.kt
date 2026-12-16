package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.media.DeviceStorageEntry
import com.example.media.DeviceStorageUiState
import com.example.media.StorageConnectionStatus
import com.example.system.VeloNotificationManager
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ShieldEmerald
import com.example.ui.theme.WarningAmber

@Composable
fun StoragePermissionsHubSheet(
    initialTab: Int = 0,
    deviceStorageState: DeviceStorageUiState,
    textFilePreview: Pair<String, String>?,
    hasPublicDownloadsReady: Boolean,
    notificationsEnabledInApp: Boolean,
    onSetNotificationsEnabled: (Boolean) -> Unit,
    onSendTestNotification: () -> Unit,
    onConnectStorageFolder: () -> Unit,
    onDisconnectStorageFolder: () -> Unit,
    onRefreshStorageFolder: () -> Unit,
    onToggleMirrorDownloads: (Boolean) -> Unit,
    onNavigateStorageBreadcrumb: (Int) -> Unit,
    onOpenStorageEntry: (DeviceStorageEntry) -> Unit,
    onShareStorageEntry: (DeviceStorageEntry) -> Unit,
    onHideStorageEntryInVault: (DeviceStorageEntry) -> Unit,
    onDeleteStorageEntry: (DeviceStorageEntry) -> Unit,
    onCloseTextPreview: () -> Unit,
    onBrowseSystemFilePicker: () -> Unit,
    onOpenGalleryUri: (Uri) -> Unit,
    onOpenAppearanceStudio: () -> Unit,
    onOpenDownloadsFolder: () -> Unit,
    onBeforeLaunchSystemPicker: () -> Unit,
    onShowNotice: (String) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)

    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val notifHelper = remember(context) { VeloNotificationManager(context) }

    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    var notificationsGranted by remember { mutableStateOf(notifHelper.hasNotificationPermission()) }
    var microphoneGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    var askedNotificationsOnce by remember { mutableStateOf(false) }
    var askedMicOnce by remember { mutableStateOf(false) }

    fun refreshLivePermissionState() {
        notificationsGranted = notifHelper.hasNotificationPermission()
        microphoneGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (deviceStorageState.status != StorageConnectionStatus.NOT_CONNECTED) {
            onRefreshStorageFolder()
        }
    }

    // Auto-refresh permissions whenever returning from Android System Settings or a runtime dialog
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshLivePermissionState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        askedNotificationsOnce = true
        notificationsGranted = granted || notifHelper.hasNotificationPermission()
        if (notificationsGranted) {
            onSetNotificationsEnabled(true)
            onShowNotice("Notification permission granted.")
        } else {
            onShowNotice("Notifications blocked by Android — tap Notification Settings to turn them on.")
        }
    }

    val microphonePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        askedMicOnce = true
        microphoneGranted = granted
        if (granted) {
            onShowNotice("Microphone permission granted for Voice Search & web audio.")
        } else {
            onShowNotice("Microphone denied — you can enable it anytime in Android App Permissions.")
        }
    }

    // Zero-permission Android Photo Picker for Gallery access (Play policy compliant)
    val galleryPhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onOpenGalleryUri(uri)
        }
    }

    val galleryFallbackDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onOpenGalleryUri(uri)
        }
    }

    fun launchGalleryPicker() {
        onBeforeLaunchSystemPicker()
        try {
            galleryPhotoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
            )
        } catch (_: Throwable) {
            try {
                galleryFallbackDocLauncher.launch(arrayOf("image/*", "video/*"))
            } catch (_: Throwable) {
                onShowNotice("Unable to open gallery picker on this device.")
            }
        }
    }

    fun requestOrOpenNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val runtimeGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (runtimeGranted && !notificationsGranted) {
                // System notification toggle is off for Velo — jump straight to system Notification Settings
                VeloNotificationManager.openSystemNotificationSettings(context)
                return
            }
            val shouldShowRationale = activity != null &&
                ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
            if (askedNotificationsOnce && !shouldShowRationale && !runtimeGranted) {
                VeloNotificationManager.openSystemNotificationSettings(context)
                return
            }
            onBeforeLaunchSystemPicker()
            try {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } catch (_: Throwable) {
                VeloNotificationManager.openSystemNotificationSettings(context)
            }
        } else {
            VeloNotificationManager.openSystemNotificationSettings(context)
        }
    }

    fun requestOrOpenMicrophone() {
        if (microphoneGranted) {
            VeloNotificationManager.openSystemAppPermissionsSettings(context)
            return
        }
        val shouldShowRationale = activity != null &&
            ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO)
        if (askedMicOnce && !shouldShowRationale) {
            VeloNotificationManager.openSystemAppPermissionsSettings(context)
            return
        }
        onBeforeLaunchSystemPicker()
        try {
            microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } catch (_: Throwable) {
            VeloNotificationManager.openSystemAppPermissionsSettings(context)
        }
    }

    val folderConnected = deviceStorageState.status == StorageConnectionStatus.CONNECTED
    val activeCapabilitiesCount = listOf(
        notificationsGranted,
        microphoneGranted,
        folderConnected,
        hasPublicDownloadsReady
    ).count { it }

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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Storage,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = stringResource(R.string.storage_hub_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = stringResource(R.string.storage_hub_subtitle),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("close_storage_hub_button")
            ) {
                Icon(Icons.Default.Close, contentDescription = "Close storage and access hub")
            }
        }

        // 2-Tab Pill Switcher: Storage & Files / Permissions & Access
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FilterChip(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                leadingIcon = {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                },
                label = {
                    val label = if (folderConnected) {
                        "${stringResource(R.string.storage_hub_tab_files)} (${deviceStorageState.rootLabel})"
                    } else {
                        stringResource(R.string.storage_hub_tab_files)
                    }
                    Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("storage_hub_tab_files")
            )
            FilterChip(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                leadingIcon = {
                    Icon(Icons.Default.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                },
                label = {
                    Text(
                        text = "${stringResource(R.string.storage_hub_tab_permissions)} ($activeCapabilitiesCount/4)",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("storage_hub_tab_permissions")
            )
        }

        Crossfade(
            targetState = selectedTab,
            label = "storage_hub_tabs",
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) { tab ->
            if (tab == 0) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Quick MediaStore + Gallery + System Folder Strip
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                RoundedCornerShape(14.dp)
                            )
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = ShieldEmerald,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Downloads/Velo & Gallery MediaStore Ready",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = { launchGalleryPicker() },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("storage_hub_quick_gallery_button")
                                ) {
                                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Gallery", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = onOpenDownloadsFolder,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("storage_hub_open_downloads_button")
                                ) {
                                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Downloads", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = onOpenAppearanceStudio,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("storage_hub_quick_studio_button")
                                ) {
                                    Icon(Icons.Default.Palette, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Studio", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }

                    // Embedded Connected Folder Browser (SAF Tree)
                    DeviceStorageBrowserSection(
                        storageState = deviceStorageState,
                        textFilePreview = textFilePreview,
                        onConnectFolder = onConnectStorageFolder,
                        onDisconnectFolder = onDisconnectStorageFolder,
                        onBrowseSystemFilePicker = onBrowseSystemFilePicker,
                        onRefreshFolder = onRefreshStorageFolder,
                        onToggleMirrorDownloads = onToggleMirrorDownloads,
                        onNavigateBreadcrumb = onNavigateStorageBreadcrumb,
                        onOpenEntry = onOpenStorageEntry,
                        onShareEntry = onShareStorageEntry,
                        onHideEntryInVault = onHideStorageEntryInVault,
                        onDeleteEntry = onDeleteStorageEntry,
                        onCloseTextPreview = onCloseTextPreview,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                }
            } else {
                // TAB 2: LIVE PERMISSIONS & ACCESS CENTER
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Readiness Summary Banner
                    item {
                        val allReady = activeCapabilitiesCount == 4
                        val summaryAccent = if (allReady) ShieldEmerald else MaterialTheme.colorScheme.primary
                        Surface(
                            color = summaryAccent.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, summaryAccent.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(summaryAccent.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "$activeCapabilitiesCount/4",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        color = summaryAccent
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (allReady) "All Device Access Active" else "Device Access & Permissions",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Live status refreshes automatically after every Android permission change.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    // 1. Notifications Runtime Permission Card
                    item {
                        PermissionAccessCard(
                            icon = Icons.Default.NotificationsActive,
                            title = "Notifications",
                            statusLabel = if (notificationsGranted) "ALLOWED" else "ACTION NEEDED",
                            isGranted = notificationsGranted,
                            description = if (notificationsGranted) {
                                "Download completion alerts, offline reading badges, and security notices are active in Android."
                            } else {
                                "Grant Android's Notification permission so Velo appears enabled in Permission Manager and alerts you when downloads finish."
                            },
                            primaryButtonLabel = if (notificationsGranted) {
                                "Send Test Alert"
                            } else {
                                "Allow Notifications"
                            },
                            primaryButtonTag = "perm_notifications_primary_button",
                            onPrimaryClick = {
                                if (notificationsGranted) {
                                    if (!notificationsEnabledInApp) onSetNotificationsEnabled(true)
                                    onSendTestNotification()
                                } else {
                                    requestOrOpenNotifications()
                                }
                            },
                            secondaryButtonLabel = stringResource(R.string.storage_hub_open_system_notifications),
                            secondaryButtonTag = "perm_notifications_settings_button",
                            onSecondaryClick = {
                                VeloNotificationManager.openSystemNotificationSettings(context)
                            }
                        )
                    }

                    // 2. Microphone Runtime Permission Card
                    item {
                        PermissionAccessCard(
                            icon = Icons.Default.Mic,
                            title = "Microphone",
                            statusLabel = if (microphoneGranted) "ALLOWED" else "NOT GRANTED",
                            isGranted = microphoneGranted,
                            description = if (microphoneGranted) {
                                "Voice Search and webpage microphone input are authorized in Android Permission Manager."
                            } else {
                                "Required for Voice Search and websites that request microphone access."
                            },
                            primaryButtonLabel = if (microphoneGranted) {
                                "Manage in Android"
                            } else {
                                "Allow Microphone"
                            },
                            primaryButtonTag = "perm_microphone_primary_button",
                            onPrimaryClick = { requestOrOpenMicrophone() }
                        )
                    }

                    // 3. Internal Storage & Files (SAF Connected Folder)
                    item {
                        val folderStatusText = when (deviceStorageState.status) {
                            StorageConnectionStatus.CONNECTED -> "CONNECTED"
                            StorageConnectionStatus.PERMISSION_REVOKED -> "RECONNECT"
                            StorageConnectionStatus.NOT_CONNECTED -> "NOT CONNECTED"
                        }
                        PermissionAccessCard(
                            icon = Icons.Default.FolderOpen,
                            title = "Internal Storage & Files",
                            statusLabel = folderStatusText,
                            isGranted = folderConnected,
                            description = if (folderConnected) {
                                "Connected to \"${deviceStorageState.rootLabel}\" via Android Storage Access Framework (persisted across restarts)."
                            } else {
                                "Connect Downloads, Documents, Movies, or any internal folder once to browse subfolders and files right inside Velo."
                            },
                            primaryButtonLabel = if (folderConnected) {
                                "Open Folder Browser"
                            } else {
                                stringResource(R.string.storage_connect_folder_action)
                            },
                            primaryButtonTag = "perm_storage_primary_button",
                            onPrimaryClick = {
                                if (folderConnected) {
                                    selectedTab = 0
                                } else {
                                    onConnectStorageFolder()
                                }
                            },
                            secondaryButtonLabel = "Browse Any File",
                            secondaryButtonTag = "perm_storage_picker_button",
                            onSecondaryClick = onBrowseSystemFilePicker
                        )
                    }

                    // 4. Gallery & Studio Media (Photo Picker + MediaStore)
                    item {
                        PermissionAccessCard(
                            icon = Icons.Default.PhotoLibrary,
                            title = "Gallery & Studio Media",
                            statusLabel = if (hasPublicDownloadsReady) "READY" else "PICKER READY",
                            isGranted = true,
                            description = "Saves downloads automatically to Downloads/Velo, Pictures/Velo, Movies/Velo & Music/Velo via MediaStore, and uses Android's zero-permission Photo Picker for Gallery & UI Wallpaper Studio.",
                            primaryButtonLabel = stringResource(R.string.storage_hub_gallery_picker_action),
                            primaryButtonTag = "perm_gallery_picker_button",
                            onPrimaryClick = { launchGalleryPicker() },
                            secondaryButtonLabel = stringResource(R.string.storage_hub_open_studio_action),
                            secondaryButtonTag = "perm_studio_open_button",
                            onSecondaryClick = onOpenAppearanceStudio
                        )
                    }

                    // Android 13-16 Permission Manager Transparency Note + System Jump Buttons
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                    RoundedCornerShape(16.dp)
                                )
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Info,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "About Android's Permission Manager",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Text(
                                    text = "On Android 13+, Google Play apps use Storage Access Framework and Photo Picker instead of legacy \"Storage / Files & Media\" toggles—so only Notifications and Microphone appear in Android's Permission Manager while Files, Gallery, and Studio work securely with zero extra popups.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            VeloNotificationManager.openSystemAppPermissionsSettings(context)
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("open_android_app_permissions_button")
                                    ) {
                                        Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = stringResource(R.string.storage_hub_open_system_permissions),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            VeloNotificationManager.openSystemNotificationSettings(context)
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("open_android_notification_settings_button")
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = stringResource(R.string.storage_hub_open_system_notifications),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item { Spacer(modifier = Modifier.height(12.dp)) }
                }
            }
        }
    }
}

@Composable
private fun PermissionAccessCard(
    icon: ImageVector,
    title: String,
    statusLabel: String,
    isGranted: Boolean,
    description: String,
    primaryButtonLabel: String,
    primaryButtonTag: String,
    onPrimaryClick: () -> Unit,
    secondaryButtonLabel: String? = null,
    secondaryButtonTag: String? = null,
    onSecondaryClick: (() -> Unit)? = null
) {
    val badgeColor: Color = if (isGranted) ShieldEmerald else WarningAmber
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                if (isGranted) ShieldEmerald.copy(alpha = 0.32f) else WarningAmber.copy(alpha = 0.42f),
                RoundedCornerShape(16.dp)
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(badgeColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = badgeColor,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    color = badgeColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (isGranted) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
                            contentDescription = null,
                            tint = badgeColor,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = badgeColor
                        )
                    }
                }
            }

            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isGranted) {
                    FilledTonalButton(
                        onClick = onPrimaryClick,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag(primaryButtonTag)
                    ) {
                        Text(primaryButtonLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    Button(
                        onClick = onPrimaryClick,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag(primaryButtonTag)
                    ) {
                        Text(primaryButtonLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                if (secondaryButtonLabel != null && onSecondaryClick != null) {
                    OutlinedButton(
                        onClick = onSecondaryClick,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag(secondaryButtonTag ?: "${primaryButtonTag}_secondary")
                    ) {
                        Text(secondaryButtonLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
