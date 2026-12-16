package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GppBad
import androidx.compose.material.icons.filled.GppGood
import androidx.compose.material.icons.filled.GppMaybe
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.browser.VaultCredential
import com.example.crypto.PasswordAuditFinding
import com.example.crypto.PasswordStrengthTier
import com.example.crypto.VaultSecurityAuditReport
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ShieldEmerald
import com.example.ui.theme.WarningAmber

enum class AuditFilterCategory(val label: String) {
    ALL_ISSUES("All Issues"),
    COMPROMISED("Compromised"),
    REUSED("Reused"),
    WEAK("Weak"),
    STRONG("Strong")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PasswordSecurityAuditSection(
    report: VaultSecurityAuditReport,
    isExpanded: Boolean,
    isCheckingHibp: Boolean,
    hibpStatusMessage: String?,
    onToggleExpanded: () -> Unit,
    onRunHibpCheck: () -> Unit,
    onFixCredential: (VaultCredential) -> Unit
) {
    var selectedFilter by remember { mutableStateOf(AuditFilterCategory.ALL_ISSUES) }

    val scoreColor = when {
        report.totalCount == 0 -> MaterialTheme.colorScheme.primary
        report.overallScore >= 80 && report.compromisedCount == 0 -> ShieldEmerald
        report.overallScore >= 55 && report.compromisedCount == 0 -> WarningAmber
        else -> MaterialTheme.colorScheme.error
    }

    val filteredFindings = remember(report, selectedFilter) {
        when (selectedFilter) {
            AuditFilterCategory.ALL_ISSUES -> report.findings.filter { it.hasIssue }
            AuditFilterCategory.COMPROMISED -> report.findings.filter { it.isCompromised }
            AuditFilterCategory.REUSED -> report.findings.filter { it.isReused }
            AuditFilterCategory.WEAK -> report.findings.filter { it.isWeak }
            AuditFilterCategory.STRONG -> report.findings.filter { it.tier == PasswordStrengthTier.STRONG && !it.hasIssue }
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
                if (report.compromisedCount > 0) MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                else if (isExpanded) scoreColor.copy(alpha = 0.65f)
                else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                RoundedCornerShape(16.dp)
            )
            .testTag("vault_security_audit_card")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Collapsible Summary Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpanded)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .testTag("vault_security_audit_header"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(scoreColor.copy(alpha = 0.14f))
                            .border(1.5.dp, scoreColor.copy(alpha = 0.65f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (report.totalCount == 0) "--" else "${report.overallScore}",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = scoreColor
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.vault_security_audit_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Surface(
                                color = scoreColor.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(99.dp)
                            ) {
                                Text(
                                    text = report.ratingLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scoreColor,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = when {
                                report.totalCount == 0 -> "Add logins to run password health & breach checks"
                                report.issueCount == 0 -> "All ${report.totalCount} logins are strong and unique"
                                else -> buildString {
                                    val parts = mutableListOf<String>()
                                    if (report.compromisedCount > 0) parts += "${report.compromisedCount} compromised"
                                    if (report.reusedCount > 0) parts += "${report.reusedCount} reused"
                                    if (report.weakCount > 0) parts += "${report.weakCount} weak"
                                    append(parts.joinToString(" • "))
                                }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Icon(
                    imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (isExpanded) "Collapse security audit" else "Expand security audit",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (report.totalCount == 0) {
                        Text(
                            text = "Save at least one credential to audit strength scores, detect reused passwords, and check breach exposure.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        // Top Health Ring + Strength Score Breakdown
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            VaultHealthGaugeRing(
                                score = report.overallScore,
                                accentColor = scoreColor,
                                modifier = Modifier.size(76.dp)
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Strength Score Breakdown",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                StrengthBreakdownBar(
                                    strong = report.strongCount,
                                    fair = report.fairCount,
                                    weak = report.weakCount
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    BreakdownLegendItem("Strong", report.strongCount, ShieldEmerald)
                                    BreakdownLegendItem("Fair", report.fairCount, WarningAmber)
                                    BreakdownLegendItem("Weak", report.weakCount, MaterialTheme.colorScheme.error)
                                }
                            }
                        }

                        // Risk Counters Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AuditMetricTile(
                                label = "Compromised",
                                count = report.compromisedCount,
                                tint = if (report.compromisedCount > 0) MaterialTheme.colorScheme.error else ShieldEmerald,
                                icon = if (report.compromisedCount > 0) Icons.Default.GppBad else Icons.Default.GppGood,
                                modifier = Modifier.weight(1f)
                            )
                            AuditMetricTile(
                                label = "Reused",
                                count = report.reusedCount,
                                tint = if (report.reusedCount > 0) WarningAmber else ShieldEmerald,
                                icon = if (report.reusedCount > 0) Icons.Default.ContentCopy else Icons.Default.CheckCircle,
                                modifier = Modifier.weight(1f)
                            )
                            AuditMetricTile(
                                label = "Weak",
                                count = report.weakCount,
                                tint = if (report.weakCount > 0) MaterialTheme.colorScheme.error else ShieldEmerald,
                                icon = if (report.weakCount > 0) Icons.Default.Warning else Icons.Default.HealthAndSafety,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // Live HIBP k-Anonymity Breach Check Card
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Live Breach Check (HIBP k-Anonymity)",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = hibpStatusMessage
                                                ?: "Only the first 5 chars of each SHA-1 hash are checked — passwords never leave your phone.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    OutlinedButton(
                                        onClick = onRunHibpCheck,
                                        enabled = !isCheckingHibp,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.testTag("vault_audit_hibp_button")
                                    ) {
                                        if (isCheckingHibp) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp
                                            )
                                        } else {
                                            Icon(
                                                Icons.Default.CloudSync,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(if (report.hibpChecked) "Recheck" else "Check")
                                        }
                                    }
                                }
                            }
                        }

                        // Filter Chips
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            AuditFilterCategory.entries.forEach { category ->
                                val count = when (category) {
                                    AuditFilterCategory.ALL_ISSUES -> report.issueCount
                                    AuditFilterCategory.COMPROMISED -> report.compromisedCount
                                    AuditFilterCategory.REUSED -> report.reusedCount
                                    AuditFilterCategory.WEAK -> report.weakCount
                                    AuditFilterCategory.STRONG -> report.findings.count {
                                        it.tier == PasswordStrengthTier.STRONG && !it.hasIssue
                                    }
                                }
                                FilterChip(
                                    selected = selectedFilter == category,
                                    onClick = { selectedFilter = category },
                                    label = { Text("${category.label} ($count)") },
                                    modifier = Modifier.testTag("vault_audit_filter_${category.name.lowercase()}")
                                )
                            }
                        }

                        // Findings List (capped cleanly inline so scroll stays smooth)
                        if (filteredFindings.isEmpty()) {
                            Surface(
                                color = ShieldEmerald.copy(alpha = 0.1f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.Default.GppGood,
                                        contentDescription = null,
                                        tint = ShieldEmerald,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = if (selectedFilter == AuditFilterCategory.STRONG) {
                                            "No strong unique passwords in this view yet."
                                        } else {
                                            "No issues detected in this category."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ShieldEmerald
                                    )
                                }
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                filteredFindings.take(6).forEach { finding ->
                                    AuditFindingRow(
                                        finding = finding,
                                        onFix = { onFixCredential(finding.credential) }
                                    )
                                }
                                if (filteredFindings.size > 6) {
                                    Text(
                                        text = "+ ${filteredFindings.size - 6} more entries in this category",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 4.dp)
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

@Composable
private fun VaultHealthGaugeRing(
    score: Int,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val animatedSweep by animateFloatAsState(
        targetValue = (score.coerceIn(0, 100) / 100f) * 360f,
        animationSpec = tween(durationMillis = 520),
        label = "audit_gauge_sweep"
    )
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val strokePx = 7.dp.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(size.width - strokePx, size.height - strokePx)
            val topLeft = Offset(inset, inset)
            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
            drawArc(
                color = accentColor,
                startAngle = -90f,
                sweepAngle = animatedSweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "$score",
                style = MaterialTheme.typography.titleMedium,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = accentColor
            )
            Text(
                text = "/100",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StrengthBreakdownBar(
    strong: Int,
    fair: Int,
    weak: Int
) {
    val total = (strong + fair + weak).coerceAtLeast(1)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(99.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        if (strong > 0) {
            Box(
                modifier = Modifier
                    .weight(strong.toFloat() / total)
                    .height(8.dp)
                    .background(ShieldEmerald)
            )
        }
        if (fair > 0) {
            Box(
                modifier = Modifier
                    .weight(fair.toFloat() / total)
                    .height(8.dp)
                    .background(WarningAmber)
            )
        }
        if (weak > 0) {
            Box(
                modifier = Modifier
                    .weight(weak.toFloat() / total)
                    .height(8.dp)
                    .background(MaterialTheme.colorScheme.error)
            )
        }
    }
}

@Composable
private fun BreakdownLegendItem(label: String, count: Int, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = "$label $count",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AuditMetricTile(
    label: String,
    count: Int,
    tint: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier
) {
    Surface(
        color = tint.copy(alpha = 0.1f),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.border(1.dp, tint.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "$count",
                style = MaterialTheme.typography.titleSmall,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = tint
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AuditFindingRow(
    finding: PasswordAuditFinding,
    onFix: () -> Unit
) {
    val badgeColor = when {
        finding.isCompromised -> MaterialTheme.colorScheme.error
        finding.isReused -> WarningAmber
        finding.isWeak -> MaterialTheme.colorScheme.error
        finding.tier == PasswordStrengthTier.FAIR -> WarningAmber
        else -> ShieldEmerald
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, badgeColor.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = finding.credential.siteName.ifBlank { finding.credential.siteUrl },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${finding.credential.username} • Score ${finding.strengthScore}/100",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (finding.hasIssue) {
                    Spacer(modifier = Modifier.width(8.dp))
                    FilledTonalButton(
                        onClick = onFix,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("vault_audit_fix_${finding.credential.id}")
                    ) {
                        Icon(
                            Icons.Default.AutoFixHigh,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Fix")
                    }
                }
            }

            if (finding.reasons.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    finding.reasons.forEach { reason ->
                        val pillColor = when {
                            reason.startsWith("Exposed") || reason.startsWith("Common") -> MaterialTheme.colorScheme.error
                            reason.startsWith("Reused") -> WarningAmber
                            else -> MaterialTheme.colorScheme.primary
                        }
                        Surface(
                            color = pillColor.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(99.dp)
                        ) {
                            Text(
                                text = reason,
                                style = MaterialTheme.typography.labelSmall,
                                color = pillColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            if (finding.reusedWithSites.isNotEmpty()) {
                Text(
                    text = "Shared with: ${finding.reusedWithSites.joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = WarningAmber
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CredentialAuditRiskBadges(
    finding: PasswordAuditFinding,
    onQuickFix: () -> Unit
) {
    if (!finding.hasIssue) return
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        FlowRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (finding.isCompromised) {
                InlineRiskChip(
                    label = if ((finding.hibpBreachCount ?: 0) > 0) "Breached" else "Compromised",
                    color = MaterialTheme.colorScheme.error,
                    icon = Icons.Default.GppBad
                )
            }
            if (finding.isReused) {
                InlineRiskChip(
                    label = "Reused ${finding.reuseCount}×",
                    color = WarningAmber,
                    icon = Icons.Default.ContentCopy
                )
            }
            if (finding.isWeak) {
                InlineRiskChip(
                    label = "Weak (${finding.strengthScore})",
                    color = MaterialTheme.colorScheme.error,
                    icon = Icons.Default.GppMaybe
                )
            }
        }
        Spacer(modifier = Modifier.width(6.dp))
        OutlinedButton(
            onClick = onQuickFix,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.testTag("cred_quick_fix_${finding.credential.id}")
        ) {
            Icon(
                Icons.Default.AutoFixHigh,
                contentDescription = null,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text("Fix", style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun InlineRiskChip(
    label: String,
    color: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector
) {
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(99.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = color,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
