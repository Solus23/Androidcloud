package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.StopCircle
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.SessionState
import com.example.core.TestPlanParser
import com.example.data.local.ApkEntity
import com.example.data.local.SessionEntity
import com.example.data.local.StepResultEntity
import com.example.engine.ExecutionLiveState
import com.example.ui.NexusViewModel
import com.example.ui.components.NeuButtonTone
import com.example.ui.components.NeumorphicButton
import com.example.ui.components.NeumorphicCard
import com.example.ui.components.NeumorphicIconButton
import com.example.ui.components.NeumorphicProgressBar
import com.example.ui.components.NeumorphicSegmentedTabs
import com.example.ui.components.NeumorphicTextField
import com.example.ui.components.NeumorphicWell
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.NexusTheme

@Composable
fun SessionsScreen(
    sessions: List<SessionEntity>,
    apks: List<ApkEntity>,
    selectedSessionId: String?,
    executionLive: ExecutionLiveState,
    viewModel: NexusViewModel
) {
    val selectedSession = sessions.firstOrNull { it.sessionId == selectedSessionId }
    if (selectedSession != null) {
        val steps by viewModel.observeStepResults(selectedSession.sessionId)
            .collectAsStateWithLifecycle(initialValue = emptyList())
        BackHandler { viewModel.selectSession(null) }
        SessionDetailView(
            session = selectedSession,
            steps = steps,
            executionLive = executionLive,
            onBack = { viewModel.selectSession(null) },
            onApprove = { viewModel.approveOrRejectSession(selectedSession.sessionId, true) },
            onReject = { viewModel.approveOrRejectSession(selectedSession.sessionId, false) },
            onStart = { viewModel.startApprovedSession(selectedSession) },
            onStop = { viewModel.cancelSession(selectedSession.sessionId) }
        )
        return
    }

    val colors = NexusTheme.colors
    var filterIndex by remember { mutableIntStateOf(0) }
    var showCreateDialog by remember { mutableStateOf(false) }

    val filtered = remember(sessions, filterIndex) {
        when (filterIndex) {
            1 -> sessions.filter { it.state == SessionState.PENDING_APPROVAL.name }
            2 -> sessions.filter {
                runCatching { SessionState.valueOf(it.state).isActive }.getOrDefault(false)
            }
            3 -> sessions.filter {
                runCatching { SessionState.valueOf(it.state).isTerminal }.getOrDefault(false)
            }
            else -> sessions
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Test Sessions",
                subtitle = "Human-approved execution queue",
                trailing = {
                    NeumorphicButton(
                        text = "New Plan",
                        icon = Icons.Rounded.Add,
                        tone = NeuButtonTone.PRIMARY,
                        onClick = { showCreateDialog = true },
                        testTag = "create_session_button"
                    )
                }
            )
        }

        item {
            NeumorphicSegmentedTabs(
                options = listOf("All", "Pending", "Active", "History"),
                selectedIndex = filterIndex,
                onSelect = { filterIndex = it },
                testTagPrefix = "session_filter"
            )
        }

        if (filtered.isEmpty()) {
            item {
                NeumorphicCard {
                    Text(
                        text = "No sessions in this view",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.inkPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Incoming AI-agent test requests appear here as PENDING_APPROVAL. You can also tap 'New Plan' to run a real smoke and Accessibility audit on any installed target package.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary
                    )
                }
            }
        } else {
            items(filtered, key = { it.sessionId }) { session ->
                val stateEnum = runCatching { SessionState.valueOf(session.state) }.getOrDefault(SessionState.CREATED)
                NeumorphicCard(
                    onClick = { viewModel.selectSession(session.sessionId) },
                    testTag = "session_card_${session.sessionId}"
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(label = stateEnum.name, tone = stateTone(stateEnum))
                        Text(
                            text = session.agentProvider,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inkMuted
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = session.packageName,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.inkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${session.agentDisplayName} · v${session.apkVersion}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = session.testObjectives,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateLocalSessionDialog(
            apks = apks,
            onDismiss = { showCreateDialog = false },
            onCreate = { apk, pkg, obj, json ->
                showCreateDialog = false
                viewModel.createLocalTestSession(apk, pkg, obj, json)
            }
        )
    }
}

@Composable
private fun SessionDetailView(
    session: SessionEntity,
    steps: List<StepResultEntity>,
    executionLive: ExecutionLiveState,
    onBack: () -> Unit,
    onApprove: () -> Unit,
    onReject: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    val colors = NexusTheme.colors
    val stateEnum = runCatching { SessionState.valueOf(session.state) }.getOrDefault(SessionState.CREATED)
    val isThisRunning = executionLive.isRunning && executionLive.activeSessionId == session.sessionId

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NeumorphicIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back to sessions",
                    onClick = onBack,
                    testTag = "session_back_button"
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Session ${session.sessionId}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.accentPrimary
                    )
                    Text(
                        text = session.packageName,
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.inkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                StatusPill(label = stateEnum.name, tone = stateTone(stateEnum))
            }
        }

        // Security & Scope Metadata
        item {
            NeumorphicCard {
                Text("Approval Scope & Identity", style = MaterialTheme.typography.titleMedium, color = colors.inkPrimary)
                Spacer(Modifier.height(10.dp))
                NeumorphicWell(modifier = Modifier.fillMaxWidth()) {
                    MetaRow("Agent", "${session.agentDisplayName} (${session.agentProvider})")
                    MetaRow("APK", "${session.apkName} · v${session.apkVersion}")
                    MetaRow("SHA-256", session.apkSha256.take(24) + if (session.apkSha256.length > 24) "…" else "")
                    MetaRow("Operations", session.requestedOperations)
                    MetaRow("Permissions", session.requiredPermissions)
                    MetaRow("Data Scope", session.dataCollectionScope)
                    MetaRow("Bounds", "Max ${session.maxDurationSec}s · ${session.maxActionCount} actions")
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Objectives: ${session.testObjectives}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkSecondary
                )
                Spacer(Modifier.height(14.dp))

                when (stateEnum) {
                    SessionState.PENDING_APPROVAL -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            NeumorphicButton(
                                text = "Approve",
                                icon = Icons.Rounded.CheckCircle,
                                tone = NeuButtonTone.SUCCESS,
                                onClick = onApprove,
                                modifier = Modifier.weight(1f),
                                testTag = "approve_session_button"
                            )
                            NeumorphicButton(
                                text = "Reject",
                                icon = Icons.Rounded.Cancel,
                                tone = NeuButtonTone.DANGER,
                                onClick = onReject,
                                modifier = Modifier.weight(1f),
                                testTag = "reject_session_button"
                            )
                        }
                    }
                    SessionState.APPROVED, SessionState.QUEUED, SessionState.READY -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            NeumorphicButton(
                                text = "Run Approved Plan",
                                icon = Icons.Rounded.PlayArrow,
                                tone = NeuButtonTone.PRIMARY,
                                onClick = onStart,
                                enabled = !executionLive.isRunning,
                                modifier = Modifier.weight(1f),
                                testTag = "run_session_button"
                            )
                            NeumorphicButton(
                                text = "Cancel",
                                icon = Icons.Rounded.StopCircle,
                                tone = NeuButtonTone.NEUTRAL,
                                onClick = onStop,
                                testTag = "cancel_session_button"
                            )
                        }
                    }
                    SessionState.RUNNING -> {
                        if (isThisRunning) {
                            NeumorphicProgressBar(progress = executionLive.progress, color = colors.accentSuccess)
                            Spacer(Modifier.height(8.dp))
                            Text(executionLive.currentActionLabel, style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary)
                            Spacer(Modifier.height(10.dp))
                        }
                        NeumorphicButton(
                            text = "STOP EXECUTION",
                            icon = Icons.Rounded.StopCircle,
                            tone = NeuButtonTone.DANGER,
                            onClick = onStop,
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "stop_running_session_button"
                        )
                    }
                    else -> {
                        Text(
                            text = "Session is in terminal state (${stateEnum.name}). Check Reports tab for full JSON artifact.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted
                        )
                    }
                }
            }
        }

        // Step results
        item {
            SectionHeader(title = "Execution Timeline", subtitle = "${steps.size} recorded step(s)")
        }
        if (steps.isEmpty()) {
            item {
                NeumorphicWell(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = session.testPlanJson,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.inkSecondary
                    )
                }
            }
        } else {
            items(steps, key = { it.id }) { step ->
                val tone = when (step.outcome) {
                    "PASSED" -> NeuButtonTone.SUCCESS
                    "FAILED", "TIMEOUT" -> NeuButtonTone.DANGER
                    else -> NeuButtonTone.WARNING
                }
                NeumorphicCard(cornerRadius = 16.dp, offset = 3.dp, blurRadius = 8.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "#${step.stepOrder} ${step.action}",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.inkPrimary
                        )
                        StatusPill(label = step.outcome, tone = tone)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(step.detail, style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary)
                    if (!step.accessibilityAudit.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = step.accessibilityAudit,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.accentPrimary
                        )
                    }
                    Text(
                        text = "${step.durationMs}ms" + if (!step.screenshotPath.isNullOrBlank()) " · screenshot saved" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.inkMuted
                    )
                }
            }
        }
    }
}

