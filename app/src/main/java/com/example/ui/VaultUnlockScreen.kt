package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.LockClock
import com.example.R
import com.example.crypto.E2EECryptoEngine
import com.example.data.local.LocalVaultConfigEntity
import com.example.ui.theme.ShieldEmerald
import com.example.ui.theme.WarningAmber
import com.example.viewmodel.VaultLockReason

@Composable
fun VaultUnlockScreen(
    isSetupMode: Boolean,
    vaultConfig: LocalVaultConfigEntity?,
    isBusy: Boolean,
    errorMessage: String?,
    isBiometricEnabled: Boolean = false,
    isBiometricScanning: Boolean = false,
    lockReason: VaultLockReason = VaultLockReason.NONE,
    lockEventId: Int = 0,
    isAppInForeground: Boolean = true,
    onTriggerBiometricUnlock: (() -> Unit)? = null,
    onCreateVault: (String, String) -> Unit,
    onUnlockVault: (String, LocalVaultConfigEntity) -> Unit,
    onClearError: () -> Unit,
    onClose: (() -> Unit)? = null
) {
    if (onClose != null) {
        BackHandler(onBack = onClose)
    }

    var passphrase by remember { mutableStateOf("") }
    var confirmPassphrase by remember { mutableStateOf("") }
    var showPassphrase by remember { mutableStateOf(false) }
    var lastPromptedEventId by remember(vaultConfig?.keyFingerprint) { mutableStateOf(-1) }

    LaunchedEffect(isSetupMode, isBiometricEnabled, vaultConfig?.keyFingerprint, lockEventId, isAppInForeground) {
        if (!isSetupMode &&
            isBiometricEnabled &&
            isAppInForeground &&
            onTriggerBiometricUnlock != null &&
            lastPromptedEventId != lockEventId
        ) {
            lastPromptedEventId = lockEventId
            delay(230L)
            onTriggerBiometricUnlock()
        }
    }

    val (strengthScore, strengthLabel) = remember(passphrase) {
        E2EECryptoEngine.evaluatePassphraseStrength(passphrase)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 500.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Top Row (Back to Browser + Local On-Device Pill)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onClose != null) {
                    TextButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("vault_back_to_browser_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to browser",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Browser")
                    }
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }
                Surface(
                    color = ShieldEmerald.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(99.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.EnhancedEncryption,
                            contentDescription = null,
                            tint = ShieldEmerald,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "ON-DEVICE 3-LAYER E2EE",
                            style = MaterialTheme.typography.labelSmall,
                            color = ShieldEmerald
                        )
                    }
                }
            }

            // Shield Visual
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                        RoundedCornerShape(22.dp)
                    )
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_vault_shield_1795767613279),
                    contentDescription = "End-to-end encryption vault shield",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            if (!isSetupMode && (lockReason == VaultLockReason.INACTIVITY || lockReason == VaultLockReason.BACKGROUND)) {
                Surface(
                    color = WarningAmber.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, WarningAmber.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .testTag("vault_inactivity_reauth_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.LockClock,
                            contentDescription = null,
                            tint = WarningAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (lockReason == VaultLockReason.INACTIVITY) {
                                stringResource(R.string.vault_inactivity_reauth_badge)
                            } else {
                                stringResource(R.string.vault_background_reauth_badge)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = WarningAmber
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (isSetupMode) stringResource(R.string.e2ee_setup_title)
                    else stringResource(R.string.e2ee_unlock_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = if (isSetupMode) stringResource(R.string.e2ee_setup_subtitle)
                    else stringResource(R.string.e2ee_unlock_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!isSetupMode && vaultConfig != null) {
                    Text(
                        text = "LOCAL KEY ID: ${vaultConfig.keyFingerprint}  •  PBKDF2 ${vaultConfig.kdfIterations / 1000}K",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            OutlinedTextField(
                value = passphrase,
                onValueChange = {
                    passphrase = it
                    onClearError()
                },
                label = { Text(stringResource(R.string.passphrase_label)) },
                singleLine = true,
                visualTransformation = if (showPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = if (isSetupMode) ImeAction.Next else ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        if (!isSetupMode && vaultConfig != null) {
                            onUnlockVault(passphrase, vaultConfig)
                        }
                    }
                ),
                trailingIcon = {
                    IconButton(onClick = { showPassphrase = !showPassphrase }) {
                        Icon(
                            imageVector = if (showPassphrase) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (showPassphrase) "Hide passphrase" else "Show passphrase"
                        )
                    }
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vault_passphrase_input")
            )

            if (isSetupMode) {
                FilledTonalButton(
                    onClick = {
                        val generated = E2EECryptoEngine.generatePassphrase(
                            wordCount = 5,
                            separator = "-",
                            capitalize = true,
                            includeNumber = true
                        )
                        passphrase = generated
                        confirmPassphrase = generated
                        showPassphrase = true
                        onClearError()
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("vault_generate_master_passphrase_button")
                ) {
                    Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.generate_memorable_passphrase_action))
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LinearProgressIndicator(
                        progress = { strengthScore / 100f },
                        color = when {
                            strengthScore >= 75 -> ShieldEmerald
                            strengthScore >= 45 -> WarningAmber
                            else -> MaterialTheme.colorScheme.error
                        },
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(99.dp))
                    )
                    Text(
                        text = "Strength: $strengthLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                OutlinedTextField(
                    value = confirmPassphrase,
                    onValueChange = {
                        confirmPassphrase = it
                        onClearError()
                    },
                    label = { Text(stringResource(R.string.confirm_passphrase_label)) },
                    singleLine = true,
                    visualTransformation = if (showPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { onCreateVault(passphrase, confirmPassphrase) }
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vault_confirm_passphrase_input")
                )
            }

            AnimatedVisibility(visible = errorMessage != null) {
                Surface(
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Button(
                onClick = {
                    if (isSetupMode) {
                        onCreateVault(passphrase, confirmPassphrase)
                    } else if (vaultConfig != null) {
                        onUnlockVault(passphrase, vaultConfig)
                    }
                },
                enabled = !isBusy && passphrase.isNotBlank(),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("vault_submit_button")
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Deriving AES-256 Key...")
                } else {
                    Icon(
                        imageVector = if (isSetupMode) Icons.Default.Key else Icons.Default.LockOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isSetupMode) stringResource(R.string.create_vault_action)
                        else stringResource(R.string.unlock_vault_action),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            if (!isSetupMode && isBiometricEnabled && onTriggerBiometricUnlock != null) {
                BiometricFingerprintPulseCard(
                    isScanning = isBiometricScanning || isBusy,
                    hasError = errorMessage != null && !isBiometricScanning,
                    enabled = !isBusy,
                    onClick = {
                        onClearError()
                        onTriggerBiometricUnlock()
                    }
                )
            }
        }
    }
}

@Composable
private fun BiometricFingerprintPulseCard(
    isScanning: Boolean,
    hasError: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val accentColor = when {
        hasError -> MaterialTheme.colorScheme.error
        isScanning -> ShieldEmerald
        else -> MaterialTheme.colorScheme.primary
    }

    val ringDurationMs = if (isScanning) 1450 else 2400
    val sweepDurationMs = if (isScanning) 1050 else 1900

    val infiniteTransition = rememberInfiniteTransition(label = "biometric_sonar_pulse")
    val ring1 by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = ringDurationMs, easing = CubicBezierEasing(0.16f, 0.84f, 0.44f, 1f)),
            repeatMode = RepeatMode.Restart
        ),
        label = "sonar_ring_1"
    )
    val ring2 = (ring1 + 0.333f) % 1f
    val ring3 = (ring1 + 0.666f) % 1f

    val scanSweep by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = sweepDurationMs, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "fingerprint_scan_sweep"
    )

    val coreBreath by infiniteTransition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isScanning) 750 else 1400),
            repeatMode = RepeatMode.Reverse
        ),
        label = "fingerprint_core_breath"
    )

    Surface(
        color = accentColor.copy(alpha = if (isScanning) 0.14f else 0.08f),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .border(
                width = if (isScanning) 1.5.dp else 1.dp,
                color = accentColor.copy(alpha = if (isScanning) 0.72f else 0.4f),
                shape = RoundedCornerShape(20.dp)
            )
            .clickable(enabled = enabled, onClick = onClick)
            .testTag("vault_biometric_unlock_button")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Concentric Radial Sonar Rings + Horizontal Scan-Sweep Medallion
            Box(
                modifier = Modifier.size(76.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val maxRadius = size.minDimension / 2f
                    val innerRadius = maxRadius * 0.52f

                    val ringBaseAlpha = if (isScanning) 0.65f else 0.38f
                    listOf(ring1, ring2, ring3).forEach { progress ->
                        val radius = innerRadius + (maxRadius - innerRadius) * progress
                        val alpha = ((1f - progress) * ringBaseAlpha).coerceIn(0f, 1f)
                        drawCircle(
                            color = accentColor.copy(alpha = alpha),
                            radius = radius,
                            center = center,
                            style = Stroke(width = if (isScanning) 2.2.dp.toPx() else 1.6.dp.toPx())
                        )
                    }

                    // Inner medallion backdrop
                    drawCircle(
                        color = accentColor.copy(alpha = 0.16f * coreBreath),
                        radius = innerRadius,
                        center = center
                    )
                    drawCircle(
                        color = accentColor.copy(alpha = 0.72f),
                        radius = innerRadius,
                        center = center,
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }

                // Fingerprint Icon + Clipped Horizontal Laser Scan Sweep
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Fingerprint,
                        contentDescription = stringResource(R.string.vault_biometric_unlock_action),
                        tint = accentColor,
                        modifier = Modifier.size(30.dp)
                    )
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val beamY = size.height * (0.12f + 0.76f * scanSweep)
                        val glowHalf = size.height * 0.22f
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    accentColor.copy(alpha = if (isScanning) 0.42f else 0.24f),
                                    Color.Transparent
                                ),
                                startY = beamY - glowHalf,
                                endY = beamY + glowHalf
                            )
                        )
                        drawLine(
                            color = accentColor.copy(alpha = if (isScanning) 0.95f else 0.65f),
                            start = Offset(0f, beamY),
                            end = Offset(size.width, beamY),
                            strokeWidth = 2.dp.toPx()
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = if (isScanning) {
                        stringResource(R.string.vault_biometric_scanning_title)
                    } else {
                        stringResource(R.string.vault_biometric_unlock_action)
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = when {
                        isScanning -> stringResource(R.string.vault_biometric_prompt_subtitle)
                        hasError -> stringResource(R.string.vault_biometric_retry_subtitle)
                        else -> stringResource(R.string.vault_biometric_ready_subtitle)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (hasError) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
