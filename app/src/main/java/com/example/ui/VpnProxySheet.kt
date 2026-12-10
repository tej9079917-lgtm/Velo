package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.browser.VpnConnectionStatus
import com.example.browser.VpnProtocol
import com.example.browser.VpnServerEndpoint
import com.example.browser.VpnUiState
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ShieldEmerald
import com.example.ui.theme.WarningAmber
import java.util.Locale

private val BUFFER_PRESETS_MIN = listOf(0, 1, 3, 5, 10, 15, 30)

private data class CountryServerGroup(
    val countryCode: String,
    val countryName: String,
    val servers: List<VpnServerEndpoint>
)

@Composable
fun VpnProxySheet(
    vpnState: VpnUiState,
    onRefreshDirectory: () -> Unit,
    onConnectCountry: (String) -> Unit,
    onConnectServer: (VpnServerEndpoint) -> Unit,
    onDisconnect: () -> Unit,
    onHopRandomCountry: () -> Unit,
    onSelectRotationBufferMinutes: (Int) -> Unit,
    onAddCustomServer: (
        countryCode: String,
        label: String,
        protocol: VpnProtocol,
        host: String,
        port: Int,
        username: String,
        password: String
    ) -> String?,
    onDeleteCustomServer: (String) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)

    LaunchedEffect(Unit) {
        if (vpnState.directoryServers.isEmpty() && !vpnState.isRefreshingDirectory) {
            onRefreshDirectory()
        }
    }

    var searchQuery by remember { mutableStateOf("") }
    var showCustomForm by remember { mutableStateOf(false) }
    var expandedCountryCode by remember { mutableStateOf<String?>(null) }

    var customCountryCode by remember { mutableStateOf("US") }
    var customLabel by remember { mutableStateOf("") }
    var customProtocol by remember { mutableStateOf(VpnProtocol.HTTPS) }
    var customHost by remember { mutableStateOf("") }
    var customPort by remember { mutableStateOf("8080") }
    var customUsername by remember { mutableStateOf("") }
    var customPassword by remember { mutableStateOf("") }
    var customFormError by remember { mutableStateOf<String?>(null) }

    val countryGroups = remember(vpnState.directoryServers, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.US)
        val filtered = if (q.isEmpty()) {
            vpnState.directoryServers
        } else {
            vpnState.directoryServers.filter { srv ->
                srv.countryName.lowercase(Locale.US).contains(q) ||
                    srv.countryCode.lowercase(Locale.US).contains(q) ||
                    srv.city.lowercase(Locale.US).contains(q) ||
                    srv.host.lowercase(Locale.US).contains(q)
            }
        }
        filtered
            .groupBy { it.countryCode }
            .map { (code, list) ->
                CountryServerGroup(
                    countryCode = code,
                    countryName = list.firstOrNull()?.countryName ?: code,
                    servers = list
                )
            }
            .sortedBy { it.countryName }
    }

    val filteredCustomServers = remember(vpnState.customServers, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.US)
        if (q.isEmpty()) vpnState.customServers
        else vpnState.customServers.filter { srv ->
            srv.countryName.lowercase(Locale.US).contains(q) ||
                srv.countryCode.lowercase(Locale.US).contains(q) ||
                srv.label.lowercase(Locale.US).contains(q) ||
                srv.host.lowercase(Locale.US).contains(q)
        }
    }

    val isConnected = vpnState.status == VpnConnectionStatus.CONNECTED && vpnState.activeServer != null
    val isBusy = vpnState.status == VpnConnectionStatus.PROBING ||
        vpnState.status == VpnConnectionStatus.ROTATING ||
        vpnState.status == VpnConnectionStatus.FETCHING_SERVERS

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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(
                            (if (isConnected) ShieldEmerald else MaterialTheme.colorScheme.primary)
                                .copy(alpha = 0.16f),
                            RoundedCornerShape(12.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Public,
                        contentDescription = null,
                        tint = if (isConnected) ShieldEmerald else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column {
                    Text(
                        text = stringResource(R.string.vpn_sheet_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.vpn_sheet_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onRefreshDirectory,
                    enabled = !vpnState.isRefreshingDirectory,
                    modifier = Modifier.size(48.dp).testTag("vpn_refresh_button")
                ) {
                    if (vpnState.isRefreshingDirectory) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.vpn_refresh_servers_action)
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp).testTag("close_vpn_sheet_button")
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close VPN switcher")
                }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f)
        ) {
            if (!vpnState.isSupportedOnDevice) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = "This device's Android System WebView does not support ProxyController overrides. Update Android System WebView to enable in-browser VPN routing.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }

            // Connection Hero Card
            item {
                val accentColor = when {
                    isConnected -> ShieldEmerald
                    isBusy -> WarningAmber
                    else -> MaterialTheme.colorScheme.primary
                }
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .background(accentColor, CircleShape)
                                )
                                Text(
                                    text = when {
                                        isConnected -> "${vpnState.activeServer.countryName} (${vpnState.activeServer.countryCode})"
                                        vpnState.status == VpnConnectionStatus.ROTATING -> "Rotating Country..."
                                        vpnState.status == VpnConnectionStatus.PROBING -> "Probing Relay..."
                                        vpnState.status == VpnConnectionStatus.FETCHING_SERVERS -> "Loading Live Directory..."
                                        else -> "Direct Connection"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            if (vpnState.activeServer != null) {
                                Surface(
                                    color = accentColor.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    val latencyText = vpnState.activeServer.latencyMs?.let { " • ${it}ms" }.orEmpty()
                                    Text(
                                        text = "${vpnState.activeServer.protocol.label}$latencyText",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = accentColor,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        Text(
                            text = vpnState.statusDetail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (isConnected) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.VerifiedUser,
                                        contentDescription = null,
                                        tint = ShieldEmerald,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = if (!vpnState.verifiedPublicIp.isNullOrBlank()) {
                                            "Exit IP: ${vpnState.verifiedPublicIp} • ${vpnState.verifiedCountry.orEmpty()}"
                                        } else {
                                            "Relay ${vpnState.activeServer.host}:${vpnState.activeServer.port} • Verifying exit IP..."
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        if (!vpnState.errorMessage.isNullOrBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.8f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = vpnState.errorMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    if (isConnected) onDisconnect() else onHopRandomCountry()
                                },
                                enabled = vpnState.isSupportedOnDevice && !isBusy,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isConnected) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("vpn_power_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PowerSettingsNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (isConnected) "Disconnect" else "Quick Connect")
                            }

                            OutlinedButton(
                                onClick = onHopRandomCountry,
                                enabled = vpnState.isSupportedOnDevice && !isBusy &&
                                    (vpnState.directoryServers.isNotEmpty() || vpnState.customServers.isNotEmpty()),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("vpn_hop_now_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Shuffle,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.vpn_hop_now_action), maxLines = 1)
                            }
                        }
                    }
                }
            }

            // Location Rotation Buffer Card
            item {
                val mins = vpnState.rotationBufferMinutes
                val remSec = vpnState.rotationRemainingSec
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                            RoundedCornerShape(18.dp)
                        )
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Timer,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column {
                                    Text(
                                        text = stringResource(R.string.vpn_buffer_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = stringResource(R.string.vpn_buffer_subtitle),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (isConnected && mins > 0 && remSec > 0) {
                                Surface(
                                    color = ShieldEmerald.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(
                                        text = "%02d:%02d".format(remSec / 60, remSec % 60),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = ShieldEmerald,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        if (isConnected && mins > 0) {
                            val totalSec = (mins * 60).coerceAtLeast(1)
                            val progress = (remSec.toFloat() / totalSec.toFloat()).coerceIn(0f, 1f)
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp),
                                color = ShieldEmerald
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            BUFFER_PRESETS_MIN.forEach { preset ->
                                FilterChip(
                                    selected = mins == preset,
                                    onClick = { onSelectRotationBufferMinutes(preset) },
                                    label = {
                                        Text(if (preset == 0) "Off" else "${preset}m")
                                    },
                                    modifier = Modifier.testTag("vpn_buffer_chip_$preset")
                                )
                            }
                        }
                    }
                }
            }

            // Collapsible Add Custom Country Server Form
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                            RoundedCornerShape(18.dp)
                        )
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showCustomForm = !showCustomForm }
                                .padding(vertical = 4.dp)
                                .testTag("vpn_toggle_custom_form_button"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = stringResource(R.string.vpn_add_custom_action),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Icon(
                                imageVector = if (showCustomForm) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (showCustomForm) "Collapse form" else "Expand form",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        AnimatedVisibility(visible = showCustomForm) {
                            Column(
                                modifier = Modifier.padding(top = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = customCountryCode,
                                        onValueChange = { customCountryCode = it.uppercase(Locale.US).take(2) },
                                        label = { Text("ISO (e.g. DE)") },
                                        singleLine = true,
                                        modifier = Modifier
                                            .weight(0.38f)
                                            .testTag("vpn_custom_country_input")
                                    )
                                    OutlinedTextField(
                                        value = customLabel,
                                        onValueChange = { customLabel = it.take(60) },
                                        label = { Text("Label (optional)") },
                                        singleLine = true,
                                        modifier = Modifier
                                            .weight(0.62f)
                                            .testTag("vpn_custom_label_input")
                                    )
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    VpnProtocol.entries.forEach { proto ->
                                        FilterChip(
                                            selected = customProtocol == proto,
                                            onClick = { customProtocol = proto },
                                            label = { Text(proto.label) },
                                            modifier = Modifier.testTag("vpn_custom_proto_${proto.scheme}")
                                        )
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = customHost,
                                        onValueChange = { customHost = it.trim() },
                                        label = { Text("Proxy Host / IP") },
                                        singleLine = true,
                                        modifier = Modifier
                                            .weight(0.68f)
                                            .testTag("vpn_custom_host_input")
                                    )
                                    OutlinedTextField(
                                        value = customPort,
                                        onValueChange = { customPort = it.filter { c -> c.isDigit() }.take(5) },
                                        label = { Text("Port") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier
                                            .weight(0.32f)
                                            .testTag("vpn_custom_port_input")
                                    )
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = customUsername,
                                        onValueChange = { customUsername = it },
                                        label = { Text("User (opt.)") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = customPassword,
                                        onValueChange = { customPassword = it },
                                        label = { Text("Pass (opt.)") },
                                        singleLine = true,
                                        visualTransformation = PasswordVisualTransformation(),
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                if (!customFormError.isNullOrBlank()) {
                                    Text(
                                        text = customFormError!!,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }

                                Button(
                                    onClick = {
                                        val parsedPort = customPort.toIntOrNull() ?: -1
                                        val err = onAddCustomServer(
                                            customCountryCode,
                                            customLabel,
                                            customProtocol,
                                            customHost,
                                            parsedPort,
                                            customUsername,
                                            customPassword
                                        )
                                        customFormError = err
                                        if (err == null) {
                                            customLabel = ""
                                            customHost = ""
                                            customPort = "8080"
                                            customUsername = ""
                                            customPassword = ""
                                            showCustomForm = false
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("vpn_save_custom_button")
                                ) {
                                    Text("Save Custom Country Server")
                                }
                            }
                        }
                    }
                }
            }

            // Search Field
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search countries, codes (DE, JP, US), or hosts...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vpn_country_search_input")
                )
            }

            // Custom Servers Section
            if (filteredCustomServers.isNotEmpty()) {
                item {
                    Text(
                        text = "Custom Country Servers (${filteredCustomServers.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                items(filteredCustomServers, key = { it.id }) { srv ->
                    val isActive = vpnState.activeServer?.id == srv.id
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                if (isActive) ShieldEmerald else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                                RoundedCornerShape(14.dp)
                            )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = srv.countryCode,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = srv.label.ifBlank { srv.countryName },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${srv.protocol.label} • ${srv.host}:${srv.port}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = { if (isActive) onDisconnect() else onConnectServer(srv) },
                                enabled = vpnState.isSupportedOnDevice && !isBusy,
                                modifier = Modifier.height(40.dp)
                            ) {
                                Text(if (isActive) "Active" else "Connect")
                            }
                            IconButton(
                                onClick = { onDeleteCustomServer(srv.id) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Delete custom server",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }

            // Live Public Directory Header
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Live Country Servers (${countryGroups.size} countries)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${vpnState.directoryServers.size} relays",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (countryGroups.isEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (vpnState.isRefreshingDirectory) {
                                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = "Fetching live country servers...",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            } else {
                                Text(
                                    text = if (searchQuery.isNotBlank()) "No countries match \"$searchQuery\"."
                                    else "No live servers loaded yet.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedButton(onClick = onRefreshDirectory) {
                                    Text(stringResource(R.string.vpn_refresh_servers_action))
                                }
                            }
                        }
                    }
                }
            } else {
                items(countryGroups, key = { it.countryCode }) { group ->
                    val isCountryActive = vpnState.activeServer?.countryCode.equals(group.countryCode, ignoreCase = true)
                    val isExpanded = expandedCountryCode == group.countryCode
                    val fastestMs = group.servers.mapNotNull { it.latencyMs }.minOrNull()

                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                if (isCountryActive) ShieldEmerald else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                                RoundedCornerShape(14.dp)
                            )
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    color = (if (isCountryActive) ShieldEmerald else MaterialTheme.colorScheme.primary)
                                        .copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = group.countryCode,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            color = if (isCountryActive) ShieldEmerald else MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }

                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable {
                                            expandedCountryCode = if (isExpanded) null else group.countryCode
                                        }
                                ) {
                                    Text(
                                        text = group.countryName,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val msText = fastestMs?.let { " • ~${it}ms" }.orEmpty()
                                    Text(
                                        text = "${group.servers.size} live relay(s)$msText",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                IconButton(
                                    onClick = {
                                        expandedCountryCode = if (isExpanded) null else group.countryCode
                                    },
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = "Show servers for ${group.countryName}"
                                    )
                                }

                                Button(
                                    onClick = {
                                        if (isCountryActive) onDisconnect() else onConnectCountry(group.countryCode)
                                    },
                                    enabled = vpnState.isSupportedOnDevice && !isBusy,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isCountryActive) ShieldEmerald else MaterialTheme.colorScheme.primary
                                    ),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .height(40.dp)
                                        .testTag("vpn_connect_country_${group.countryCode}")
                                ) {
                                    Text(if (isCountryActive) "Connected" else "Connect")
                                }
                            }

                            AnimatedVisibility(visible = isExpanded) {
                                Column(
                                    modifier = Modifier.padding(top = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    group.servers.forEach { srv ->
                                        val srvActive = vpnState.activeServer?.id == srv.id
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(
                                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                                    RoundedCornerShape(10.dp)
                                                )
                                                .clickable(enabled = vpnState.isSupportedOnDevice && !isBusy) {
                                                    onConnectServer(srv)
                                                }
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "${srv.host}:${srv.port}",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    color = if (srvActive) ShieldEmerald else MaterialTheme.colorScheme.onSurface
                                                )
                                                val cityText = srv.city.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
                                                Text(
                                                    text = "${srv.protocol.label}$cityText",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Text(
                                                text = srv.latencyMs?.let { "${it}ms" } ?: "Tap",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                color = if (srvActive) ShieldEmerald else MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