@Composable
private fun CreateLocalSessionDialog(
    apks: List<ApkEntity>,
    onDismiss: () -> Unit,
    onCreate: (ApkEntity?, String, String, String?) -> Unit
) {
    val defaultApk = apks.firstOrNull()
    var packageName by remember { mutableStateOf(defaultApk?.packageName ?: "com.example.target") }
    var objectives by remember { mutableStateOf("Launch app, inspect Accessibility tree, scroll, and capture checkpoint.") }
    var planJson by remember { mutableStateOf(TestPlanParser.toJson(TestPlanParser.createStarterPlan(packageName))) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Test Session") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NeumorphicTextField(
                    value = packageName,
                    onValueChange = {
                        packageName = it
                        planJson = TestPlanParser.toJson(TestPlanParser.createStarterPlan(it.trim().ifBlank { "com.example.target" }))
                    },
                    label = "Target Package Name",
                    placeholder = "com.example.app",
                    monospace = true,
                    testTag = "new_session_pkg_input"
                )
                NeumorphicTextField(
                    value = objectives,
                    onValueChange = { objectives = it },
                    label = "Test Objectives",
                    singleLine = false,
                    minLines = 2
                )
                NeumorphicTextField(
                    value = planJson,
                    onValueChange = { planJson = it },
                    label = "Versioned JSON Test Plan",
                    singleLine = false,
                    minLines = 5,
                    maxLines = 8,
                    monospace = true
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onCreate(apks.firstOrNull { it.packageName == packageName.trim() }, packageName, objectives, planJson) }) {
                Text("Queue Pending Approval")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun MetaRow(label: String, value: String) {
    val colors = NexusTheme.colors
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(
            text = "$label:",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = colors.inkMuted,
            modifier = Modifier.width(86.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = colors.inkPrimary,
            modifier = Modifier.weight(1f)
        )
    }
}

private fun stateTone(state: SessionState): NeuButtonTone = when (state) {
    SessionState.APPROVED, SessionState.READY, SessionState.COMPLETED -> NeuButtonTone.SUCCESS
    SessionState.RUNNING, SessionState.QUEUED, SessionState.INSTALLING -> NeuButtonTone.PRIMARY
    SessionState.PENDING_APPROVAL -> NeuButtonTone.WARNING
    SessionState.REJECTED, SessionState.FAILED, SessionState.CANCELLED, SessionState.EXPIRED -> NeuButtonTone.DANGER
    SessionState.CREATED -> NeuButtonTone.NEUTRAL
}
