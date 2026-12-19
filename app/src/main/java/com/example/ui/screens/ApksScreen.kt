package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Launch
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.ApkEntity
import com.example.ui.components.NeuButtonTone
import com.example.ui.components.NeumorphicButton
import com.example.ui.components.NeumorphicCard
import com.example.ui.components.NeumorphicIconButton
import com.example.ui.components.NeumorphicProgressBar
import com.example.ui.components.NeumorphicTextField
import com.example.ui.components.NeumorphicWell
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.NexusTheme

@Composable
fun ApksScreen(
    apks: List<ApkEntity>,
    downloadProgress: Float?,
    isBusy: Boolean,
    onPickLocalApk: () -> Unit,
    onDownloadRemoteApk: (url: String, displayName: String, expectedSha256: String?) -> Unit,
    onInstallApk: (ApkEntity) -> Unit,
    onLaunchPackage: (String) -> Unit,
    onUninstallPackage: (String) -> Unit,
    onDeleteApk: (ApkEntity) -> Unit,
    onCreateSessionForApk: (ApkEntity) -> Unit
) {
    val colors = NexusTheme.colors
    var showDownloadDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "APK Manager",
                subtitle = "SHA-256 verification, ABI check & system installer"
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                NeumorphicButton(
                    text = "Import APK",
                    icon = Icons.Rounded.FolderOpen,
                    tone = NeuButtonTone.PRIMARY,
                    enabled = !isBusy,
                    onClick = onPickLocalApk,
                    modifier = Modifier.weight(1f),
                    testTag = "import_local_apk_button"
                )
                NeumorphicButton(
                    text = "Fetch HTTPS",
                    icon = Icons.Rounded.CloudDownload,
                    tone = NeuButtonTone.NEUTRAL,
                    enabled = !isBusy,
                    onClick = { showDownloadDialog = true },
                    modifier = Modifier.weight(1f),
                    testTag = "fetch_remote_apk_button"
                )
            }
        }

        if (downloadProgress != null) {
            item {
                NeumorphicCard {
                    Text("Downloading APK… ${(downloadProgress * 100).toInt()}%", style = MaterialTheme.typography.labelLarge, color = colors.accentPrimary)
                    Spacer(Modifier.height(8.dp))
                    NeumorphicProgressBar(progress = downloadProgress)
                }
            }
        }

        item {
            NeumorphicWell(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconFallbackNote()
                    Text(
                        text = "Integrity notice: A verified SHA-256 digest confirms the file matches an expected hash — it does NOT guarantee an APK is safe. Always review permissions and confirm inside Android's system installer.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary
                    )
                }
            }
        }

        if (apks.isEmpty()) {
            item {
                NeumorphicCard {
                    Text("No APKs received yet", style = MaterialTheme.typography.titleMedium, color = colors.inkPrimary)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Import an .apk file from your Galaxy A14 via Android's zero-permission picker or fetch one from an authenticated HTTPS URL to inspect its SHA-256 hash, signing certificate, and ABI compatibility.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary
                    )
                }
            }
        } else {
            items(apks, key = { it.apkId }) { apk ->
                NeumorphicCard(testTag = "apk_card_${apk.apkId}") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = apk.packageName,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.inkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${apk.displayName} · v${apk.versionName} (${apk.versionCode})",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkSecondary
                            )
                        }
                        NeumorphicIconButton(
                            icon = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete stored APK artifact",
                            onClick = { onDeleteApk(apk) },
                            tint = colors.accentDanger
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusPill(
                            label = if (apk.hashVerified) "SHA-256 OK" else "HASH MISMATCH",
                            tone = if (apk.hashVerified) NeuButtonTone.SUCCESS else NeuButtonTone.DANGER,
                            icon = if (apk.hashVerified) Icons.Rounded.Verified else Icons.Rounded.Warning
                        )
                        StatusPill(
                            label = if (apk.abiCompatible) "ABI OK" else "ABI RISK",
                            tone = if (apk.abiCompatible) NeuButtonTone.PRIMARY else NeuButtonTone.WARNING
                        )
                        StatusPill(label = apk.source, tone = NeuButtonTone.NEUTRAL)
                    }

                    Spacer(Modifier.height(10.dp))
                    NeumorphicWell(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "SHA-256: ${apk.sha256.take(32)}…",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inkPrimary
                        )
                        Text(
                            text = "Signer: ${apk.signerSha256}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inkSecondary
                        )
                        Text(
                            text = "Size: ${formatBytes(apk.sizeBytes)} · Status: ${apk.installState}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inkMuted
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        NeumorphicButton(
                            text = "Install",
                            icon = Icons.Rounded.InstallMobile,
                            tone = if (apk.hashVerified) NeuButtonTone.PRIMARY else NeuButtonTone.WARNING,
                            onClick = { onInstallApk(apk) },
                            modifier = Modifier.weight(1f),
                            testTag = "install_apk_${apk.apkId}"
                        )
                        NeumorphicButton(
                            text = "Launch",
                            icon = Icons.Rounded.Launch,
                            tone = NeuButtonTone.SUCCESS,
                            onClick = { onLaunchPackage(apk.packageName) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        NeumorphicButton(
                            text = "Create Test Session",
                            tone = NeuButtonTone.NEUTRAL,
                            onClick = { onCreateSessionForApk(apk) },
                            modifier = Modifier.weight(1f)
                        )
                        NeumorphicButton(
                            text = "Uninstall",
                            tone = NeuButtonTone.DANGER,
                            onClick = { onUninstallPackage(apk.packageName) }
                        )
                    }
                }
            }
        }
    }

    if (showDownloadDialog) {
        var url by remember { mutableStateOf("") }
        var name by remember { mutableStateOf("agent-build.apk") }
        var expectedHash by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showDownloadDialog = false },
            title = { Text("Fetch APK over HTTPS") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    NeumorphicTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = "HTTPS Download URL",
                        placeholder = "https://.../app-debug.apk",
                        monospace = true
                    )
                    NeumorphicTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = "Display Label"
                    )
                    NeumorphicTextField(
                        value = expectedHash,
                        onValueChange = { expectedHash = it },
                        label = "Expected SHA-256 (optional)",
                        placeholder = "64 hex characters",
                        monospace = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDownloadDialog = false
                        onDownloadRemoteApk(url, name, expectedHash.ifBlank { null })
                    }
                ) { Text("Download") }
            },
            dismissButton = {
                TextButton(onClick = { showDownloadDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun IconFallbackNote() {
    androidx.compose.material3.Icon(
        imageVector = Icons.Rounded.Security,
        contentDescription = null,
        tint = NexusTheme.colors.accentWarning
    )
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format("%.2f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "${bytes / 1024L} KB"
    else -> "$bytes B"
}
