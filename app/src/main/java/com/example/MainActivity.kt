package com.example

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.PlayLesson
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.PlayLesson
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.automation.ScreenCaptureService
import com.example.core.SessionState
import com.example.data.local.ReportEntity
import com.example.ui.NexusViewModel
import com.example.ui.auth.signOutGoogle
import com.example.ui.screens.ApksScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.LabDashboardScreen
import com.example.ui.screens.ReportsScreen
import com.example.ui.screens.SessionsScreen
import com.example.ui.screens.SystemScreen
import com.example.ui.theme.NexusDeviceLabTheme
import com.example.ui.theme.NexusTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth

private enum class NexusTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    LAB("Lab", Icons.Rounded.Dashboard, Icons.Outlined.Dashboard, "nav_tab_lab"),
    SESSIONS("Sessions", Icons.Rounded.PlayLesson, Icons.Outlined.PlayLesson, "nav_tab_sessions"),
    APKS("APKs", Icons.Rounded.Android, Icons.Outlined.Android, "nav_tab_apks"),
    REPORTS("Reports", Icons.Rounded.Assessment, Icons.Outlined.Assessment, "nav_tab_reports"),
    SYSTEM("System", Icons.Rounded.Tune, Icons.Outlined.Tune, "nav_tab_system")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NexusAuthGate()
        }
    }
}

@Composable
private fun NexusAuthGate() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    val app = LocalContext.current.applicationContext as NexusApplication
    val settings by app.repository.settings.collectAsStateWithLifecycle(initialValue = com.example.data.local.NexusSettings())

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    NexusDeviceLabTheme(darkTheme = settings.darkTheme) {
        val user = currentUser
        if (user == null) {
            AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
        } else {
            val uid = user.uid
            key(uid) {
                val vm: NexusViewModel = viewModel(
                    key = uid,
                    factory = viewModelFactory {
                        initializer {
                            val nexusApp = checkNotNull(this[APPLICATION_KEY]) as NexusApplication
                            NexusViewModel(
                                app = nexusApp,
                                cloudRepo = nexusApp.cloudRepository,
                                currentUserId = uid
                            )
                        }
                    }
                )
                NexusAppRoot(
                    vm = vm,
                    userEmail = user.email
                )
            }
        }
    }
}

