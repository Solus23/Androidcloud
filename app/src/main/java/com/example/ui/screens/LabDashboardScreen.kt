package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhonelinkSetup
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.DeviceTelemetry
import com.example.core.PairingState
import com.example.core.PermissionSnapshot
import com.example.data.local.AuditEntity
import com.example.data.local.NexusSettings
import com.example.engine.ExecutionLiveState
import com.example.ui.components.NeuButtonTone
import com.example.ui.components.NeumorphicButton
import com.example.ui.components.NeumorphicCard
import com.example.ui.components.NeumorphicIconButton
import com.example.ui.components.NeumorphicProgressBar
import com.example.ui.components.NeumorphicWell
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.NexusTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LabDashboardScreen(
    telemetry: DeviceTelemetry,
    permissions: PermissionSnapshot,
    settings: NexusSettings,
    deviceId: String,
    executionLive: ExecutionLiveState,
    pendingApprovalsCount: Int,
    recentAudits: List<AuditEntity>,
    isBusy: Boolean,
    onSyncNow: () -> Unit,
    onEmergencyStop: () -> Unit,
    onNavigateToSessions: () -> Unit,
    onNavigateToSystem: () -> Unit,
    onToggleTheme: (Boolean) -> Unit
) {
    val colors = NexusTheme.colors

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Top Brand Bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "NEXUS DEVICELAB",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.accentPrimary
                    )
                    Text(
                        text = telemetry.deviceName,
                        style = MaterialTheme.typography.displaySmall,
                        color = colors.inkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NeumorphicIconButton(
                        icon = if (colors.isDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                        contentDescription = "Toggle soft light or dark theme",
                        onClick = { onToggleTheme(!colors.isDark) },
                        testTag = "theme_toggle_button"
                    )
                    NeumorphicIconButton(
                        icon = Icons.Rounded.Refresh,
                        contentDescription = "Refresh telemetry and permissions",
                        onClick = onSyncNow,
                        testTag = "refresh_lab_button"
                    )
                }
            }
        }

        // Tactile Hero Device Node Card
        item {
            NeumorphicCard(
                contentPadding = PaddingValues(0.dp),
                testTag = "lab_hero_card"
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(148.dp)
                        .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_nexus_lab_banner_1797675756250),
                        contentDescription = "NEXUS DeviceLab node visualization",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(if (colors.isDark) 0.35f else 0.92f)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        colors.base.copy(alpha = if (colors.isDark) 0.92f else 0.78f)
                                    )
                                )
                            )
                    )
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val (pairLabel, pairTone, pairIcon) = when (settings.pairingState) {
                            PairingState.PAIRED -> Triple("PAIRED", NeuButtonTone.SUCCESS, Icons.Rounded.CloudDone)
                            PairingState.PAIRING -> Triple("PAIRING…", NeuButtonTone.WARNING, Icons.Rounded.Sync)
                            PairingState.AUTH_ERROR -> Triple("AUTH ERROR", NeuButtonTone.DANGER, Icons.Rounded.CloudOff)
                            PairingState.UNPAIRED -> Triple("UNPAIRED", NeuButtonTone.NEUTRAL, Icons.Rounded.CloudOff)
                        }
                        StatusPill(label = pairLabel, tone = pairTone, icon = pairIcon)
                        StatusPill(
                            label = if (telemetry.isNetworkConnected) telemetry.networkTransport.uppercase() else "NO NET",
                            tone = if (telemetry.isNetworkConnected) NeuButtonTone.PRIMARY else NeuButtonTone.WARNING,
                            icon = if (telemetry.isNetworkConnected) Icons.Rounded.Wifi else Icons.Rounded.WifiOff
                        )
                    }
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(16.dp)
                    ) {
                        Text(
                            text = "${telemetry.model} · Android ${telemetry.androidVersion} (API ${telemetry.sdkInt})",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.inkPrimary
                        )
                        Text(
                            text = "ID: $deviceId · ABIs: ${telemetry.supportedAbis.joinToString(", ").ifBlank { "unknown" }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Bottom Action Strip inside Hero Card
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        TelemetryWellMini(
                            icon = if (telemetry.isCharging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd,
                            label = "Battery",
                            value = if (telemetry.batteryPercent >= 0) "${telemetry.batteryPercent}%" else "N/A",
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryWellMini(
                            icon = Icons.Rounded.Memory,
                            label = "Free RAM",
                            value = "${telemetry.ramAvailableMb} MB",
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryWellMini(
                            icon = Icons.Rounded.Shield,
                            label = "Pending",
                            value = "$pendingApprovalsCount",
                            highlight = pendingApprovalsCount > 0,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        if (settings.pairingState == PairingState.PAIRED) {
                            NeumorphicButton(
                                text = if (isBusy) "Syncing…" else "Sync Now",
                                icon = Icons.Rounded.Sync,
                                tone = NeuButtonTone.PRIMARY,
                                enabled = !isBusy,
                                onClick = onSyncNow,
                                modifier = Modifier.weight(1f),
                                testTag = "sync_now_button"
                            )
                        } else {
                            NeumorphicButton(
                                text = "Pair Backend",
                                icon = Icons.Rounded.PhonelinkSetup,
                                tone = NeuButtonTone.PRIMARY,
                                onClick = onNavigateToSystem,
                                modifier = Modifier.weight(1f),
                                testTag = "pair_backend_cta"
                            )
                        }
                        NeumorphicButton(
                            text = "STOP",
                            icon = Icons.Rounded.StopCircle,
                            tone = NeuButtonTone.DANGER,
                            onClick = onEmergencyStop,
                            modifier = Modifier.weight(0.85f),
                            testTag = "emergency_stop_button"
                        )
                    }

                    val syncText = if (settings.lastSyncTimestamp > 0L) {
                        "Last sync: ${formatTime(settings.lastSyncTimestamp)} · ${settings.backendBaseUrl}"
                    } else {
                        "No cloud sync recorded yet (honest local-only state)"
                    }
                    Text(
                        text = syncText,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Live Active Execution Banner
        item {
            AnimatedVisibility(visible = executionLive.isRunning) {
                NeumorphicCard(testTag = "active_execution_card") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            StatusPill(label = "RUNNING TEST", tone = NeuButtonTone.SUCCESS)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = executionLive.currentPackage.orEmpty(),
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.inkPrimary
                            )
                            Text(
                                text = executionLive.currentActionLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkSecondary
                            )
                        }
                        Text(
                            text = "${executionLive.currentStepIndex}/${executionLive.totalSteps}",
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.accentPrimary
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    NeumorphicProgressBar(
                        progress = executionLive.progress,
                        color = colors.accentSuccess
                    )
                }
            }
        }

        // Pending Approval Prompt
        if (pendingApprovalsCount > 0) {
            item {
                NeumorphicCard(
                    onClick = onNavigateToSessions,
                    testTag = "pending_approvals_banner"
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(colors.badgeWarningBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Shield, contentDescription = null, tint = colors.accentWarning)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "$pendingApprovalsCount Session(s) Awaiting Approval",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.inkPrimary
                            )
                            Text(
                                text = "Tap to inspect APK hash, permissions, and approve or reject",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkSecondary
                            )
                        }
                    }
                }
            }
        }

        // Live Permission Readiness Grid
        item {
            SectionHeader(
                title = "Device Capabilities",
                subtitle = "Real-time Android system readiness"
            )
            Spacer(Modifier.height(10.dp))
            NeumorphicCard(onClick = onNavigateToSystem, testTag = "capabilities_card") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        CapabilityChip(
                            icon = Icons.Rounded.AccessibilityNew,
                            title = "Accessibility",
                            granted = permissions.accessibilityEnabled,
                            modifier = Modifier.weight(1f)
                        )
                        CapabilityChip(
                            icon = Icons.Rounded.CastConnected,
                            title = "Screen Capture",
                            granted = permissions.mediaProjectionActive,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        CapabilityChip(
                            icon = Icons.Rounded.InstallMobile,
                            title = "APK Installer",
                            granted = permissions.canRequestPackageInstalls,
                            modifier = Modifier.weight(1f)
                        )
                        CapabilityChip(
                            icon = Icons.Rounded.NotificationsActive,
                            title = "Notifications",
                            granted = permissions.notificationsGranted,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Recent Activity Audit Feed
        item {
            SectionHeader(
                title = "Recent Activity",
                subtitle = "Authenticated device & session events"
            )
        }

        if (recentAudits.isEmpty()) {
            item {
                NeumorphicWell(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "No activity recorded yet. Pair with a NEXUS REST backend or import a local APK in the APKs tab to begin real-device testing.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.inkSecondary
                    )
                }
            }
        } else {
            items(recentAudits.take(10), key = { it.id }) { event ->
                NeumorphicCard(
                    cornerRadius = 16.dp,
                    offset = 3.dp,
                    blurRadius = 8.dp,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = event.eventType.replace("_", " "),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.accentPrimary
                            )
                            Text(
                                text = event.summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkPrimary
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = formatTime(event.timestamp),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inkMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryWellMini(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    highlight: Boolean = false
) {
    val colors = NexusTheme.colors
    NeumorphicWell(
        modifier = modifier,
        cornerRadius = 14.dp,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (highlight) colors.accentWarning else colors.accentPrimary,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = if (highlight) colors.accentWarning else colors.inkPrimary,
            maxLines = 1
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.inkMuted,
            maxLines = 1
        )
    }
}

@Composable
private fun CapabilityChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    granted: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = NexusTheme.colors
    NeumorphicWell(
        modifier = modifier,
        cornerRadius = 14.dp,
        contentPadding = PaddingValues(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (granted) colors.accentSuccess else colors.inkMuted,
                modifier = Modifier.size(18.dp)
            )
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (granted) "Ready" else "Needs setup",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (granted) colors.accentSuccess else colors.accentWarning
                )
            }
        }
    }
}

internal fun formatTime(epochMs: Long): String {
    val sdf = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    return sdf.format(Date(epochMs))
}
