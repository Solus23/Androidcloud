package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhonelinkSetup
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.core.AutonomyPolicy
import com.example.core.PairingState
import com.example.core.PermissionSnapshot
import com.example.data.local.NexusSettings
import com.example.integrations.AgentIntegrationSpecs
import com.example.ui.components.NeuButtonTone
import com.example.ui.components.NeumorphicButton
import com.example.ui.components.NeumorphicCard
import com.example.ui.components.NeumorphicSegmentedTabs
import com.example.ui.components.NeumorphicTextField
import com.example.ui.components.NeumorphicWell
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.NexusTheme

@Composable
fun SystemScreen(
    settings: NexusSettings,
    permissions: PermissionSnapshot,
    deviceId: String,
    userEmail: String?,
    cloudSyncState: com.example.ui.CloudSyncState,
    credentialFingerprint: String,
    isBusy: Boolean,
    onSyncNow: () -> Unit,
    onSignOut: () -> Unit,
    onPairDevice: (url: String, code: String, name: String) -> Unit,
    onRotateCredentials: () -> Unit,
    onUnpairDevice: () -> Unit,
    onRequestMediaProjection: () -> Unit,
    onStopMediaProjection: () -> Unit,
    onRequestNotifications: () -> Unit,
    onSavePolicy: (AutonomyPolicy) -> Unit,
    onToggleTheme: (Boolean) -> Unit,
    onMessage: (String) -> Unit
) {
    val colors = NexusTheme.colors
    val context = LocalContext.current

    var backendUrl by remember(settings.backendBaseUrl) { mutableStateOf(settings.backendBaseUrl) }
    var deviceLabel by remember(settings.deviceDisplayName) { mutableStateOf(settings.deviceDisplayName.ifBlank { "Galaxy A14 5G" }) }
    var pairingCode by remember { mutableStateOf("") }
    var specTab by remember { mutableIntStateOf(0) }
    var showA11yDisclosure by remember { mutableStateOf(false) }

    // Policy editor state
    var maxDurationSec by remember(settings.policy.maxSessionDurationSec) { mutableIntStateOf(settings.policy.maxSessionDurationSec) }
    var maxActions by remember(settings.policy.maxActionCount) { mutableIntStateOf(settings.policy.maxActionCount) }
    var maxApkMb by remember(settings.policy.maxApkSizeMb) { mutableIntStateOf(settings.policy.maxApkSizeMb) }
    var allowA11yInput by remember(settings.policy.allowAccessibilityInput) { mutableStateOf(settings.policy.allowAccessibilityInput) }
    var allowCapture by remember(settings.policy.allowScreenCapture) { mutableStateOf(settings.policy.allowScreenCapture) }
    var autoCleanup by remember(settings.policy.autoCleanupAfterSession) { mutableStateOf(settings.policy.autoCleanupAfterSession) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            SectionHeader(
                title = "System & Adapters",
                subtitle = "Live Firestore cloud, Keystore REST pairing, permissions & specs"
            )
        }

        // Connected Live Cloud Backend (Firebase Firestore)
        item {
            NeumorphicCard(testTag = "cloud_account_card") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("NEXUS Cloud Backend", style = MaterialTheme.typography.titleMedium, color = colors.inkPrimary)
                    StatusPill(
                        label = when (cloudSyncState) {
                            is com.example.ui.CloudSyncState.Live -> "CONNECTED"
                            is com.example.ui.CloudSyncState.Syncing -> "SYNCING"
                            is com.example.ui.CloudSyncState.Error -> "ERROR"
                        },
                        tone = when (cloudSyncState) {
                            is com.example.ui.CloudSyncState.Live -> NeuButtonTone.SUCCESS
                            is com.example.ui.CloudSyncState.Syncing -> NeuButtonTone.WARNING
                            is com.example.ui.CloudSyncState.Error -> NeuButtonTone.DANGER
                        }
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Account: ${userEmail ?: "Signed in"} · Database: Firebase Firestore (owner-isolated)",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkSecondary
                )
                if (cloudSyncState is com.example.ui.CloudSyncState.Live) {
                    Text(
                        text = "Synced: ${cloudSyncState.devices} device(s) · ${cloudSyncState.sessions} session(s) · ${cloudSyncState.reports} report(s)",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.accentSuccess
                    )
                } else if (cloudSyncState is com.example.ui.CloudSyncState.Error) {
                    Text(
                        text = cloudSyncState.message,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.accentDanger
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    NeumorphicButton(
                        text = if (isBusy) "Syncing…" else "Sync Device",
                        icon = Icons.Rounded.Refresh,
                        tone = NeuButtonTone.PRIMARY,
                        enabled = !isBusy,
                        onClick = onSyncNow,
                        modifier = Modifier.weight(1f)
                    )
                    NeumorphicButton(
                        text = "Sign Out",
                        icon = Icons.Rounded.LinkOff,
                        tone = NeuButtonTone.NEUTRAL,
                        onClick = onSignOut,
                        testTag = "sign_out_button"
                    )
                }
            }
        }

        // Device Pairing & Keystore Auth
        item {
            NeumorphicCard(testTag = "pairing_card") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Backend Pairing (HTTPS)", style = MaterialTheme.typography.titleMedium, color = colors.inkPrimary)
                    StatusPill(
                        label = settings.pairingState.name,
                        tone = when (settings.pairingState) {
                            PairingState.PAIRED -> NeuButtonTone.SUCCESS
                            PairingState.PAIRING -> NeuButtonTone.WARNING
                            PairingState.AUTH_ERROR -> NeuButtonTone.DANGER
                            PairingState.UNPAIRED -> NeuButtonTone.NEUTRAL
                        }
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Device ID: $deviceId · Keystore Token: $credentialFingerprint",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkMuted
                )
                Spacer(Modifier.height(12.dp))
                NeumorphicTextField(
                    value = backendUrl,
                    onValueChange = { backendUrl = it },
                    label = "Backend HTTPS URL",
                    placeholder = "https://nexus-lab.your-subdomain.workers.dev",
                    monospace = true,
                    testTag = "backend_url_input"
                )
                Spacer(Modifier.height(10.dp))
                NeumorphicTextField(
                    value = deviceLabel,
                    onValueChange = { deviceLabel = it },
                    label = "Device Display Label",
                    placeholder = "Galaxy A14 5G"
                )
                Spacer(Modifier.height(10.dp))
                NeumorphicTextField(
                    value = pairingCode,
                    onValueChange = { pairingCode = it },
                    label = "One-Time Pairing Code",
                    placeholder = "Enter backend-issued code",
                    visualTransformation = PasswordVisualTransformation(),
                    monospace = true,
                    testTag = "pairing_code_input"
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    NeumorphicButton(
                        text = if (isBusy) "Pairing…" else "Pair Device",
                        icon = Icons.Rounded.PhonelinkSetup,
                        tone = NeuButtonTone.PRIMARY,
                        enabled = !isBusy,
                        onClick = { onPairDevice(backendUrl, pairingCode, deviceLabel) },
                        modifier = Modifier.weight(1f),
                        testTag = "submit_pair_button"
                    )
                    NeumorphicButton(
                        text = "Rotate",
                        icon = Icons.Rounded.Refresh,
                        onClick = onRotateCredentials
                    )
                }
                if (settings.pairingState == PairingState.PAIRED || settings.pairingState == PairingState.AUTH_ERROR) {
                    Spacer(Modifier.height(8.dp))
                    NeumorphicButton(
                        text = "Unpair & Wipe Keystore Tokens",
                        icon = Icons.Rounded.LinkOff,
                        tone = NeuButtonTone.DANGER,
                        onClick = onUnpairDevice,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "unpair_device_button"
                    )
                }
            }
        }

        // Permissions & Consent Suite
        item {
            NeumorphicCard(testTag = "permissions_card") {
                Text("Real-Device Permissions", style = MaterialTheme.typography.titleMedium, color = colors.inkPrimary)
                Spacer(Modifier.height(10.dp))

                PermissionActionRow(
                    icon = Icons.Rounded.AccessibilityNew,
                    title = "Accessibility Automation",
                    subtitle = if (permissions.accessibilityEnabled) "Enabled (target-scoped only)" else "Disabled — required for UI inspection & gestures",
                    active = permissions.accessibilityEnabled,
                    actionLabel = "Configure",
                    onAction = { showA11yDisclosure = true }
                )
                Spacer(Modifier.height(10.dp))

                PermissionActionRow(
                    icon = Icons.Rounded.CastConnected,
                    title = "MediaProjection Capture",
                    subtitle = if (permissions.mediaProjectionActive) "Active foreground session" else "Inactive — request consent before screenshots",
                    active = permissions.mediaProjectionActive,
                    actionLabel = if (permissions.mediaProjectionActive) "Stop" else "Authorize",
                    onAction = {
                        if (permissions.mediaProjectionActive) onStopMediaProjection() else onRequestMediaProjection()
                    }
                )
                Spacer(Modifier.height(10.dp))

                PermissionActionRow(
                    icon = Icons.Rounded.Security,
                    title = "Install Unknown Apps",
                    subtitle = if (permissions.canRequestPackageInstalls) "Allowed via system confirmation" else "Needed for PackageInstaller flow",
                    active = permissions.canRequestPackageInstalls,
                    actionLabel = "Settings",
                    onAction = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:${context.packageName}")
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            runCatching { context.startActivity(intent) }
                        }
                    }
                )
                Spacer(Modifier.height(10.dp))

                PermissionActionRow(
                    icon = Icons.Rounded.NotificationsActive,
                    title = "Session Notifications",
                    subtitle = if (permissions.notificationsGranted) "Granted (Android 15 progress & Stop)" else "Grant to display Stop control notification",
                    active = permissions.notificationsGranted,
                    actionLabel = "Allow",
                    onAction = onRequestNotifications
                )
            }
        }

        // Autonomy Policy Engine Bounds
        item {
            NeumorphicCard(testTag = "autonomy_policy_card") {
                Text("Autonomy Policy Bounds", style = MaterialTheme.typography.titleMedium, color = colors.inkPrimary)
                Spacer(Modifier.height(8.dp))
                Text("Max Session Duration: ${maxDurationSec}s", style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary)
                Slider(
                    value = maxDurationSec.toFloat(),
                    onValueChange = { maxDurationSec = it.toInt() },
                    valueRange = 30f..900f
                )
                Text("Max Action Count: $maxActions steps", style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary)
                Slider(
                    value = maxActions.toFloat(),
                    onValueChange = { maxActions = it.toInt() },
                    valueRange = 5f..120f
                )
                Text("Max APK Size Limit: $maxApkMb MB", style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary)
                Slider(
                    value = maxApkMb.toFloat(),
                    onValueChange = { maxApkMb = it.toInt() },
                    valueRange = 20f..350f
                )
                PolicyToggleRow("Allow Accessibility text/tap input", allowA11yInput) { allowA11yInput = it }
                PolicyToggleRow("Allow MediaProjection screenshots", allowCapture) { allowCapture = it }
                PolicyToggleRow("Flag auto-cleanup after session", autoCleanup) { autoCleanup = it }
                Spacer(Modifier.height(8.dp))
                NeumorphicButton(
                    text = "Save Policy",
                    icon = Icons.Rounded.Key,
                    tone = NeuButtonTone.PRIMARY,
                    onClick = {
                        onSavePolicy(
                            AutonomyPolicy(
                                maxSessionDurationSec = maxDurationSec,
                                maxActionCount = maxActions,
                                maxApkSizeMb = maxApkMb,
                                allowAccessibilityInput = allowA11yInput,
                                allowScreenCapture = allowCapture,
                                requireInstallConfirmation = true,
                                autoCleanupAfterSession = autoCleanup
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Appearance (Neomorphism Light / Dark)
        item {
            NeumorphicCard {
                PolicyToggleRow("Deep Slate Dark Neomorphism", settings.darkTheme) { onToggleTheme(it) }
            }
        }

        // Universal AI Agent Integrations Hub
        item {
            val activeSpecText = remember(specTab, settings.backendBaseUrl) {
                when (specTab) {
                    0 -> AgentIntegrationSpecs.openApiYaml(settings.backendBaseUrl)
                    1 -> AgentIntegrationSpecs.mcpToolCatalogJson
                    2 -> AgentIntegrationSpecs.geminiFunctionDeclarationsJson
                    else -> AgentIntegrationSpecs.arenaSetupGuide(settings.backendBaseUrl)
                }
            }
            NeumorphicCard(testTag = "integrations_hub_card") {
                SectionHeader(
                    title = "Agent Integrations Hub",
                    subtitle = "Universal specs for Gemini, Arena.ai, Claude & Cursor"
                )
                Spacer(Modifier.height(10.dp))
                NeumorphicSegmentedTabs(
                    options = listOf("OpenAPI", "MCP", "Gemini", "Arena"),
                    selectedIndex = specTab,
                    onSelect = { specTab = it },
                    testTagPrefix = "spec_tab"
                )
                Spacer(Modifier.height(10.dp))
                NeumorphicWell(modifier = Modifier.fillMaxWidth().height(210.dp)) {
                    LazyColumn {
                        item {
                            Text(
                                text = activeSpecText,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.inkPrimary
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                NeumorphicButton(
                    text = "Copy Active Spec",
                    icon = Icons.Rounded.ContentCopy,
                    tone = NeuButtonTone.PRIMARY,
                    onClick = {
                        copyToClipboard(context, "NEXUS Spec", activeSpecText)
                        onMessage("Integration spec copied to clipboard")
                    },
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "copy_spec_button"
                )
            }
        }
    }

    if (showA11yDisclosure) {
        AlertDialog(
            onDismissRequest = { showA11yDisclosure = false },
            title = { Text("Accessibility Access Disclosure") },
            text = {
                Text(
                    "NEXUS DeviceLab uses Android's AccessibilityService strictly during user-approved test sessions to inspect UI controls, verify text, scroll, tap, and enter test input inside the approved target package only.\n\nIt never inspects unrelated apps, reads personal messages, or bypasses protected screens. Emergency Stop halts all automation immediately."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showA11yDisclosure = false
                        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { context.startActivity(intent) }
                    }
                ) { Text("Open Settings") }
            },
            dismissButton = {
                TextButton(onClick = { showA11yDisclosure = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun PermissionActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    active: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    val colors = NexusTheme.colors
    NeumorphicWell(modifier = Modifier.fillMaxWidth(), cornerRadius = 14.dp, contentPadding = PaddingValues(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            androidx.compose.material3.Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (active) colors.accentSuccess else colors.accentWarning
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = colors.inkPrimary)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
            }
            NeumorphicButton(
                text = actionLabel,
                tone = if (active) NeuButtonTone.NEUTRAL else NeuButtonTone.PRIMARY,
                onClick = onAction
            )
        }
    }
}

@Composable
private fun PolicyToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = NexusTheme.colors.inkPrimary, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
