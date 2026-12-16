package com.example.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.browser.VaultCredential
import com.example.crypto.BiometricAvailability
import com.example.crypto.E2EECryptoEngine
import com.example.crypto.E2EECryptoEngine.PasswordGeneratorMode
import com.example.crypto.PasswordAuditFinding
import com.example.crypto.PasswordSecurityAuditor
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ShieldEmerald
import com.example.ui.theme.WarningAmber
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PasswordVaultSheet(
    credentials: List<VaultCredential>,
    keyFingerprint: String,
    activePageUrl: String,
    biometricAvailability: BiometricAvailability = BiometricAvailability.Unavailable(""),
    isBiometricEnabled: Boolean = false,
    onToggleBiometricUnlock: (Boolean) -> Unit = {},
    autoLockMinutes: Int = 5,
    autoLockRemainingSec: Int = 0,
    lockOnBackground: Boolean = true,
    onSelectAutoLockMinutes: (Int) -> Unit = {},
    onToggleLockOnBackground: (Boolean) -> Unit = {},
    onVaultUserActivity: () -> Unit = {},
    onSaveCredential: (id: String?, siteName: String, siteUrl: String, username: String, password: String, notes: String) -> Unit,
    onDeleteCredential: (String) -> Unit,
    onAutofillCredential: (VaultCredential) -> Unit,
    onCopiedNotice: (String) -> Unit,
    onLockVault: () -> Unit = {},
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var searchQuery by remember { mutableStateOf("") }
    var editingCredential by remember { mutableStateOf<VaultCredential?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var prefilledPasswordForEditor by remember { mutableStateOf<String?>(null) }
    var isGeneratorExpanded by remember { mutableStateOf(false) }
    var isAuditExpanded by remember { mutableStateOf(false) }
    var isCheckingHibp by remember { mutableStateOf(false) }
    var hibpBreachCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var hibpStatusMessage by remember { mutableStateOf<String?>(null) }

    val auditReport = remember(credentials, hibpBreachCounts) {
        PasswordSecurityAuditor.analyzeVault(credentials, hibpBreachCounts)
    }
    val findingById = remember(auditReport) {
        auditReport.findings.associateBy { it.credential.id }
    }

    val openFixCredential: (VaultCredential) -> Unit = { cred ->
        onVaultUserActivity()
        val freshStrong = E2EECryptoEngine.generateRandomPasswordResult(
            length = 20,
            includeUppercase = true,
            includeLowercase = true,
            includeDigits = true,
            includeSymbols = true,
            excludeAmbiguous = true
        ).value
        prefilledPasswordForEditor = freshStrong
        editingCredential = cred
        showCreateDialog = false
    }

    val filtered = remember(credentials, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) credentials
        else credentials.filter {
            it.siteName.lowercase().contains(q) ||
                it.siteUrl.lowercase().contains(q) ||
                it.username.lowercase().contains(q)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Local Password Vault",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.EnhancedEncryption,
                            contentDescription = null,
                            tint = ShieldEmerald,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "ON-DEVICE 3-LAYER E2EE • $keyFingerprint",
                            style = MaterialTheme.typography.labelSmall,
                            color = ShieldEmerald,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { isGeneratorExpanded = !isGeneratorExpanded },
                        modifier = Modifier.testTag("toggle_vault_generator_studio_button")
                    ) {
                        Icon(
                            Icons.Default.AutoFixHigh,
                            contentDescription = "Toggle password generator studio",
                            tint = if (isGeneratorExpanded) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onLockVault,
                        modifier = Modifier.testTag("lock_password_vault_button")
                    ) {
                        Icon(
                            Icons.Default.Lock,
                            contentDescription = "Lock password vault",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_vault_button")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close password vault")
                    }
                }
            }

            LazyColumn(
                contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) {
                item(key = "vault_security_audit") {
                    // Password Security Audit Dashboard (Weak / Reused / Compromised + Strength Breakdown)
                    PasswordSecurityAuditSection(
                report = auditReport,
                isExpanded = isAuditExpanded,
                isCheckingHibp = isCheckingHibp,
                hibpStatusMessage = hibpStatusMessage,
                onToggleExpanded = {
                    onVaultUserActivity()
                    isAuditExpanded = !isAuditExpanded
                },
                onRunHibpCheck = {
                    if (isCheckingHibp || credentials.isEmpty()) return@PasswordSecurityAuditSection
                    onVaultUserActivity()
                    isCheckingHibp = true
                    hibpStatusMessage = "Checking 5-char SHA-1 prefixes via HIBP k-anonymity..."
                    scope.launch {
                        val result = PasswordSecurityAuditor.checkHibpBreaches(credentials)
                        isCheckingHibp = false
                        result.onSuccess { counts ->
                            hibpBreachCounts = counts
                            val exposed = counts.values.count { it > 0 }
                            hibpStatusMessage = if (exposed == 0) {
                                "Live HIBP check passed — 0 passwords matched known public breaches."
                            } else {
                                "Live HIBP check found $exposed breached password${if (exposed == 1) "" else "s"} — rotate immediately."
                            }
                            onCopiedNotice(hibpStatusMessage.orEmpty())
                        }.onFailure { err ->
                            hibpStatusMessage = "Live breach check unavailable offline (${err.message ?: "network error"})."
                        }
                    }
                },
                onFixCredential = openFixCredential
                    )
                }

                item(key = "vault_biometric_card") {
                    // Biometric / Device PIN Quick Unlock Card
            val canToggleBiometrics = biometricAvailability is BiometricAvailability.Available || isBiometricEnabled
            val bioSubtitle = when {
                isBiometricEnabled -> stringResource(R.string.vault_biometric_enabled_desc)
                biometricAvailability is BiometricAvailability.Available ->
                    stringResource(R.string.vault_biometric_disabled_desc)
                biometricAvailability is BiometricAvailability.NotEnrolled ->
                    stringResource(R.string.vault_biometric_not_enrolled_desc)
                biometricAvailability is BiometricAvailability.Unavailable ->
                    biometricAvailability.reason.ifBlank { stringResource(R.string.vault_biometric_not_enrolled_desc) }
                else -> stringResource(R.string.vault_biometric_disabled_desc)
            }
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .border(
                        1.dp,
                        if (isBiometricEnabled) ShieldEmerald.copy(alpha = 0.55f)
                        else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                        RoundedCornerShape(16.dp)
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Fingerprint,
                        contentDescription = null,
                        tint = if (isBiometricEnabled) ShieldEmerald else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.vault_biometric_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = bioSubtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = isBiometricEnabled,
                        onCheckedChange = { enabled ->
                            onVaultUserActivity()
                            onToggleBiometricUnlock(enabled)
                        },
                        enabled = canToggleBiometrics,
                        modifier = Modifier.testTag("vault_biometric_toggle_switch")
                    )
                }
            }
                }

                item(key = "vault_autolock_card") {
                    // Password Vault Inactivity & Background Auto-Lock Card
            val autoLockOptions = remember {
                listOf(1 to "1m", 5 to "5m", 15 to "15m", 30 to "30m", 0 to "Off")
            }
            val countdownLabel = remember(autoLockMinutes, autoLockRemainingSec) {
                when {
                    autoLockMinutes <= 0 -> "Inactivity timer off"
                    autoLockRemainingSec > 0 -> {
                        val m = autoLockRemainingSec / 60
                        val s = autoLockRemainingSec % 60
                        "Locks in %02d:%02d".format(m, s)
                    }
                    else -> "Locks after ${autoLockMinutes}m idle"
                }
            }
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                        RoundedCornerShape(16.dp)
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Timer,
                                contentDescription = null,
                                tint = if (autoLockMinutes > 0) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp)
                            )
                            Text(
                                text = stringResource(R.string.vault_autolock_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Surface(
                            color = if (autoLockMinutes > 0) ShieldEmerald.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(99.dp)
                        ) {
                            Text(
                                text = countdownLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = if (autoLockMinutes > 0) ShieldEmerald
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        autoLockOptions.forEach { (mins, label) ->
                            FilterChip(
                                selected = autoLockMinutes == mins,
                                onClick = {
                                    onVaultUserActivity()
                                    onSelectAutoLockMinutes(mins)
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag("vault_autolock_chip_$mins")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.vault_autolock_bg_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = lockOnBackground,
                            onCheckedChange = { enabled ->
                                onVaultUserActivity()
                                onToggleLockOnBackground(enabled)
                            },
                            modifier = Modifier.testTag("vault_lock_on_background_switch")
                        )
                    }
                }
            }
                }

                item(key = "vault_generator_card") {
                    // Collapsible Secure Password & Passphrase Generator Studio Header + Body
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .border(
                        1.dp,
                        if (isGeneratorExpanded) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                        else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                        RoundedCornerShape(16.dp)
                    )
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { isGeneratorExpanded = !isGeneratorExpanded }
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                            .testTag("vault_generator_studio_header"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoFixHigh,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(19.dp)
                            )
                            Column {
                                Text(
                                    text = "Password & Passphrase Generator",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "CSPRNG random passwords & memorable passphrases",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Icon(
                            imageVector = if (isGeneratorExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (isGeneratorExpanded) "Collapse generator" else "Expand generator",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    AnimatedVisibility(visible = isGeneratorExpanded) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
                        ) {
                            PasswordGeneratorStudioPanel(
                                primaryActionLabel = "Save as Login",
                                onCopyGenerated = { generated ->
                                    copyTextSecurely(context, scope, "Generated Password", generated, sensitive = true)
                                    onCopiedNotice("Generated secret copied (auto-clears in 30s).")
                                },
                                onUseGenerated = { generated ->
                                    prefilledPasswordForEditor = generated
                                    editingCredential = null
                                    showCreateDialog = true
                                }
                            )
                        }
                    }
                }
            }
                }

                item(key = "vault_search_bar") {
                    // Search Input
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search encrypted local logins...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .testTag("vault_search_input")
                    )
                }

                // Vault List
                if (filtered.isEmpty()) {
                    item(key = "vault_empty_state") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 32.dp, vertical = 40.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Key,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(44.dp)
                                )
                                Text(
                                    text = if (credentials.isEmpty()) "Your Local Encrypted Vault is Empty"
                                    else "No Matching Logins",
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = "All credentials are encrypted on-device with 3-Layer AES-256-GCM + HKDF + HMAC and never leave your phone.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    items(filtered, key = { it.id }) { cred ->
                        val finding = findingById[cred.id]
                        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
                            CredentialCard(
                                credential = cred,
                                auditFinding = finding,
                                canAutofillOnPage = activePageUrl.startsWith("http"),
                                onCopyUsername = {
                                    copyTextSecurely(context, scope, "Username", cred.username, sensitive = false)
                                    onCopiedNotice("Username copied.")
                                },
                                onCopyPassword = {
                                    copyTextSecurely(context, scope, "Password", cred.password, sensitive = true)
                                    onCopiedNotice("Password copied (auto-clears clipboard in 30s).")
                                },
                                onAutofill = { onAutofillCredential(cred) },
                                onQuickFix = { openFixCredential(cred) },
                                onEdit = {
                                    prefilledPasswordForEditor = null
                                    editingCredential = cred
                                },
                                onDelete = { onDeleteCredential(cred.id) }
                            )
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = {
                prefilledPasswordForEditor = null
                editingCredential = null
                showCreateDialog = true
            },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(20.dp)
                .testTag("add_vault_credential_fab")
        ) {
            Icon(Icons.Default.Add, contentDescription = stringResource(R.string.add_credential_action))
        }
    }

    if (showCreateDialog || editingCredential != null) {
        CredentialEditorDialog(
            existing = editingCredential,
            initialPassword = prefilledPasswordForEditor ?: editingCredential?.password.orEmpty(),
            suggestedUrl = if (editingCredential == null) activePageUrl else editingCredential!!.siteUrl,
            onDismiss = {
                showCreateDialog = false
                editingCredential = null
                prefilledPasswordForEditor = null
            },
            onSave = { siteName, siteUrl, username, password, notes ->
                onSaveCredential(editingCredential?.id, siteName, siteUrl, username, password, notes)
                showCreateDialog = false
                editingCredential = null
                prefilledPasswordForEditor = null
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PasswordGeneratorStudioPanel(
    primaryActionLabel: String,
    onCopyGenerated: ((String) -> Unit)? = null,
    onUseGenerated: (String) -> Unit
) {
    var mode by remember { mutableStateOf(PasswordGeneratorMode.RANDOM_PASSWORD) }

    // Random password options
    var lengthFloat by remember { mutableFloatStateOf(20f) }
    var useUpper by remember { mutableStateOf(true) }
    var useLower by remember { mutableStateOf(true) }
    var useDigits by remember { mutableStateOf(true) }
    var useSymbols by remember { mutableStateOf(true) }
    var excludeAmbiguous by remember { mutableStateOf(true) }

    // Memorable passphrase options
    var wordCountFloat by remember { mutableFloatStateOf(5f) }
    var separator by remember { mutableStateOf("-") }
    var capitalizeWords by remember { mutableStateOf(true) }
    var includeNumber by remember { mutableStateOf(true) }

    var regenerateNonce by remember { mutableIntStateOf(0) }

    val result = remember(
        mode,
        lengthFloat.roundToInt(),
        useUpper,
        useLower,
        useDigits,
        useSymbols,
        excludeAmbiguous,
        wordCountFloat.roundToInt(),
        separator,
        capitalizeWords,
        includeNumber,
        regenerateNonce
    ) {
        when (mode) {
            PasswordGeneratorMode.RANDOM_PASSWORD -> E2EECryptoEngine.generateRandomPasswordResult(
                length = lengthFloat.roundToInt(),
                includeUppercase = useUpper,
                includeLowercase = useLower,
                includeDigits = useDigits,
                includeSymbols = useSymbols,
                excludeAmbiguous = excludeAmbiguous
            )
            PasswordGeneratorMode.MEMORABLE_PASSPHRASE -> E2EECryptoEngine.generatePassphraseResult(
                wordCount = wordCountFloat.roundToInt(),
                separator = separator,
                capitalize = capitalizeWords,
                includeNumber = includeNumber
            )
        }
    }

    val strengthColor = when {
        result.entropyBits >= 75.0 -> ShieldEmerald
        result.entropyBits >= 50.0 -> WarningAmber
        else -> MaterialTheme.colorScheme.error
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        // Mode Switcher
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = mode == PasswordGeneratorMode.RANDOM_PASSWORD,
                onClick = { mode = PasswordGeneratorMode.RANDOM_PASSWORD },
                label = { Text("Random Password") },
                modifier = Modifier.weight(1f).testTag("gen_mode_random_chip")
            )
            FilterChip(
                selected = mode == PasswordGeneratorMode.MEMORABLE_PASSPHRASE,
                onClick = { mode = PasswordGeneratorMode.MEMORABLE_PASSPHRASE },
                label = { Text("Passphrase") },
                modifier = Modifier.weight(1f).testTag("gen_mode_passphrase_chip")
            )
        }

        // Generated Secret Preview Box
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = result.value,
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).testTag("generated_secret_preview")
                )
                IconButton(
                    onClick = { regenerateNonce++ },
                    modifier = Modifier.testTag("regenerate_secret_button")
                ) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = "Regenerate password",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // Entropy Meter Bar
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = result.strengthLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = strengthColor
                )
                Text(
                    text = "${result.entropyBits.roundToInt()} bits entropy",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            LinearProgressIndicator(
                progress = { result.strengthFraction },
                color = strengthColor,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(99.dp))
            )
        }

        if (mode == PasswordGeneratorMode.RANDOM_PASSWORD) {
            // Length Slider
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Length",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${lengthFloat.roundToInt()} chars",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = lengthFloat,
                    onValueChange = { lengthFloat = it },
                    valueRange = 12f..64f,
                    modifier = Modifier.testTag("gen_length_slider")
                )
            }

            // Character Set Chips
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = useUpper,
                    onClick = { useUpper = !useUpper },
                    label = { Text("A–Z") },
                    modifier = Modifier.testTag("gen_chip_upper")
                )
                FilterChip(
                    selected = useLower,
                    onClick = { useLower = !useLower },
                    label = { Text("a–z") },
                    modifier = Modifier.testTag("gen_chip_lower")
                )
                FilterChip(
                    selected = useDigits,
                    onClick = { useDigits = !useDigits },
                    label = { Text("0–9") },
                    modifier = Modifier.testTag("gen_chip_digits")
                )
                FilterChip(
                    selected = useSymbols,
                    onClick = { useSymbols = !useSymbols },
                    label = { Text("!@#\$") },
                    modifier = Modifier.testTag("gen_chip_symbols")
                )
                FilterChip(
                    selected = excludeAmbiguous,
                    onClick = { excludeAmbiguous = !excludeAmbiguous },
                    label = { Text("No 0O1lI") },
                    modifier = Modifier.testTag("gen_chip_ambiguous")
                )
            }
        } else {
            // Word Count Slider
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Word Count",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${wordCountFloat.roundToInt()} words",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = wordCountFloat,
                    onValueChange = { wordCountFloat = it },
                    valueRange = 4f..8f,
                    steps = 3,
                    modifier = Modifier.testTag("gen_word_count_slider")
                )
            }

            // Separator + Style Chips
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("-" to "Dash -", "_" to "Under _", "." to "Dot .", " " to "Space").forEach { (sep, lbl) ->
                    FilterChip(
                        selected = separator == sep,
                        onClick = { separator = sep },
                        label = { Text(lbl) },
                        modifier = Modifier.testTag("gen_sep_${lbl.lowercase().replace(" ", "_")}")
                    )
                }
                FilterChip(
                    selected = capitalizeWords,
                    onClick = { capitalizeWords = !capitalizeWords },
                    label = { Text("Capitalize") },
                    modifier = Modifier.testTag("gen_chip_capitalize")
                )
                FilterChip(
                    selected = includeNumber,
                    onClick = { includeNumber = !includeNumber },
                    label = { Text("+ Number") },
                    modifier = Modifier.testTag("gen_chip_number")
                )
            }
        }

        // Action Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (onCopyGenerated != null) {
                OutlinedButton(
                    onClick = { onCopyGenerated(result.value) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(44.dp).testTag("gen_copy_button")
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Copy (30s)")
                }
            }
            FilledTonalButton(
                onClick = { onUseGenerated(result.value) },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).height(44.dp).testTag("generate_password_button")
            ) {
                Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(primaryActionLabel)
            }
        }
    }
}

