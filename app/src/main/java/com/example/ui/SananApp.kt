package com.example.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.model.SananNavTab
import com.example.ui.components.ContactConfirmationDialog
import com.example.ui.components.PlatformCapabilitiesDialog
import com.example.ui.components.SananTopStatusBar
import com.example.ui.screens.ControlsScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.PrivacyScreen
import com.example.ui.theme.DeepCyanContainer
import com.example.ui.theme.DeepSpaceSurface
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.ObsidianVoid

@Composable
fun SananApp(viewModel: SananViewModel) {
    var currentTab by remember { mutableStateOf(SananNavTab.VOICE) }
    var showCapabilitiesDialog by remember { mutableStateOf(false) }

    val phase by viewModel.phase.collectAsStateWithLifecycle()
    val rmsLevel by viewModel.rmsLevel.collectAsStateWithLifecycle()
    val partialTranscript by viewModel.partialTranscript.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val auditLog by viewModel.auditLog.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val status by viewModel.systemStatus.collectAsStateWithLifecycle()
    val apps by viewModel.launchableApps.collectAsStateWithLifecycle()
    val notifications by viewModel.notifications.collectAsStateWithLifecycle()
    val contacts by viewModel.contactResults.collectAsStateWithLifecycle()
    val pendingConfirmation by viewModel.pendingConfirmation.collectAsStateWithLifecycle()
    val transientNotice by viewModel.transientNotice.collectAsStateWithLifecycle()
    val lastForegroundPkg by viewModel.lastForegroundPackage.collectAsStateWithLifecycle()
    val geminiState by viewModel.geminiState.collectAsStateWithLifecycle()
    val continuousConversation by viewModel.continuousConversation.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    // Refresh permissions/services status whenever user returns from Settings
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshSystemStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Back navigation from secondary tabs returns to VOICE hub
    BackHandler(enabled = currentTab != SananNavTab.VOICE) {
        currentTab = SananNavTab.VOICE
    }

    // Runtime permission launchers
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshSystemStatus()
        if (granted) viewModel.toggleListening()
    }

    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshSystemStatus()
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshSystemStatus()
    }

    LaunchedEffect(transientNotice) {
        transientNotice?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearNotice()
        }
    }

    val handleMicAction: () -> Unit = {
        if (!status.micPermissionGranted) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            viewModel.toggleListening()
        }
    }

    val handleRequestNotifPermission: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val tabs = SananNavTab.entries

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(ObsidianVoid, DeepSpaceSurface, ObsidianVoid)
                )
            )
    ) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = {
                SnackbarHost(hostState = snackbarHostState) { data ->
                    Snackbar(
                        snackbarData = data,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                }
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = DeepSpaceSurface.copy(alpha = 0.96f),
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        tabs.forEach { tab ->
                            val selected = currentTab == tab
                            val (selectedIcon, unselectedIcon) = when (tab) {
                                SananNavTab.VOICE -> Icons.Rounded.GraphicEq to Icons.Outlined.GraphicEq
                                SananNavTab.CONTROLS -> Icons.Rounded.Tune to Icons.Outlined.Tune
                                SananNavTab.PRIVACY -> Icons.Rounded.Shield to Icons.Outlined.Shield
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) selectedIcon else unselectedIcon,
                                        contentDescription = tab.labelAr
                                    )
                                },
                                label = { Text(tab.labelAr, style = MaterialTheme.typography.labelMedium) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = LuminousCyan,
                                    selectedTextColor = LuminousCyan,
                                    indicatorColor = DeepCyanContainer
                                ),
                                modifier = Modifier.testTag("nav_tab_${tab.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = DeepSpaceSurface.copy(alpha = 0.96f),
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        tabs.forEach { tab ->
                            val selected = currentTab == tab
                            val icon = when (tab) {
                                SananNavTab.VOICE -> if (selected) Icons.Rounded.GraphicEq else Icons.Outlined.GraphicEq
                                SananNavTab.CONTROLS -> if (selected) Icons.Rounded.Tune else Icons.Outlined.Tune
                                SananNavTab.PRIVACY -> if (selected) Icons.Rounded.Shield else Icons.Outlined.Shield
                            }
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = { Icon(icon, contentDescription = tab.labelAr) },
                                label = { Text(tab.labelAr) }
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    SananTopStatusBar(
                        phase = phase,
                        micEnabled = prefs.micEnabled,
                        offlineOnlyMode = prefs.offlineOnlyMode,
                        isOnline = status.isOnline,
                        onMicPillClick = { currentTab = SananNavTab.PRIVACY },
                        onInfoClick = { showCapabilitiesDialog = true }
                    )

                    when (currentTab) {
                        SananNavTab.VOICE -> HomeScreen(
                            phase = phase,
                            rmsLevel = rmsLevel,
                            partialTranscript = partialTranscript,
                            messages = messages,
                            micEnabled = prefs.micEnabled,
                            geminiState = geminiState,
                            continuousConversation = continuousConversation,
                            onOrbClick = handleMicAction,
                            onWakeWordTest = viewModel::simulateWakeWordTest,
                            onTestGemini = viewModel::testGeminiConnection,
                            onToggleContinuous = viewModel::toggleContinuousConversation,
                            onSendText = viewModel::submitUserText,
                            onStopSpeaking = viewModel::stopSpeaking,
                            modifier = Modifier.weight(1f)
                        )

                        SananNavTab.CONTROLS -> ControlsScreen(
                            status = status,
                            apps = apps,
                            notifications = notifications,
                            contacts = contacts,
                            notes = notes,
                            lastForegroundPackage = lastForegroundPkg,
                            onToggleFlashlight = viewModel::toggleFlashlight,
                            onAdjustVolume = viewModel::adjustVolume,
                            onSetBrightness = viewModel::setBrightness,
                            onSetRingerMode = viewModel::setRingerMode,
                            onOpenWifiPanel = viewModel::openWifiPanel,
                            onOpenBluetooth = viewModel::openBluetoothSettings,
                            onSetQuickAlarm = viewModel::setQuickAlarm,
                            onLaunchApp = viewModel::launchApp,
                            onRequestContactsPermission = {
                                contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                            },
                            onSearchContacts = viewModel::searchContacts,
                            onRequestContactAction = viewModel::requestContactAction,
                            onReadNotifications = viewModel::readNotificationsAloud,
                            onClearNotifications = viewModel::clearNotificationsMemory,
                            onOpenNotifListenerSettings = viewModel::openNotificationListenerSettings,
                            onOpenAccessibilitySettings = viewModel::openAccessibilitySettings,
                            onReadScreen = viewModel::readScreenWithAccessibility,
                            onAccessibilityBack = viewModel::performAccessibilityBack,
                            onAccessibilityHome = viewModel::performAccessibilityHome,
                            onLockScreen = viewModel::lockScreenNow,
                            onTakeScreenshot = viewModel::takeScreenshotNow,
                            onAddNote = viewModel::addNote,
                            onToggleNote = viewModel::toggleNoteDone,
                            onDeleteNote = viewModel::deleteNote,
                            modifier = Modifier.weight(1f)
                        )

                        SananNavTab.PRIVACY -> PrivacyScreen(
                            prefs = prefs,
                            status = status,
                            auditLog = auditLog,
                            onToggleOfflineOnly = viewModel::setOfflineOnlyMode,
                            onToggleMic = viewModel::setMicEnabled,
                            onToggleWakeWord = viewModel::setWakeWordEnabled,
                            onOpenOverlaySettings = viewModel::openOverlaySettings,
                            onToggleFgs = viewModel::toggleForegroundService,
                            onToggleTts = viewModel::setTtsEnabled,
                            onPitchChange = viewModel::setTtsPitch,
                            onRateChange = viewModel::setTtsRate,
                            onTestVoice = viewModel::testSyrianVoice,
                            onRequestMicPermission = {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            },
                            onRequestNotifPermission = handleRequestNotifPermission,
                            onRequestContactsPermission = {
                                contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                            },
                            onRequestIgnoreBatteryOpt = viewModel::requestIgnoreBatteryOpt,
                            onOpenWriteSettings = viewModel::openWriteSettings,
                            onOpenDndSettings = viewModel::openDndPolicySettings,
                            onOpenVoiceInputSettings = viewModel::openVoiceInputSettings,
                            onOpenNotifListenerSettings = viewModel::openNotificationListenerSettings,
                            onOpenAccessibilitySettings = viewModel::openAccessibilitySettings,
                            onShowCapabilities = { showCapabilitiesDialog = true },
                            onClearAllData = viewModel::clearAllData,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }

    pendingConfirmation?.let { pending ->
        ContactConfirmationDialog(
            pending = pending,
            onConfirm = viewModel::confirmPendingAction,
            onCancel = viewModel::cancelPendingAction
        )
    }

    if (showCapabilitiesDialog) {
        PlatformCapabilitiesDialog(onDismiss = { showCapabilitiesDialog = false })
    }
}