@Composable
private fun NexusAppRoot(
    vm: NexusViewModel,
    userEmail: String?
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val telemetry by vm.telemetry.collectAsStateWithLifecycle()
    val permissions by vm.permissions.collectAsStateWithLifecycle()
    val apks by vm.apks.collectAsStateWithLifecycle()
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val diagnostics by vm.diagnostics.collectAsStateWithLifecycle()
    val reports by vm.reports.collectAsStateWithLifecycle()
    val audits by vm.auditEvents.collectAsStateWithLifecycle()
    val executionLive by vm.executionLive.collectAsStateWithLifecycle()
    val selectedSessionId by vm.selectedSessionId.collectAsStateWithLifecycle()
    val deviceId by vm.deviceId.collectAsStateWithLifecycle()
    val credFingerprint by vm.credentialFingerprint.collectAsStateWithLifecycle()
    val cloudSyncState by vm.cloudSyncState.collectAsStateWithLifecycle()
    val isBusy by vm.isBusy.collectAsStateWithLifecycle()
    val downloadProgress by vm.downloadProgress.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    var currentTab by remember { mutableStateOf(NexusTab.LAB) }
    var pendingExportReport by remember { mutableStateOf<ReportEntity?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                vm.refreshDeviceSnapshot()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        vm.snackbar.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val apkPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) vm.importLocalApk(uri)
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val report = pendingExportReport
        pendingExportReport = null
        if (uri != null && report != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(report.reportJson.toByteArray(Charsets.UTF_8))
                }
                vm.emitMessage("Exported ${report.reportId}.json")
            }.onFailure {
                vm.emitMessage("Export failed: ${it.message}")
            }
        }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        vm.refreshDeviceSnapshot()
        vm.emitMessage(if (granted) "Notifications granted" else "Notification permission denied")
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val startIntent = Intent(context, ScreenCaptureService::class.java).apply {
                action = ScreenCaptureService.ACTION_START_CAPTURE
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, result.data)
            }
            ContextCompat.startForegroundService(context, startIntent)
            vm.emitMessage("MediaProjection screen capture active")
        } else {
            vm.emitMessage("Screen capture consent declined")
        }
    }

    val colors = NexusTheme.colors
    val pendingCount = remember(sessions) {
        sessions.count { it.state == SessionState.PENDING_APPROVAL.name }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.base)
    ) {
        val useRail = maxWidth >= 600.dp

        val contentSlot: @Composable (Modifier) -> Unit = { mod ->
            Box(
                modifier = mod.fillMaxSize(),
                contentAlignment = Alignment.TopCenter
            ) {
                Box(modifier = Modifier.widthIn(max = 680.dp).fillMaxSize()) {
                    when (currentTab) {
                        NexusTab.LAB -> LabDashboardScreen(
                            telemetry = telemetry,
                            permissions = permissions,
                            settings = settings,
                            deviceId = deviceId,
                            cloudSyncState = cloudSyncState,
                            executionLive = executionLive,
                            pendingApprovalsCount = pendingCount,
                            recentAudits = audits,
                            isBusy = isBusy,
                            onSyncNow = { vm.syncNow() },
                            onEmergencyStop = { vm.triggerEmergencyStop() },
                            onNavigateToSessions = { currentTab = NexusTab.SESSIONS },
                            onNavigateToSystem = { currentTab = NexusTab.SYSTEM },
                            onToggleTheme = { vm.toggleDarkTheme(it) }
                        )
                        NexusTab.SESSIONS -> SessionsScreen(
                            sessions = sessions,
                            apks = apks,
                            selectedSessionId = selectedSessionId,
                            executionLive = executionLive,
                            viewModel = vm
                        )
                        NexusTab.APKS -> ApksScreen(
                            apks = apks,
                            downloadProgress = downloadProgress,
                            isBusy = isBusy,
                            onPickLocalApk = {
                                apkPickerLauncher.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
                            },
                            onDownloadRemoteApk = { url, name, sha ->
                                vm.downloadRemoteApk(url, name, sha)
                            },
                            onInstallApk = { vm.installApk(it) },
                            onLaunchPackage = { vm.launchPackage(it) },
                            onUninstallPackage = { vm.uninstallTargetPackage(it) },
                            onDeleteApk = { vm.deleteApkRecord(it) },
                            onCreateSessionForApk = { apk ->
                                vm.createLocalTestSession(
                                    apk = apk,
                                    packageName = apk.packageName,
                                    objectives = "Verify install, launch, Accessibility hierarchy, and screenshot capture.",
                                    customPlanJson = null
                                )
                                currentTab = NexusTab.SESSIONS
                            }
                        )
                        NexusTab.REPORTS -> ReportsScreen(
                            reports = reports,
                            diagnostics = diagnostics,
                            isBusy = isBusy,
                            onExportJson = { report ->
                                pendingExportReport = report
                                exportJsonLauncher.launch("${report.reportId}.json")
                            },
                            onUploadReport = { vm.uploadReport(it) },
                            onMessage = { vm.emitMessage(it) }
                        )
                        NexusTab.SYSTEM -> SystemScreen(
                            settings = settings,
                            permissions = permissions,
                            deviceId = deviceId,
                            userEmail = userEmail,
                            cloudSyncState = cloudSyncState,
                            credentialFingerprint = credFingerprint,
                            isBusy = isBusy,
                            onSyncNow = { vm.syncNow() },
                            onSignOut = {
                                signOutGoogle(credentialManager, scope)
                            },
                            onPairDevice = { url, code, name -> vm.pairDevice(url, code, name) },
                            onRotateCredentials = { vm.rotateCredentials() },
                            onUnpairDevice = { vm.unpairDevice() },
                            onRequestMediaProjection = {
                                val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
                                if (mgr != null) {
                                    mediaProjectionLauncher.launch(mgr.createScreenCaptureIntent())
                                } else {
                                    vm.emitMessage("MediaProjection unavailable on this device")
                                }
                            },
                            onStopMediaProjection = { vm.stopScreenCapture() },
                            onRequestNotifications = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    vm.emitMessage("Notifications enabled by system")
                                }
                            },
                            onSavePolicy = { vm.savePolicy(it) },
                            onToggleTheme = { vm.toggleDarkTheme(it) },
                            onMessage = { vm.emitMessage(it) }
                        )
                    }
                }
            }
        }

        if (useRail) {
            Scaffold(
                containerColor = colors.base,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) }
            ) { innerPadding ->
                Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                    NavigationRail(containerColor = colors.surfaceElevated) {
                        NexusTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = colors.accentPrimary,
                                    selectedTextColor = colors.accentPrimary,
                                    indicatorColor = colors.badgePrimaryBg,
                                    unselectedIconColor = colors.inkMuted,
                                    unselectedTextColor = colors.inkMuted
                                ),
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                    contentSlot(Modifier.weight(1f))
                }
            }
        } else {
            Scaffold(
                containerColor = colors.base,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    NavigationBar(
                        containerColor = colors.surfaceElevated,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        NexusTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = colors.accentPrimary,
                                    selectedTextColor = colors.accentPrimary,
                                    indicatorColor = colors.badgePrimaryBg,
                                    unselectedIconColor = colors.inkMuted,
                                    unselectedTextColor = colors.inkMuted
                                ),
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            ) { innerPadding ->
                contentSlot(Modifier.padding(innerPadding))
            }
        }
    }
}