@Composable
private fun CredentialCard(
    credential: VaultCredential,
    auditFinding: PasswordAuditFinding?,
    canAutofillOnPage: Boolean,
    onCopyUsername: () -> Unit,
    onCopyPassword: () -> Unit,
    onAutofill: () -> Unit,
    onQuickFix: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var revealPassword by remember { mutableStateOf(false) }

    // Auto re-mask revealed password after 10 seconds to prevent shoulder-surfing
    LaunchedEffect(revealPassword) {
        if (revealPassword) {
            delay(10_000L)
            revealPassword = false
        }
    }

    val cardBorderColor = when {
        auditFinding?.isCompromised == true -> MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
        auditFinding?.isReused == true -> WarningAmber.copy(alpha = 0.5f)
        auditFinding?.isWeak == true -> MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, cardBorderColor, RoundedCornerShape(18.dp))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = credential.siteName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (credential.siteUrl.isNotBlank()) {
                        Text(
                            text = credential.siteUrl.removePrefix("https://").removePrefix("http://"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row {
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit credential", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Delete credential",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (auditFinding != null && auditFinding.hasIssue) {
                CredentialAuditRiskBadges(
                    finding = auditFinding,
                    onQuickFix = onQuickFix
                )
            }

            // Username Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = credential.username,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                IconButton(onClick = onCopyUsername) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy username", modifier = Modifier.size(16.dp))
                }
            }

            // Password Row
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (revealPassword) credential.password else "•".repeat(14),
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    IconButton(onClick = { revealPassword = !revealPassword }) {
                        Icon(
                            imageVector = if (revealPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (revealPassword) "Hide password" else "Reveal password",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    IconButton(onClick = onCopyPassword) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy password", modifier = Modifier.size(16.dp))
                    }
                }
            }

            if (canAutofillOnPage) {
                FilledTonalButton(
                    onClick = onAutofill,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Icon(Icons.Default.Password, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.fill_on_page_action))
                }
            }
        }
    }
}

