package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.local.DiagnosticEntity
import com.example.data.local.ReportEntity
import com.example.ui.components.NeuButtonTone
import com.example.ui.components.NeumorphicButton
import com.example.ui.components.NeumorphicCard
import com.example.ui.components.NeumorphicSegmentedTabs
import com.example.ui.components.NeumorphicWell
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.NexusTheme
import org.json.JSONObject
import java.io.File

@Composable
fun ReportsScreen(
    reports: List<ReportEntity>,
    diagnostics: List<DiagnosticEntity>,
    isBusy: Boolean,
    onExportJson: (ReportEntity) -> Unit,
    onUploadReport: (ReportEntity) -> Unit,
    onMessage: (String) -> Unit
) {
    val colors = NexusTheme.colors
    val context = LocalContext.current
    var tabIndex by remember { mutableIntStateOf(0) }
    var viewingReport by remember { mutableStateOf<ReportEntity?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Reports & Evidence",
                subtitle = "Structured JSON v1.0 artifacts & device diagnostics"
            )
            Spacer(Modifier.height(10.dp))
            NeumorphicSegmentedTabs(
                options = listOf("Reports (${reports.size})", "Diagnostics (${diagnostics.size})"),
                selectedIndex = tabIndex,
                onSelect = { tabIndex = it },
                testTagPrefix = "reports_tab"
            )
        }

        if (tabIndex == 0) {
            if (reports.isEmpty()) {
                item {
                    NeumorphicCard {
                        Text("No test reports yet", style = MaterialTheme.typography.titleMedium, color = colors.inkPrimary)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Approve and execute a test plan in the Sessions tab to generate a real JSON v1.0 report with step outcomes, accessibility audits, screenshots, and honest platform limitations.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkSecondary
                        )
                    }
                }
            } else {
                items(reports, key = { it.reportId }) { report ->
                    val screenshotPaths = remember(report.reportJson) {
                        runCatching {
                            val arr = JSONObject(report.reportJson).optJSONArray("screenshots")
                            buildList {
                                if (arr != null) {
                                    for (i in 0 until arr.length()) add(arr.getString(i))
                                }
                            }
                        }.getOrDefault(emptyList())
                    }

                    NeumorphicCard(testTag = "report_card_${report.reportId}") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = report.packageName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.inkPrimary
                                )
                                Text(
                                    text = "${report.reportId} · ${formatTime(report.generatedAt)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.inkMuted
                                )
                            }
                            StatusPill(
                                label = report.status.uppercase(),
                                tone = when {
                                    report.failedSteps > 0 -> NeuButtonTone.WARNING
                                    report.status == "cancelled" -> NeuButtonTone.DANGER
                                    else -> NeuButtonTone.SUCCESS
                                }
                            )
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            ReportCountWell("Passed", report.passedSteps, colors.accentSuccess, Modifier.weight(1f))
                            ReportCountWell("Failed", report.failedSteps, colors.accentDanger, Modifier.weight(1f))
                            ReportCountWell("Skipped", report.skippedSteps, colors.accentWarning, Modifier.weight(1f))
                            ReportCountWell("Shots", report.screenshotCount, colors.accentPrimary, Modifier.weight(1f))
                        }

                        if (screenshotPaths.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                screenshotPaths.forEach { path ->
                                    val file = File(path)
                                    if (file.exists()) {
                                        AsyncImage(
                                            model = file,
                                            contentDescription = "Captured test screenshot",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(width = 76.dp, height = 136.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            NeumorphicButton(
                                text = "View JSON",
                                icon = Icons.Rounded.Visibility,
                                onClick = { viewingReport = report },
                                modifier = Modifier.weight(1f)
                            )
                            NeumorphicButton(
                                text = "Export",
                                icon = Icons.Rounded.Download,
                                tone = NeuButtonTone.PRIMARY,
                                onClick = { onExportJson(report) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            NeumorphicButton(
                                text = "Copy",
                                icon = Icons.Rounded.ContentCopy,
                                onClick = {
                                    copyToClipboard(context, "NEXUS Report ${report.reportId}", report.reportJson)
                                    onMessage("Report JSON copied")
                                },
                                modifier = Modifier.weight(1f)
                            )
                            NeumorphicButton(
                                text = if (report.uploadedToBackend) "Uploaded" else "Upload",
                                icon = Icons.Rounded.CloudUpload,
                                tone = if (report.uploadedToBackend) NeuButtonTone.SUCCESS else NeuButtonTone.NEUTRAL,
                                enabled = !isBusy,
                                onClick = { onUploadReport(report) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        } else {
            item {
                NeumorphicWell(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Android limitation: Normal apps cannot read system-wide logcat or private data from unrelated packages. Only permitted telemetry, install/launch results, visual heuristics, and accessibility audits appear below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary
                    )
                }
            }
            if (diagnostics.isEmpty()) {
                item {
                    NeumorphicCard {
                        Text("No diagnostic warnings logged", style = MaterialTheme.typography.bodyMedium, color = colors.inkSecondary)
                    }
                }
            } else {
                items(diagnostics, key = { it.id }) { diag ->
                    NeumorphicCard(cornerRadius = 16.dp, offset = 3.dp, blurRadius = 8.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StatusPill(
                                label = diag.category,
                                tone = when (diag.severity) {
                                    "ERROR" -> NeuButtonTone.DANGER
                                    "WARNING" -> NeuButtonTone.WARNING
                                    else -> NeuButtonTone.PRIMARY
                                }
                            )
                            Text(formatTime(diag.recordedAt), style = MaterialTheme.typography.labelSmall, color = colors.inkMuted)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(diag.message, style = MaterialTheme.typography.bodySmall, color = colors.inkPrimary)
                    }
                }
            }
        }
    }

    viewingReport?.let { report ->
        AlertDialog(
            onDismissRequest = { viewingReport = null },
            title = { Text("JSON Report · ${report.reportId}") },
            text = {
                NeumorphicWell(modifier = Modifier.fillMaxWidth().height(340.dp)) {
                    LazyColumn {
                        item {
                            Text(
                                text = report.reportJson,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.inkPrimary
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        copyToClipboard(context, report.reportId, report.reportJson)
                        onMessage("Copied JSON report")
                    }
                ) { Text("Copy") }
            },
            dismissButton = {
                TextButton(onClick = { viewingReport = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun ReportCountWell(
    label: String,
    count: Int,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    NeumorphicWell(modifier = modifier, cornerRadius = 12.dp, contentPadding = PaddingValues(8.dp)) {
        Text(
            text = "$count",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = accent
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = NexusTheme.colors.inkMuted
        )
    }
}

internal fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}