@Composable
private fun CredentialEditorDialog(
    existing: VaultCredential?,
    initialPassword: String,
    suggestedUrl: String,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String) -> Unit
) {
    var siteName by remember { mutableStateOf(existing?.siteName ?: "") }
    var siteUrl by remember { mutableStateOf(existing?.siteUrl ?: suggestedUrl) }
    var username by remember { mutableStateOf(existing?.username ?: "") }
    var password by remember { mutableStateOf(initialPassword) }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var showGenerator by remember { mutableStateOf(existing == null && initialPassword.isBlank()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add Encrypted Login" else "Edit Encrypted Login") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = siteName,
                    onValueChange = { siteName = it },
                    label = { Text("Site / Service Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("cred_site_name_input")
                )
                OutlinedTextField(
                    value = siteUrl,
                    onValueChange = { siteUrl = it },
                    label = { Text("Website URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("cred_site_url_input")
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Username / Email") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("cred_username_input")
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(
                            onClick = { showGenerator = !showGenerator },
                            modifier = Modifier.testTag("cred_toggle_generator_button")
                        ) {
                            Icon(
                                Icons.Default.AutoFixHigh,
                                contentDescription = "Toggle password generator",
                                tint = if (showGenerator) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("cred_password_input")
                )

                AnimatedVisibility(visible = showGenerator) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                    ) {
                        Box(modifier = Modifier.padding(10.dp)) {
                            PasswordGeneratorStudioPanel(
                                primaryActionLabel = "Use Password",
                                onUseGenerated = { generated ->
                                    password = generated
                                    showGenerator = false
                                }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Encrypted Notes (optional)") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(siteName, siteUrl, username, password, notes) },
                enabled = siteName.isNotBlank() && username.isNotBlank() && password.isNotBlank(),
                modifier = Modifier.testTag("save_credential_confirm")
            ) {
                Text("Encrypt & Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

private fun copyTextSecurely(
    context: Context,
    scope: CoroutineScope,
    label: String,
    value: String,
    sensitive: Boolean
) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    val clip = ClipData.newPlainText(label, value)
    if (sensitive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    clipboard.setPrimaryClip(clip)
    if (sensitive) {
        scope.launch {
            delay(30_000L)
            try {
                val current = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
                if (current == value) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        clipboard.clearPrimaryClip()
                    } else {
                        clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
                    }
                }
            } catch (_: Exception) {
            }
        }
    }
}
