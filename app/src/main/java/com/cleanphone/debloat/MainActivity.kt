package com.cleanphone.debloat

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val s by vm.ui.collectAsState()

            // Dynamically honor the App settings "Keep screen on" toggle
            LaunchedEffect(s.keepScreenOn) {
                if (s.keepScreenOn) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            CleanPhoneTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = Palette.Background) {
                    CleanPhoneRoot(vm, s)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.onAppResume()
    }

    override fun onStop() {
        super.onStop()
        vm.onAppBackground()
    }
}

@Composable
private fun CleanPhoneRoot(vm: MainViewModel, s: UiState) {
    val haptic = LocalHapticFeedback.current
    val tap: () -> Unit = {
        if (s.hapticsEnabled) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    // Intercept system back button inside sub-screens
    BackHandler(enabled = s.step != WizardStep.HOME && s.step != WizardStep.LANDING) {
        tap()
        vm.navigateBack()
    }

    val activeDevice = s.savedDevices.firstOrNull { it.id == s.activeDeviceId } ?: s.savedDevices.firstOrNull()
    val pillName = s.device?.fullName?.takeIf { it.isNotBlank() } ?: activeDevice?.name ?: "Phone"
    val statusLabel = when {
        s.isConnected -> "$pillName · Connected"
        s.pairedHosts.isNotEmpty() || activeDevice != null -> "$pillName · Debugging off"
        else -> "Phone · Offline"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Background)
            .systemBarsPadding()
    ) {
        // Top chrome varies cleanly between Landing, Home, Settings, and inner tool screens
        when (s.step) {
            WizardStep.LANDING -> { /* Full-bleed onboarding layout */ }

            WizardStep.HOME -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    StatusPill(
                        label = statusLabel,
                        connected = s.isConnected,
                        onClick = {
                            tap()
                            vm.goToStep(WizardStep.CONNECT)
                        },
                        modifier = Modifier.align(Alignment.Center)
                    )
                    IconButton(
                        onClick = {
                            tap()
                            vm.openSettings()
                        },
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "App settings",
                            tint = Palette.TextPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            WizardStep.SETTINGS, WizardStep.PROBLEM_REPORT, WizardStep.REVERT, WizardStep.SWITCHED_OFF -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    IconButton(
                        onClick = {
                            tap()
                            vm.navigateBack()
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = Palette.TextPrimary
                        )
                    }
                }
            }

            else -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    IconButton(
                        onClick = {
                            tap()
                            vm.goToStep(WizardStep.HOME)
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Home",
                            tint = Palette.TextPrimary
                        )
                    }
                    Text(
                        text = screenTitle(s.step),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium,
                        color = Palette.TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    StatusPill(
                        label = if (s.isConnected) "Connected" else "Offline",
                        connected = s.isConnected,
                        onClick = {
                            tap()
                            vm.goToStep(WizardStep.CONNECT)
                        }
                    )
                    Spacer(Modifier.width(4.dp))
                    IconButton(
                        onClick = {
                            tap()
                            vm.openSettings()
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "App settings",
                            tint = Palette.TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // Inline reconnect notice when dropped in background on action screens
        if (!s.isConnected && s.step != WizardStep.LANDING && s.step != WizardStep.HOME && s.step != WizardStep.CONNECT && s.step != WizardStep.SETTINGS && s.step != WizardStep.PROBLEM_REPORT && s.step != WizardStep.REVERT) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Palette.WarnBg,
                border = BorderStroke(1.dp, Palette.Warn.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WifiOff,
                        contentDescription = null,
                        tint = Palette.Warn,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "ADB disconnected in background",
                        color = Palette.Warn,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            tap()
                            vm.reconnect()
                        },
                        enabled = !s.busy
                    ) {
                        Text("Reconnect", color = Palette.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }

        // Error banner
        if (s.error != null) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Palette.DangerBg,
                border = BorderStroke(1.dp, Palette.Danger.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = Palette.Danger,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = s.error,
                        color = Palette.TextPrimary,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = vm::clearError) {
                        Text("Dismiss", color = Palette.TextSecondary, fontSize = 12.sp)
                    }
                }
            }
        }

        if (s.busy && s.step != WizardStep.SCAN && s.step != WizardStep.APPLY) {
            LinearProgressIndicator(
                color = Palette.TextPrimary,
                trackColor = Palette.SurfaceRaised,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (s.step) {
                WizardStep.LANDING -> LandingScreen(s, vm, tap)
                WizardStep.HOME -> HomeScreen(s, vm, tap)
                WizardStep.CONNECT -> ConnectScreen(s, vm, tap)
                WizardStep.SCAN -> ScanScreen(s, vm, tap)
                WizardStep.REVIEW -> ReviewScreen(s, vm, tap)
                WizardStep.APPLY -> ApplyScreen(s, vm, tap)
                WizardStep.REPORT -> ReportScreen(s, vm, tap)
                WizardStep.SWITCHED_OFF -> SwitchedOffScreen(s, vm, tap)
                WizardStep.REVERT -> RevertScreen(s, vm, tap)
                WizardStep.SETTINGS -> SettingsScreen(s, vm, tap)
                WizardStep.PROBLEM_REPORT -> ProblemReportScreen(s, vm, tap)
            }
        }
    }

    if (s.showLeftoversWaitingSheet) {
        LeftoversWaitingSheet(s, vm, tap)
    }
}

@Composable
private fun LicenceRow(name: String, detail: String) {
    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(name, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Palette.TextPrimary)
        Text(detail, fontSize = 12.sp, color = Palette.TextMuted)
    }
}

private fun screenTitle(step: WizardStep): String = when (step) {
    WizardStep.LANDING -> "Clean My Phone"
    WizardStep.HOME -> "Clean My Phone"
    WizardStep.CONNECT -> "Connect"
    WizardStep.SCAN -> "Phone scan"
    WizardStep.REVIEW -> "Review apps"
    WizardStep.APPLY -> "Applying changes"
    WizardStep.REPORT -> "Report"
    WizardStep.SWITCHED_OFF -> "Switched off"
    WizardStep.REVERT -> "Restore point"
    WizardStep.SETTINGS -> "App settings"
    WizardStep.PROBLEM_REPORT -> "Report a problem"
}

@Composable
private fun LandingScreen(s: UiState, vm: MainViewModel, tap: () -> Unit) {
    LaunchedEffect(Unit) {
        vm.startDiscovery()
    }
    DisposableEffect(Unit) {
        onDispose { vm.stopDiscovery() }
    }

    val connectCount = s.discovered.count { it.serviceType.contains("connect") }
    val statusText = when {
        connectCount > 0 -> "$connectCount phone${if (connectCount == 1) "" else "s"} found on your Wi-Fi"
        else -> "Looking for phones on your Wi-Fi..."
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "CLEAN YOUR PHONE",
                    fontSize = 11.sp,
                    letterSpacing = 1.6.sp,
                    color = Palette.TextSecondary
                )
            }

            // Preview card matching docs/images/landing.jpg
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Palette.Surface,
                border = BorderStroke(1.dp, Palette.HairlineStrong),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 22.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "GOOD DAY",
                                fontSize = 10.sp,
                                letterSpacing = 1.4.sp,
                                color = Palette.TextMuted
                            )
                            Text(
                                text = "Clean My Phone",
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Light,
                                color = Palette.TextPrimary,
                                letterSpacing = (-0.5).sp
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(top = 6.dp)
                        ) {
                            repeat(3) { i ->
                                Box(
                                    modifier = Modifier
                                        .size(width = if (i == 0) 14.dp else 8.dp, height = 6.dp)
                                        .background(
                                            if (i == 0) Palette.TextSecondary else Palette.TextMuted.copy(alpha = 0.45f),
                                            RoundedCornerShape(50)
                                        )
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        listOf(
                            Icons.Rounded.Call to "Calls",
                            Icons.Rounded.PhotoCamera to "Camera",
                            Icons.Rounded.LocationOn to "Maps",
                            Icons.Rounded.Folder to "Files"
                        ).forEach { (icon, label) ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(1f)
                                        .background(Palette.SurfaceRaised, RoundedCornerShape(14.dp))
                                        .border(1.dp, Palette.HairlineStrong, RoundedCornerShape(14.dp))
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = label,
                                        tint = Palette.TextPrimary.copy(alpha = 0.9f),
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Text(
                                    text = label,
                                    fontSize = 11.sp,
                                    color = Palette.TextSecondary
                                )
                            }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Your phone, tidied up.",
                    fontSize = 32.sp,
                    lineHeight = 36.sp,
                    fontWeight = FontWeight.Medium,
                    color = Palette.TextPrimary,
                    letterSpacing = (-0.6).sp
                )
                Text(
                    text = "Switch off clutter and remove lock-screen ads. Everything can be put back.",
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    color = Palette.TextSecondary
                )
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = Palette.Surface,
                border = BorderStroke(1.dp, Palette.HairlineStrong),
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (connectCount > 0) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(Palette.Good, CircleShape)
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            strokeWidth = 1.6.dp,
                            color = Palette.TextSecondary
                        )
                    }
                    Text(
                        text = statusText,
                        fontSize = 12.sp,
                        color = Palette.TextSecondary,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            PrimaryPillButton(
                text = "Start",
                onClick = {
                    tap()
                    vm.completeLanding(goToConnect = true)
                },
                modifier = Modifier.fillMaxWidth()
            )

            TextButton(
                onClick = {
                    tap()
                    vm.completeLanding(goToConnect = false)
                }
            ) {
                Text(
                    text = "I've set up a phone before",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Normal,
                    color = Palette.TextMuted
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LeftoversWaitingSheet(s: UiState, vm: MainViewModel, tap: () -> Unit) {
    var showDetails by remember { mutableStateOf(false) }
    val activeDevice = s.savedDevices.firstOrNull { it.id == s.activeDeviceId } ?: s.savedDevices.firstOrNull()
    val name = s.device?.fullName?.takeIf { it.isNotBlank() } ?: activeDevice?.name ?: "Phone"
    val connectCount = s.discovered.count { it.serviceType.contains("connect") }

    ModalBottomSheet(
        onDismissRequest = { vm.dismissLeftoversWaitingSheet() },
        containerColor = Palette.Surface,
        contentColor = Palette.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            StatusPill(label = "$name · Waiting", connected = false, onClick = {})

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Palette.Well,
                border = BorderStroke(1.dp, Palette.HairlineStrong),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "To change things on the phone, debugging needs to be on for a moment.",
                        fontSize = 18.sp,
                        lineHeight = 23.sp,
                        fontWeight = FontWeight.Medium,
                        color = Palette.TextPrimary
                    )
                    Text(
                        text = "On the phone: Settings > Developer options > Wireless debugging. Turn it on, then connect to check for leftovers after an update.",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = Palette.TextSecondary
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    "You won't need to tap Build number again. Developer options stays unlocked.",
                    fontSize = 12.sp,
                    color = Palette.TextMuted,
                    lineHeight = 17.sp
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 1.6.dp,
                        color = Palette.TextSecondary
                    )
                    Text(
                        text = if (connectCount > 0) "Found $connectCount active debugging port(s)" else "Waiting for the phone...",
                        fontSize = 13.sp,
                        color = Palette.TextSecondary
                    )
                }
            }

            if (showDetails) {
                MonoWell(
                    "Target: $name\nHost: ${s.host.ifBlank { "not set" }}\nmDNS connect services: $connectCount",
                    maxLines = 4
                )
            }

            PrimaryPillButton(
                text = "Connect now",
                onClick = {
                    tap()
                    vm.dismissLeftoversWaitingSheet()
                    vm.goToStep(WizardStep.CONNECT)
                },
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(onClick = { tap(); showDetails = !showDetails }) {
                    Text(if (showDetails) "Hide details" else "Show details", color = Palette.TextPrimary, fontSize = 13.sp)
                }
                TextButton(onClick = { tap(); vm.dismissLeftoversWaitingSheet() }) {
                    Text("Cancel", color = Palette.TextSecondary, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun HomeScreen(s: UiState, vm: MainViewModel, tap: () -> Unit) {
    val activeDevice = s.savedDevices.firstOrNull { it.id == s.activeDeviceId } ?: s.savedDevices.firstOrNull()
    val deviceTitle = s.device?.fullName?.takeIf { it.isNotBlank() }
        ?: activeDevice?.name
        ?: if (s.mode == ConnectionMode.THIS_PHONE) "This phone" else "Remote phone"
    val lastCheck = s.lastCheckedLabel.ifBlank { activeDevice?.lastChecked ?: "" }
    val deviceMeta = when {
        lastCheck.isNotBlank() && s.revertHistory.isNotEmpty() -> "Clean. Checked $lastCheck."
        lastCheck.isNotBlank() -> "Checked $lastCheck."
        s.isConnected -> "Connected · ready to scan"
        s.pairedHosts.isNotEmpty() -> "Debugging off · tap to reconnect"
        else -> "Connect over Wireless debugging or Wi-Fi ADB"
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // Last connected device hero card (matches reference image 2 layout)
        item {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Palette.Surface,
                border = BorderStroke(1.dp, Palette.HairlineStrong),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(142.dp)
                            .background(Palette.Well, RoundedCornerShape(14.dp))
                            .border(1.dp, Palette.Hairline, RoundedCornerShape(14.dp))
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Smartphone,
                                contentDescription = null,
                                tint = if (s.isConnected) Palette.TextPrimary else Palette.TextMuted,
                                modifier = Modifier.size(34.dp)
                            )
                            if (s.scan != null) {
                                Text(
                                    text = "${s.scan.before.totalPackages} apps · ${s.scan.protectedPackages.size} protected",
                                    fontSize = 12.sp,
                                    color = Palette.TextSecondary,
                                    fontFamily = FontFamily.Monospace
                                )
                            } else if (activeDevice != null && activeDevice.androidLabel.isNotBlank()) {
                                Text(
                                    text = activeDevice.androidLabel,
                                    fontSize = 12.sp,
                                    color = Palette.TextMuted
                                )
                            } else {
                                Text(
                                    text = if (s.isConnected) "ADB session active" else "Last connected device",
                                    fontSize = 12.sp,
                                    color = Palette.TextMuted
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = deviceTitle,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                                color = Palette.TextPrimary
                            )
                            Text(
                                text = deviceMeta,
                                fontSize = 12.sp,
                                color = Palette.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        SubtleBadge(
                            text = if (s.isConnected) "Active" else "Saved",
                            fg = if (s.isConnected) Palette.Good else Palette.TextSecondary,
                            bg = if (s.isConnected) Palette.GoodBg else Palette.SurfaceRaised
                        )
                    }
                }
            }
        }

        // Primary tonal pill button ("Run Setup again" from image 2)
        item {
            PrimaryPillButton(
                text = when {
                    !s.isConnected && s.savedDevices.isEmpty() -> "Connect phone"
                    !s.isConnected -> "Run Setup again"
                    s.scan == null -> "Scan phone"
                    else -> "Run Setup again"
                },
                tonal = true,
                enabled = !s.busy,
                onClick = {
                    tap()
                    if (!s.isConnected) {
                        vm.goToStep(WizardStep.CONNECT)
                    } else {
                        vm.goToStep(WizardStep.SCAN)
                        vm.runScan()
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Core feature rows matching reference image 2
        item {
            GroupedCard {
                ChevronRow(
                    title = "Review apps",
                    subtitle = if (s.scan != null) {
                        "${s.candidates.size} items · ${s.candidates.count { it.selected }} selected"
                    } else {
                        "Run a scan to inspect bloatware and ads"
                    },
                    onClick = {
                        tap()
                        vm.goToStep(if (s.scan != null) WizardStep.REVIEW else if (s.isConnected) WizardStep.SCAN else WizardStep.CONNECT)
                    }
                )
                CardDivider()
                ChevronRow(
                    title = "Switched off (${scopedSwitchedOff(s).size})",
                    subtitle = "Put any of them back",
                    onClick = {
                        tap()
                        vm.goToStep(WizardStep.SWITCHED_OFF)
                    }
                )
                CardDivider()
                ChevronRow(
                    title = "Check for leftovers",
                    subtitle = "After a phone software update",
                    onClick = {
                        tap()
                        vm.openLeftoversCheck()
                    }
                )
                CardDivider()
                ChevronRow(
                    title = "Restore point",
                    subtitle = if (s.revertHistory.isEmpty()) {
                        "No saved changes yet"
                    } else {
                        "${s.revertHistory.first().timestamp}. Undo everything from here."
                    },
                    onClick = {
                        tap()
                        vm.goToStep(WizardStep.REVERT)
                    }
                )
                CardDivider()
                ChevronRow(
                    title = "App settings",
                    subtitle = "Haptics, screen wake, privacy, key",
                    onClick = {
                        tap()
                        vm.openSettings()
                    }
                )
            }
        }

        // Saved / previously connected devices list
        if (s.savedDevices.isNotEmpty()) {
            item { SectionLabel("Connected devices (${s.savedDevices.size})") }
            item {
                GroupedCard {
                    s.savedDevices.forEachIndexed { idx, dev ->
                        if (idx > 0) CardDivider()
                        ChevronRow(
                            title = dev.name,
                            subtitle = buildString {
                                if (dev.androidLabel.isNotBlank()) append(dev.androidLabel)
                                else append(if (dev.mode == ConnectionMode.THIS_PHONE) "This phone" else "Wi-Fi ADB")
                                if (dev.lastChecked.isNotBlank()) append(" · Checked ${dev.lastChecked}")
                            },
                            trailingText = if (dev.id == s.activeDeviceId) "Last" else null,
                            onClick = {
                                tap()
                                vm.selectSavedDevice(dev)
                            }
                        )
                    }
                }
            }
        }

        // "+ Set up another phone" footer row (matches reference image 2)
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Palette.Surface,
                border = BorderStroke(1.dp, Palette.Hairline),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        tap()
                        vm.setMode(ConnectionMode.ANOTHER_PHONE)
                        vm.goToStep(WizardStep.CONNECT)
                    }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        tint = Palette.TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Set up another phone",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Palette.TextPrimary
                    )
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(s: UiState, vm: MainViewModel, tap: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var showLicencesSheet by remember { mutableStateOf(false) }
    var showPrivacySheet by remember { mutableStateOf(false) }
    var showConnectionSheet by remember { mutableStateOf(false) }
    var showResetKeyConfirm by remember { mutableStateOf(false) }
    var showDeleteAllConfirm by remember { mutableStateOf(false) }
    var copiedNotice by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Text(
                text = "App settings",
                fontSize = 30.sp,
                fontWeight = FontWeight.Medium,
                color = Palette.TextPrimary,
                letterSpacing = (-0.5).sp,
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }

        item {
            GroupedCard {
                ToggleRow(
                    title = "Haptics",
                    subtitle = "Small taps when something finishes or needs you.",
                    checked = s.hapticsEnabled,
                    onCheckedChange = {
                        tap()
                        vm.setHapticsEnabled(it)
                    }
                )
                CardDivider()
                ToggleRow(
                    title = "Keep screen on",
                    subtitle = "Stops the screen from sleeping while scanning or applying.",
                    checked = s.keepScreenOn,
                    onCheckedChange = {
                        tap()
                        vm.setKeepScreenOn(it)
                    }
                )
            }
        }

        item { SectionLabel("About") }

        item {
            GroupedCard {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Text("Version 1.0.0", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Palette.TextPrimary)
                }
                CardDivider()
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("UAD-ng database", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Palette.TextPrimary)
                    MonoWell(
                        when {
                            s.uadDownloading -> "Downloading uad_lists.json from GitHub..."
                            s.uadCount > 0 -> "Cached offline · ${s.uadCount} packages (UAD-ng)"
                            else -> "Not downloaded yet · using built-in safety rules"
                        }
                    )
                    OutlinePillButton(
                        text = when {
                            s.uadDownloading -> "Downloading..."
                            s.uadCount > 0 -> "Update database"
                            else -> "Download database"
                        },
                        enabled = !s.uadDownloading,
                        onClick = {
                            tap()
                            vm.downloadUadDatabase()
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                CardDivider()
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Phone key", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Palette.TextPrimary)
                    Text(
                        "Stored inside app-private storage as an RSA-2048 ADB key pair.",
                        fontSize = 12.sp,
                        color = Palette.TextSecondary,
                        lineHeight = 17.sp
                    )
                    MonoWell(s.certFingerprint.ifBlank { "Generating key fingerprint..." })
                }
                CardDivider()
                ChevronRow(
                    title = "Check for updates",
                    subtitle = "Opens GitHub releases",
                    onClick = {
                        tap()
                        runCatching {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Piyushjaiswal0/clean-my-phone/releases"))
                            context.startActivity(intent)
                        }
                    }
                )
                CardDivider()
                ChevronRow(
                    title = "Source repository",
                    subtitle = "github.com/Piyushjaiswal0/clean-my-phone",
                    onClick = {
                        tap()
                        runCatching {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Piyushjaiswal0/clean-my-phone"))
                            context.startActivity(intent)
                        }
                    }
                )
            }
        }

        item {
            GroupedCard {
                ChevronRow(
                    title = "Licences",
                    onClick = {
                        tap()
                        showLicencesSheet = true
                    }
                )
                CardDivider()
                ChevronRow(
                    title = "Privacy",
                    onClick = {
                        tap()
                        showPrivacySheet = true
                    }
                )
                CardDivider()
                ChevronRow(
                    title = "Report a problem",
                    onClick = {
                        tap()
                        vm.openProblemReport()
                    }
                )
                CardDivider()
                ChevronRow(
                    title = "Connection details",
                    onClick = {
                        tap()
                        copiedNotice = false
                        showConnectionSheet = true
                    }
                )
            }
        }

        item {
            GroupedCard {
                ChevronRow(
                    title = "Reset my key",
                    subtitle = "Every phone will ask to pair with this app again.",
                    onClick = {
                        tap()
                        showResetKeyConfirm = true
                    }
                )
                CardDivider()
                ChevronRow(
                    title = "Delete everything",
                    subtitle = "Deletes saved devices, restore points, exports, and key from this phone. Phones themselves are not changed.",
                    onClick = {
                        tap()
                        showDeleteAllConfirm = true
                    }
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showLicencesSheet) {
        ModalBottomSheet(
            onDismissRequest = { showLicencesSheet = false },
            containerColor = Palette.Surface,
            contentColor = Palette.TextPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Licences", fontSize = 22.sp, fontWeight = FontWeight.Medium, color = Palette.TextPrimary)
                GroupedCard {
                    LicenceRow("Clean My Phone", "MIT Licence · Copyright (c) 2026 Piyush Jaiswal")
                    CardDivider()
                    LicenceRow("libadb-android 3.1.1", "MuntashirAkon · Apache-2.0 option (LGPL dep: spake2)")
                    CardDivider()
                    LicenceRow("Universal Android Debloater NG", "uad_lists.json · GPL-3.0 (downloaded on demand, not bundled)")
                    CardDivider()
                    LicenceRow("BouncyCastle 1.81", "Bouncy Castle Licence (MIT-style)")
                    CardDivider()
                    LicenceRow("Conscrypt 2.5.3", "Apache-2.0")
                    CardDivider()
                    LicenceRow("kotlinx-coroutines-android 1.9.0", "Apache-2.0")
                    CardDivider()
                    LicenceRow("Jetpack Compose & AndroidX", "Apache-2.0")
                }
            }
        }
    }

    if (showPrivacySheet) {
        ModalBottomSheet(
            onDismissRequest = { showPrivacySheet = false },
            containerColor = Palette.Surface,
            contentColor = Palette.TextPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Privacy", fontSize = 22.sp, fontWeight = FontWeight.Medium, color = Palette.TextPrimary)
                Text(
                    "Nothing leaves your phone on its own. Clean My Phone connects directly to your phone or another phone over local Wi-Fi ADB or USB OTG.",
                    fontSize = 14.sp,
                    color = Palette.TextSecondary,
                    lineHeight = 20.sp
                )
                Text(
                    "The UAD-ng package database is downloaded from GitHub only when you tap Download/Update database, and then cached locally in app-private storage along with your ADB key, saved devices, restore history, and exports.",
                    fontSize = 14.sp,
                    color = Palette.TextSecondary,
                    lineHeight = 20.sp
                )
                Text(
                    "Problem reports and connection details leave this phone only when you copy, share, or post them yourself. IP addresses are redacted from reports.",
                    fontSize = 14.sp,
                    color = Palette.TextSecondary,
                    lineHeight = 20.sp
                )
            }
        }
    }

    if (showConnectionSheet) {
        val details = remember(s.isConnected, s.mode, s.pairedHosts, s.discovered, s.device, s.connectPort) {
            vm.buildConnectionDetails()
        }
        ModalBottomSheet(
            onDismissRequest = { showConnectionSheet = false },
            containerColor = Palette.Surface,
            contentColor = Palette.TextPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("Connection details", fontSize = 22.sp, fontWeight = FontWeight.Medium, color = Palette.TextPrimary)
                Text(
                    "What this phone sees right now. No Wi-Fi network name, full IP address, serial number, or key is included.",
                    fontSize = 13.sp,
                    color = Palette.TextSecondary,
                    lineHeight = 19.sp
                )
                MonoWell(details, maxLines = 16)
                PrimaryPillButton(
                    text = if (copiedNotice) "Copied" else "Copy connection details",
                    onClick = {
                        tap()
                        clipboard.setText(AnnotatedString(details))
                        copiedNotice = true
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TextButton(
                        onClick = {
                            tap()
                            vm.sharePlainText("Clean My Phone connection details", details)
                        }
                    ) {
                        Text("Share", color = Palette.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }

    if (showResetKeyConfirm) {
        AlertDialog(
            onDismissRequest = { showResetKeyConfirm = false },
            containerColor = Palette.Surface,
            titleContentColor = Palette.TextPrimary,
            textContentColor = Palette.TextSecondary,
            title = { Text("Reset my key?", fontSize = 18.sp, fontWeight = FontWeight.Medium) },
            text = {
                Text(
                    "This deletes your current RSA-2048 ADB key and clears saved paired devices. Every phone will ask to pair with this app again.",
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            },
            dismissButton = {
                TextButton(onClick = { showResetKeyConfirm = false }) {
                    Text("Cancel", color = Palette.TextSecondary)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        tap()
                        showResetKeyConfirm = false
                        vm.resetKey()
                    }
                ) {
                    Text("Reset key", color = Palette.Danger, fontWeight = FontWeight.Medium)
                }
            }
        )
    }

    if (showDeleteAllConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteAllConfirm = false },
            containerColor = Palette.Surface,
            titleContentColor = Palette.TextPrimary,
            textContentColor = Palette.TextSecondary,
            title = { Text("Delete everything?", fontSize = 18.sp, fontWeight = FontWeight.Medium) },
            text = {
                Text(
                    "Deletes saved devices, restore points, exported rollback files, settings, and your ADB key from this phone. Phones themselves are not changed.",
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAllConfirm = false }) {
                    Text("Cancel", color = Palette.TextSecondary)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        tap()
                        showDeleteAllConfirm = false
                        vm.deleteEverything()
                    }
                ) {
                    Text("Delete everything", color = Palette.Danger, fontWeight = FontWeight.Medium)
                }
            }
        )
    }
}

@Composable
private fun ProblemReportScreen(s: UiState, vm: MainViewModel, tap: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val report = remember(s.device, s.mode, s.isConnected, s.pairedHosts, s.revertHistory, s.logs, s.scanLogs) {
        vm.buildProblemReport()
    }
    var copiedNotice by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Report a problem",
            fontSize = 30.sp,
            fontWeight = FontWeight.Medium,
            color = Palette.TextPrimary,
            letterSpacing = (-0.5).sp
        )
        Text(
            text = "Review the details below before you share. IP addresses are removed automatically.",
            fontSize = 14.sp,
            color = Palette.TextSecondary,
            lineHeight = 20.sp
        )
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Palette.Surface,
            border = BorderStroke(1.dp, Palette.Hairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = null,
                    tint = Palette.TextSecondary,
                    modifier = Modifier.size(18.dp).padding(top = 1.dp)
                )
                Text(
                    text = "Issues on GitHub are public if the repository is public. The app copies this report to your clipboard and opens the new-issue page — nothing is submitted until you paste and post.",
                    fontSize = 12.sp,
                    color = Palette.TextSecondary,
                    lineHeight = 17.sp
                )
            }
        }

        SectionLabel("The report")
        MonoWell(report, maxLines = 40)

        if (copiedNotice) {
            Text(
                "Report copied to clipboard.",
                fontSize = 12.sp,
                color = Palette.Good
            )
        }

        PrimaryPillButton(
            text = "Open GitHub",
            onClick = {
                tap()
                clipboard.setText(AnnotatedString(report))
                copiedNotice = true
                runCatching {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Piyushjaiswal0/clean-my-phone/issues/new"))
                    context.startActivity(intent)
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinePillButton(
            text = "Share",
            onClick = {
                tap()
                vm.sharePlainText("Clean My Phone problem report", report)
            },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ConnectScreen(s: UiState, vm: MainViewModel, tap: () -> Unit) {
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            GroupedCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Connection mode", fontWeight = FontWeight.Medium, fontSize = 15.sp, color = Palette.TextPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = s.mode == ConnectionMode.THIS_PHONE,
                            onClick = { tap(); vm.setMode(ConnectionMode.THIS_PHONE) },
                            label = { Text("This phone", fontSize = 12.sp) }
                        )
                        FilterChip(
                            selected = s.mode == ConnectionMode.ANOTHER_PHONE,
                            onClick = { tap(); vm.setMode(ConnectionMode.ANOTHER_PHONE) },
                            label = { Text("Another phone", fontSize = 12.sp) }
                        )
                        FilterChip(
                            selected = s.mode == ConnectionMode.USB_OTG,
                            onClick = { tap(); vm.setMode(ConnectionMode.USB_OTG) },
                            label = { Text("USB cable", fontSize = 12.sp) }
                        )
                    }
                    Text(
                        when (s.mode) {
                            ConnectionMode.THIS_PHONE ->
                                "Android 11+: Developer options → Wireless debugging → Pair device with pairing code (use split-screen)."
                            ConnectionMode.ANOTHER_PHONE ->
                                "Keep both phones on the same Wi-Fi. Enable Wireless debugging on the target phone."
                            ConnectionMode.USB_OTG ->
                                "Connect both phones with a USB-C data cable (or OTG adapter). Turn on USB debugging on the target phone and tap Allow on both prompts."
                        },
                        fontSize = 12.sp,
                        color = Palette.TextSecondary,
                        lineHeight = 17.sp
                    )
                }
            }
        }

        if (s.mode == ConnectionMode.USB_OTG) {
            item {
                LaunchedEffect(Unit) { vm.refreshUsbDevices() }
                GroupedCard {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("USB debugging device", fontWeight = FontWeight.Medium, fontSize = 15.sp, color = Palette.TextPrimary)
                        if (s.usbDeviceNames.isEmpty()) {
                            Text(
                                "No USB ADB phone detected yet. Plug in a data cable and turn on USB debugging on the target phone.",
                                fontSize = 12.sp,
                                color = Palette.TextMuted,
                                lineHeight = 17.sp
                            )
                        } else {
                            s.usbDeviceNames.forEach { name ->
                                MonoWell(name)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinePillButton(
                                text = "Refresh USB",
                                onClick = { tap(); vm.refreshUsbDevices() },
                                enabled = !s.busy,
                                modifier = Modifier.weight(1f)
                            )
                            PrimaryPillButton(
                                text = "Connect USB",
                                onClick = { tap(); vm.connectUsb() },
                                enabled = !s.busy,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        if (s.mode == ConnectionMode.THIS_PHONE) {
            item {
                PrimaryPillButton(
                    text = "Auto-connect (already paired)",
                    onClick = { tap(); vm.autoConnectLocal() },
                    enabled = !s.busy,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        if (s.mode != ConnectionMode.USB_OTG) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinePillButton(
                    text = "Discover Wi-Fi ADB",
                    onClick = { tap(); vm.startDiscovery() },
                    modifier = Modifier.weight(1f)
                )
                OutlinePillButton(
                    text = "Stop scan",
                    onClick = { tap(); vm.stopDiscovery() },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (s.discovered.isNotEmpty()) {
            item {
                GroupedCard {
                    s.discovered.forEachIndexed { idx, ep ->
                        if (idx > 0) CardDivider()
                        val isPair = ep.serviceType.contains("pairing")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clickable { tap(); vm.pickEndpoint(ep) }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SubtleBadge(
                                text = if (isPair) "Pair" else "Connect",
                                fg = if (isPair) Palette.Warn else Palette.Good,
                                bg = if (isPair) Palette.WarnBg else Palette.GoodBg
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "${ep.host}:${ep.port}",
                                fontSize = 13.sp,
                                fontFamily = FontFamily.Monospace,
                                color = Palette.TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                ep.name.take(16),
                                fontSize = 11.sp,
                                color = Palette.TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        if (!s.showPairing) {
            item {
                GroupedCard {
                    Row(
                        modifier = Modifier.padding(16.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(Palette.Good, CircleShape)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Already paired", color = Palette.TextPrimary, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                            Text("Saved: ${s.host.ifBlank { "tap Discover Wi-Fi ADB" }}", fontSize = 12.sp, color = Palette.TextSecondary)
                        }
                        TextButton(onClick = { tap(); vm.toggleShowPairing() }) {
                            Text("Re-pair", color = Palette.TextPrimary, fontSize = 12.sp)
                        }
                    }
                }
            }
        } else {
            item {
                GroupedCard {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("1. Pair device (first time)", fontWeight = FontWeight.Medium, fontSize = 15.sp, color = Palette.TextPrimary)
                        OutlinedTextField(
                            value = s.host,
                            onValueChange = vm::updateHost,
                            label = { Text("IP address") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = s.pairPort,
                                onValueChange = vm::updatePairPort,
                                label = { Text("Pairing port") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = s.pairCode,
                                onValueChange = vm::updatePairCode,
                                label = { Text("6-digit code") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        PrimaryPillButton(
                            text = "Pair device",
                            onClick = { tap(); vm.pairAndOptionallyConnect() },
                            enabled = !s.busy,
                            tonal = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        item {
            GroupedCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (s.showPairing) "2. Connect" else "Connect",
                        fontWeight = FontWeight.Medium,
                        fontSize = 15.sp,
                        color = Palette.TextPrimary
                    )
                    if (!s.showPairing) {
                        OutlinedTextField(
                            value = s.host,
                            onValueChange = vm::updateHost,
                            label = { Text("IP address") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    OutlinedTextField(
                        value = s.connectPort,
                        onValueChange = vm::updateConnectPort,
                        label = { Text("Connect port (blank = 5555)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    PrimaryPillButton(
                        text = "Connect and scan",
                        onClick = { tap(); vm.connectDirect() },
                        enabled = !s.busy,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun ScanScreen(s: UiState, vm: MainViewModel, tap: () -> Unit) {
    val doneCount = s.scanSteps.count { it.state == ScanStepState.DONE }
    val totalCount = s.scanSteps.size.coerceAtLeast(1)
    val frac = doneCount.toFloat() / totalCount.toFloat()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            GroupedCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            if (s.busy) "Scanning ($doneCount/$totalCount)" else "Scan summary",
                            fontWeight = FontWeight.Medium,
                            fontSize = 16.sp,
                            color = Palette.TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "${s.scanElapsedSec}s · est. 10–15s",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Palette.TextMuted
                        )
                    }
                    LinearProgressIndicator(
                        progress = { if (doneCount == 0 && s.busy) 0.06f else frac },
                        color = Palette.Good,
                        trackColor = Palette.SurfaceRaised,
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp))
                    )
                    s.device?.let { d ->
                        Text("${d.fullName} · Android ${d.release} (${d.skinName} ${d.skinVersion})", fontSize = 12.sp, color = Palette.TextSecondary)
                        Text(d.limitsNote, fontSize = 11.sp, color = Palette.Warn)
                    }
                }
            }
        }

        item {
            GroupedCard {
                s.scanSteps.forEachIndexed { index, st ->
                    if (index > 0) CardDivider()
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(20.dp)
                        ) {
                            when (st.state) {
                                ScanStepState.RUNNING -> CircularProgressIndicator(
                                    modifier = Modifier.size(15.dp),
                                    strokeWidth = 2.dp,
                                    color = Palette.TextPrimary
                                )
                                ScanStepState.DONE -> Icon(Icons.Rounded.CheckCircle, null, tint = Palette.Good, modifier = Modifier.size(17.dp))
                                ScanStepState.FAILED -> Icon(Icons.Rounded.ErrorOutline, null, tint = Palette.Danger, modifier = Modifier.size(17.dp))
                                ScanStepState.PENDING -> Icon(Icons.Rounded.RadioButtonUnchecked, null, tint = Palette.TextMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    st.title,
                                    fontSize = 13.sp,
                                    color = if (st.state == ScanStepState.PENDING) Palette.TextMuted else Palette.TextPrimary,
                                    fontWeight = if (st.state == ScanStepState.RUNNING) FontWeight.Medium else FontWeight.Normal,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    st.durationMs?.let { "${"%.1f".format(it / 1000.0)}s" } ?: st.estimate,
                                    fontSize = 11.sp,
                                    color = if (st.state == ScanStepState.DONE) Palette.Good else Palette.TextMuted,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            if (st.detail.isNotBlank()) {
                                Text(st.detail, fontSize = 11.sp, color = Palette.TextSecondary, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }

        if (s.scanLogs.isNotEmpty()) {
            item {
                MonoWell(
                    text = s.scanLogs.takeLast(6).joinToString("\n"),
                    maxLines = 8
                )
            }
        }

        item {
            if (s.busy) {
                OutlinePillButton(
                    text = "Cancel scan",
                    onClick = { tap(); vm.cancelScan() },
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                PrimaryPillButton(
                    text = if (s.scan == null) "Run full scan" else "Re-scan",
                    enabled = s.isConnected,
                    onClick = { tap(); vm.runScan() },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

private fun formatBytesMb(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) "${"%.1f".format(mb / 1024.0)} GB" else "${"%.0f".format(mb)} MB"
}

private fun formatRamMb(kb: Long): String {
    val mb = kb / 1024.0
    return if (mb >= 1024.0) "${"%.1f".format(mb / 1024.0)} GB" else "${"%.0f".format(mb)} MB"
}

@Composable
private fun ReviewScreen(s: UiState, vm: MainViewModel, tap: () -> Unit) {
    val scan = s.scan ?: return
    val baseFiltered = s.candidates.filter {
        (if (s.searchQuery.isBlank()) it.group == s.activeGroup else true) &&
            (s.searchQuery.isBlank() ||
                it.displayName.contains(s.searchQuery, true) ||
                it.packageName.contains(s.searchQuery, true) ||
                it.description.contains(s.searchQuery, true))
    }
    val filtered = when (s.sortMode) {
        SortMode.DEFAULT -> baseFiltered
        SortMode.SIZE -> baseFiltered.sortedWith(compareByDescending<Candidate> { it.sizeBytes }.thenBy { it.displayName.lowercase() })
        SortMode.RAM -> baseFiltered.sortedWith(compareByDescending<Candidate> { it.ramKb }.thenBy { it.displayName.lowercase() })
    }
    val totalSelected = s.candidates.count { it.selected }
    var showFilters by remember { mutableStateOf(false) }
    var showTopConsumers by remember { mutableStateOf(false) }
    var showProtected by remember { mutableStateOf(false) }
    var showSafetyKept by remember { mutableStateOf(false) }

    val topStorage = remember(scan) {
        scan.before.diskSizeByPackageBytes.entries
            .filter { it.value > 0L }
            .sortedByDescending { it.value }
            .take(8)
    }
    val topRam = remember(scan) {
        val grouped = mutableMapOf<String, Long>()
        scan.before.pssByPackageKb.forEach { (proc, kb) ->
            val pkg = proc.substringBefore(':')
            grouped[pkg] = (grouped[pkg] ?: 0L) + kb
        }
        grouped.entries
            .filter { it.value > 0L && it.key.contains('.') }
            .sortedByDescending { it.value }
            .take(8)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "${scan.device.fullName} · ${scan.before.totalPackages} apps",
                    fontSize = 12.sp,
                    color = Palette.TextSecondary,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { tap(); showFilters = !showFilters },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "Sort and safety options",
                        tint = if (showFilters) Palette.TextPrimary else Palette.TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            OutlinedTextField(
                value = s.searchQuery,
                onValueChange = vm::updateSearch,
                placeholder = { Text("Search apps or packages", fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = Palette.TextMuted, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (s.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { vm.updateSearch("") }) {
                            Icon(Icons.Rounded.Close, "Clear search", tint = Palette.TextMuted, modifier = Modifier.size(16.dp))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            if (showFilters) {
                GroupedCard {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            item { Text("Sort:", fontSize = 11.sp, color = Palette.TextMuted) }
                            items(SortMode.entries) { m ->
                                FilterChip(
                                    selected = s.sortMode == m,
                                    onClick = { tap(); vm.setSortMode(m) },
                                    label = { Text(m.label, fontSize = 11.sp) }
                                )
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            item { Text("If refused:", fontSize = 11.sp, color = Palette.TextMuted) }
                            items(RefusalPolicy.entries) { p ->
                                FilterChip(
                                    selected = s.refusalPolicy == p,
                                    onClick = { tap(); vm.setRefusalPolicy(p) },
                                    label = { Text(p.label, fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(CandidateGroup.entries) { g ->
                    val count = s.candidates.count { it.group == g }
                    val sel = s.candidates.count { it.group == g && it.selected }
                    val label = if (sel > 0) "${g.label} ($sel/$count)" else "${g.label} ($count)"
                    FilterChip(
                        selected = s.searchQuery.isBlank() && s.activeGroup == g,
                        onClick = { tap(); vm.setActiveGroup(g); if (s.searchQuery.isNotBlank()) vm.updateSearch("") },
                        label = { Text(label, fontSize = 11.sp) }
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (s.searchQuery.isBlank() && s.activeGroup == CandidateGroup.PROBABLY_YOURS) {
                item {
                    Text(
                        "Not suggested — these look like everyday, banking, or personal apps. Select individually only if sure.",
                        fontSize = 11.sp,
                        color = Palette.Info,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
            }

            if (filtered.isEmpty()) {
                item {
                    Text(
                        if (s.searchQuery.isNotBlank()) "No apps match \"${s.searchQuery}\"." else "No items in this group.",
                        color = Palette.TextMuted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }

            items(filtered, key = { it.packageName }) { c ->
                var expanded by remember(c.packageName) { mutableStateOf(false) }
                val recColor = when (c.group) {
                    CandidateGroup.GROUP_A, CandidateGroup.GROUP_B_RECOMMENDED -> Palette.Good
                    CandidateGroup.GROUP_B_ADVANCED, CandidateGroup.GROUP_C -> Palette.Warn
                    CandidateGroup.GROUP_B_EXPERT -> Palette.Danger
                    CandidateGroup.PROBABLY_YOURS -> Palette.Info
                }
                val recBg = when (c.group) {
                    CandidateGroup.GROUP_A, CandidateGroup.GROUP_B_RECOMMENDED -> Palette.GoodBg
                    CandidateGroup.GROUP_B_ADVANCED, CandidateGroup.GROUP_C -> Palette.WarnBg
                    CandidateGroup.GROUP_B_EXPERT -> Palette.DangerBg
                    CandidateGroup.PROBABLY_YOURS -> Palette.InfoBg
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Palette.Surface,
                    border = BorderStroke(1.dp, if (c.selected) Palette.HairlineStrong else Palette.Hairline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { tap(); expanded = !expanded }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Checkbox(
                            checked = c.selected,
                            onCheckedChange = { tap(); vm.toggleCandidate(c.packageName) },
                            colors = CheckboxDefaults.colors(
                                checkedColor = Palette.ActionBg,
                                checkmarkColor = Palette.ActionFg,
                                uncheckedColor = Palette.TextMuted
                            )
                        )
                        Column(modifier = Modifier.weight(1f).padding(end = 6.dp, top = 2.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                val sizeText = if (c.sizeBytes > 0L) formatBytesMb(c.sizeBytes).takeIf { it != "0 MB" } else null
                                val ramText = if (c.ramKb > 0L) formatRamMb(c.ramKb).takeIf { it != "0 MB" } else null
                                Text(
                                    "${c.displayName}${if (c.isDownloadedType) " †" else ""}",
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp,
                                    color = Palette.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (sizeText != null) {
                                    SubtleBadge(text = sizeText, fg = Palette.Warn, bg = Palette.WarnBg)
                                }
                                if (ramText != null) {
                                    SubtleBadge(text = "$ramText RAM", fg = Palette.Info, bg = Palette.InfoBg)
                                }
                                SubtleBadge(
                                    text = c.action.label,
                                    fg = recColor,
                                    bg = recBg
                                )
                            }
                            Text(
                                text = c.description,
                                fontSize = 12.sp,
                                color = Palette.TextSecondary,
                                lineHeight = 16.sp,
                                maxLines = if (expanded) Int.MAX_VALUE else 1,
                                overflow = if (expanded) TextOverflow.Clip else TextOverflow.Ellipsis
                            )
                            if (expanded) {
                                Spacer(Modifier.height(2.dp))
                                Text(c.packageName, fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = Palette.TextMuted)
                                Text(
                                    "${c.group.label} · ${c.source}${if (c.isAlreadyOff) " · already off" else ""}${if (c.isPartnerPreload) " · partner preload" else ""}",
                                    fontSize = 11.sp,
                                    color = Palette.TextMuted
                                )
                                Text("Lose: ${c.whatYouLose}", fontSize = 11.sp, color = Palette.TextSecondary)
                                c.warning?.let { Text(it, fontSize = 11.sp, color = Palette.Warn) }
                            }
                        }
                    }
                }
            }

            if (showFilters) {
                item {
                    GroupedCard(modifier = Modifier.clickable { tap(); showTopConsumers = !showTopConsumers }) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Rounded.Storage, null, tint = Palette.TextSecondary, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("High storage & RAM apps", fontSize = 13.sp, color = Palette.TextPrimary, modifier = Modifier.weight(1f))
                                Icon(if (showTopConsumers) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = Palette.TextMuted, modifier = Modifier.size(18.dp))
                            }
                            if (showTopConsumers) {
                                topStorage.forEach { (pkg, bytes) ->
                                    Row(modifier = Modifier.fillMaxWidth()) {
                                        Text(pkg, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Spacer(Modifier.width(8.dp))
                                        Text(formatBytesMb(bytes), fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = Palette.Warn)
                                    }
                                }
                                topRam.forEach { (pkg, kb) ->
                                    Row(modifier = Modifier.fillMaxWidth()) {
                                        Text(pkg, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Spacer(Modifier.width(8.dp))
                                        Text(formatRamMb(kb), fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = Palette.Info)
                                    }
                                }
                            }
                        }
                    }
                }
                item {
                    GroupedCard(modifier = Modifier.clickable { tap(); showProtected = !showProtected }) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Rounded.VerifiedUser, null, tint = Palette.Good, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Protected roles (${scan.protectedPackages.size})", fontSize = 13.sp, color = Palette.TextPrimary, modifier = Modifier.weight(1f))
                                Icon(if (showProtected) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = Palette.TextMuted, modifier = Modifier.size(18.dp))
                            }
                            if (showProtected) {
                                scan.protectedPackages.forEach { (pkg, role) ->
                                    Row(modifier = Modifier.fillMaxWidth()) {
                                        Text(pkg, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Spacer(Modifier.width(8.dp))
                                        Text(role, fontSize = 11.sp, color = Palette.Good)
                                    }
                                }
                            }
                        }
                    }
                }
                if (scan.safetyKept.isNotEmpty()) {
                    item {
                        GroupedCard(modifier = Modifier.clickable { tap(); showSafetyKept = !showSafetyKept }) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Icon(Icons.Rounded.Security, null, tint = Palette.TextSecondary, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Left out for safety (${scan.safetyKept.size})", fontSize = 13.sp, color = Palette.TextPrimary, modifier = Modifier.weight(1f))
                                    Icon(if (showSafetyKept) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = Palette.TextMuted, modifier = Modifier.size(18.dp))
                                }
                                if (showSafetyKept) {
                                    scan.safetyKept.take(60).forEach { (pkg, reason) ->
                                        Row(modifier = Modifier.fillMaxWidth()) {
                                            Text(pkg, fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                            Spacer(Modifier.width(8.dp))
                                            Text(reason, fontSize = 10.sp, color = Palette.TextMuted)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Surface(
            color = Palette.Surface,
            border = BorderStroke(1.dp, Palette.Hairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "$totalSelected selected",
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    color = Palette.TextPrimary
                )
                if (s.searchQuery.isBlank() && s.activeGroup != CandidateGroup.PROBABLY_YOURS) {
                    TextButton(onClick = { tap(); vm.setGroupSelection(s.activeGroup, true) }) {
                        Text("All", color = Palette.TextSecondary, fontSize = 12.sp)
                    }
                }
                if (s.searchQuery.isBlank()) {
                    TextButton(onClick = { tap(); vm.setGroupSelection(s.activeGroup, false) }) {
                        Text("None", color = Palette.TextMuted, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.weight(1f))
                PrimaryPillButton(
                    text = "Apply",
                    onClick = { tap(); vm.applySelected() },
                    enabled = !s.busy && totalSelected > 0
                )
            }
        }
    }
}

@Composable
private fun AnimatedTrashIcon(color: Color, lidAngleDeg: Float, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        // Hinged lid rotating from top-left edge of bin opening
        rotate(degrees = lidAngleDeg, pivot = Offset(w * 0.18f, h * 0.30f)) {
            drawLine(color = color, start = Offset(w * 0.15f, h * 0.30f), end = Offset(w * 0.85f, h * 0.30f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            val handle = Path().apply {
                moveTo(w * 0.36f, h * 0.30f)
                lineTo(w * 0.36f, h * 0.18f)
                lineTo(w * 0.64f, h * 0.18f)
                lineTo(w * 0.64f, h * 0.30f)
            }
            drawPath(handle, color = color, style = stroke)
        }
        // Bin body
        val body = Path().apply {
            moveTo(w * 0.25f, h * 0.40f)
            lineTo(w * 0.75f, h * 0.40f)
            lineTo(w * 0.70f, h * 0.86f)
            lineTo(w * 0.30f, h * 0.86f)
            close()
        }
        drawPath(body, color = color, style = stroke)
        drawLine(color = color, start = Offset(w * 0.43f, h * 0.54f), end = Offset(w * 0.43f, h * 0.73f), strokeWidth = stroke.width * 0.9f, cap = StrokeCap.Round)
        drawLine(color = color, start = Offset(w * 0.57f, h * 0.54f), end = Offset(w * 0.57f, h * 0.73f), strokeWidth = stroke.width * 0.9f, cap = StrokeCap.Round)
    }
}

@Composable
private fun AnimatedLockIcon(color: Color, shackleLiftFraction: Float, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        // Lifting shackle
        val liftY = -h * 0.16f * shackleLiftFraction
        translate(top = liftY) {
            val shackle = Path().apply {
                moveTo(w * 0.32f, h * 0.47f)
                lineTo(w * 0.32f, h * 0.30f)
                cubicTo(w * 0.32f, h * 0.14f, w * 0.68f, h * 0.14f, w * 0.68f, h * 0.30f)
                lineTo(w * 0.68f, h * 0.47f)
            }
            drawPath(shackle, color = color, style = stroke)
        }
        // Padlock body
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.20f, h * 0.46f),
            size = Size(w * 0.60f, h * 0.41f),
            cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
            style = stroke
        )
        drawCircle(color = color, radius = w * 0.055f, center = Offset(w * 0.50f, h * 0.665f))
    }
}

@Composable
private fun ApplySortingStage(s: UiState) {
    val trashCount = s.logs.count { it.success && it.action == DebloatAction.UNINSTALL }
    val lockedCount = s.logs.count { it.success && it.action != DebloatAction.UNINSTALL }

    // Parse active app name & action from status string like "[1/53] App Market (uninstall)"
    val statusRegex = remember { Regex("""\[\d+/\d+]\s*(.+?)\s*\(([^)]+)\)""") }
    val match = remember(s.status) { statusRegex.find(s.status) }
    val activeName = match?.groupValues?.getOrNull(1)?.trim()
        ?: s.logs.firstOrNull()?.displayName
        ?: "Ready"
    val activeActionRaw = match?.groupValues?.getOrNull(2)?.lowercase()
        ?: s.logs.firstOrNull()?.action?.label
        ?: ""
    val isUninstall = activeActionRaw.contains("uninstall") || activeActionRaw.isBlank()

    val targetColor by animateColorAsState(
        targetValue = if (isUninstall) Palette.Danger else Palette.Warn,
        animationSpec = tween(220),
        label = "targetColor"
    )

    // Synchronized smooth continuous cycle (no abrupt snap on fast ADB calls)
    val infinite = rememberInfiniteTransition(label = "sortCycle")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1550, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "phase"
    )

    val isCapturingReport = s.busy && (s.status.contains("Capturing after measurements", ignoreCase = true) || s.status.contains("building report", ignoreCase = true))
    val isSorting = s.busy && !isCapturingReport && s.progressCurrent < s.progressTotal + 1

    // Derived motion curves from shared phase (0..1)
    val sourceScale = if (isSorting) 1f - 0.05f * kotlin.math.sin(phase * Math.PI).toFloat() else 1f
    val dropProgress = ((phase - 0.05f) / 0.72f).coerceIn(0f, 1f)
    val dropAlpha = when {
        phase < 0.14f -> (phase / 0.14f).coerceIn(0f, 1f)
        phase < 0.68f -> 1f
        phase < 0.85f -> ((0.85f - phase) / 0.17f).coerceIn(0f, 1f)
        else -> 0f
    }
    val dropTilt = if (isUninstall) -6f - 10f * dropProgress else 5f * (1f - dropProgress)
    val dropScale = when {
        phase < 0.62f -> 0.88f + 0.14f * dropProgress
        else -> (1.02f - 0.45f * ((phase - 0.62f) / 0.23f)).coerceIn(0.5f, 1.02f)
    }

    val openWave = when {
        phase < 0.22f -> 0f
        phase < 0.40f -> (phase - 0.22f) / 0.18f
        phase < 0.74f -> 1f
        phase < 0.90f -> (0.90f - phase) / 0.16f
        else -> 0f
    }.coerceIn(0f, 1f)

    val lidAngle = if (isSorting && isUninstall) -38f * openWave else 0f
    val shackleLift = if (isSorting && !isUninstall) openWave else 0f

    val settlePulse = if (phase in 0.72f..0.88f) 1f + 0.045f * kotlin.math.sin(((phase - 0.72f) / 0.16f) * Math.PI).toFloat() else 1f
    val trashScale by animateFloatAsState(
        targetValue = if (isSorting && isUninstall) settlePulse else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "trashScale"
    )
    val lockScale by animateFloatAsState(
        targetValue = if (isSorting && !isUninstall) settlePulse else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "lockScale"
    )

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Palette.Surface,
        border = BorderStroke(1.dp, Palette.HairlineStrong),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp)
                    .background(Palette.Well, RoundedCornerShape(14.dp))
                    .border(1.dp, Palette.Hairline, RoundedCornerShape(14.dp))
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                if (isCapturingReport) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.4.dp,
                            color = Palette.Good,
                            trackColor = Palette.SurfaceRaised
                        )
                        Text(
                            text = "Capturing after measurements...",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = Palette.TextPrimary
                        )
                        Text(
                            text = "$trashCount removed · $lockedCount locked",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Palette.TextMuted
                        )
                    }
                } else if (isSorting) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        // Centered app icon + name (subtle pulse)
                        AnimatedContent(
                            targetState = activeName,
                            transitionSpec = {
                                (scaleIn(initialScale = 0.92f, animationSpec = tween(220)) + fadeIn(tween(180))) togetherWith
                                    (scaleOut(targetScale = 0.88f, animationSpec = tween(180)) + fadeOut(tween(150)))
                            },
                            label = "activeAppTile"
                        ) { name ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.graphicsLayer {
                                    scaleX = sourceScale
                                    scaleY = sourceScale
                                }
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(52.dp)
                                        .background(Palette.SurfaceRaised, RoundedCornerShape(14.dp))
                                        .border(1.dp, Palette.HairlineStrong, RoundedCornerShape(14.dp))
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Android,
                                        contentDescription = null,
                                        tint = Palette.TextPrimary,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                                Text(
                                    text = name,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Palette.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Vertical tapered speed streaks + falling tilted action icon
                        Box(
                            contentAlignment = Alignment.TopCenter,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(top = 4.dp)
                        ) {
                            Canvas(
                                modifier = Modifier
                                    .size(width = 48.dp, height = 56.dp)
                                    .graphicsLayer {
                                        translationY = (-6f + 16f * phase) * density
                                        alpha = (0.9f * kotlin.math.sin(phase * Math.PI).toFloat()).coerceIn(0f, 1f)
                                    }
                            ) {
                                val grad = Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, targetColor.copy(alpha = 0.8f)),
                                    startY = 0f,
                                    endY = size.height
                                )
                                drawRoundRect(
                                    brush = grad,
                                    topLeft = Offset(size.width * 0.28f, size.height * 0.14f),
                                    size = Size(2.dp.toPx(), size.height * 0.56f),
                                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
                                    alpha = 0.55f
                                )
                                drawRoundRect(
                                    brush = grad,
                                    topLeft = Offset(size.width * 0.48f, 0f),
                                    size = Size(2.2.dp.toPx(), size.height * 0.78f),
                                    cornerRadius = CornerRadius(1.1.dp.toPx(), 1.1.dp.toPx()),
                                    alpha = 0.95f
                                )
                                drawRoundRect(
                                    brush = grad,
                                    topLeft = Offset(size.width * 0.68f, size.height * 0.18f),
                                    size = Size(2.dp.toPx(), size.height * 0.52f),
                                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
                                    alpha = 0.55f
                                )
                            }

                            Icon(
                                imageVector = if (isUninstall) Icons.Rounded.DeleteOutline else Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = targetColor,
                                modifier = Modifier
                                    .size(26.dp)
                                    .graphicsLayer {
                                        translationY = (2f + 42f * dropProgress) * density
                                        rotationZ = dropTilt
                                        scaleX = dropScale
                                        scaleY = dropScale
                                        alpha = dropAlpha
                                    }
                            )
                        }
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = Palette.Good,
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = "All selected apps sorted",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = Palette.TextPrimary
                        )
                        Text(
                            text = "$trashCount removed · $lockedCount locked",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Palette.TextMuted
                        )
                    }
                }
            }

            // Sorted Chambers row: Trash (animated lid) vs Locked (animated shackle)
            val trashBg by animateColorAsState(
                targetValue = if (s.busy && isUninstall) Palette.DangerBg else Palette.Well,
                animationSpec = tween(220),
                label = "trashBg"
            )
            val trashBorder by animateColorAsState(
                targetValue = if (s.busy && isUninstall) Palette.Danger.copy(alpha = 0.55f) else Palette.Hairline,
                animationSpec = tween(220),
                label = "trashBorder"
            )
            val lockBg by animateColorAsState(
                targetValue = if (s.busy && !isUninstall) Palette.WarnBg else Palette.Well,
                animationSpec = tween(220),
                label = "lockBg"
            )
            val lockBorder by animateColorAsState(
                targetValue = if (s.busy && !isUninstall) Palette.Warn.copy(alpha = 0.55f) else Palette.Hairline,
                animationSpec = tween(220),
                label = "lockBorder"
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = trashBg,
                    border = BorderStroke(1.dp, trashBorder),
                    modifier = Modifier
                        .weight(1f)
                        .graphicsLayer { scaleX = trashScale; scaleY = trashScale }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AnimatedTrashIcon(
                            color = if (s.busy && isUninstall) Palette.Danger else Palette.TextSecondary,
                            lidAngleDeg = lidAngle
                        )
                        Text(
                            text = "Trash",
                            fontSize = 12.sp,
                            color = Palette.TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "$trashCount",
                            fontSize = 13.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium,
                            color = Palette.TextPrimary
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = lockBg,
                    border = BorderStroke(1.dp, lockBorder),
                    modifier = Modifier
                        .weight(1f)
                        .graphicsLayer { scaleX = lockScale; scaleY = lockScale }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AnimatedLockIcon(
                            color = if (s.busy && !isUninstall) Palette.Warn else Palette.TextSecondary,
                            shackleLiftFraction = shackleLift
                        )
                        Text(
                            text = "Locked",
                            fontSize = 12.sp,
                            color = Palette.TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "$lockedCount",
                            fontSize = 13.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium,
                            color = Palette.TextPrimary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ApplyScreen(s: UiState, vm: MainViewModel, tap: () -> Unit) {
    val failedWithFallback = s.logs.count { !it.success && it.fallbackAction != null }
    val smoothProgress by animateFloatAsState(
        targetValue = if (s.progressTotal > 0) (s.progressCurrent.toFloat() / s.progressTotal.toFloat()).coerceIn(0f, 1f) else 0f,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "applyProgress"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (s.progressTotal > 0) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LinearProgressIndicator(
                    progress = { smoothProgress },
                    color = Palette.Good,
                    trackColor = Palette.SurfaceRaised,
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp))
                )
                Text(
                    "${s.progressCurrent} / ${s.progressTotal} · ${s.status}",
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = Palette.TextSecondary
                )
            }
        }

        if (s.progressTotal > 0 || s.logs.isNotEmpty()) {
            ApplySortingStage(s)
        }

        if (s.dependencyKept.isNotEmpty()) {
            GroupedCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "Held back for safety (${s.dependencyKept.size})",
                        color = Palette.Warn,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    s.dependencyKept.take(5).forEach { (c, why) ->
                        Text("${c.displayName}: $why", fontSize = 11.sp, color = Palette.TextSecondary)
                    }
                }
            }
        }

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(s.logs) { e ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Palette.Surface,
                    border = BorderStroke(1.dp, Palette.Hairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (e.success) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = if (e.success) Palette.Good else Palette.Danger,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "${e.displayName} · ${e.action.label}${if (e.fallbackApplied) " (fallback)" else ""}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = Palette.TextPrimary
                            )
                            Text(e.message, fontSize = 11.sp, color = Palette.TextSecondary)
                        }
                    }
                }
            }
        }

        if (!s.busy && s.logs.isNotEmpty()) {
            if (failedWithFallback > 0) {
                OutlinePillButton(
                    text = "Apply fallback to $failedWithFallback refused",
                    onClick = { tap(); vm.applyFallbacksForFailed() },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinePillButton(
                    text = "Reboot phone",
                    onClick = { tap(); vm.rebootDevice() },
                    modifier = Modifier.weight(1f)
                )
                PrimaryPillButton(
                    text = "Measure report",
                    onClick = { tap(); vm.generateReport() },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun ReportScreen(s: UiState, vm: MainViewModel, tap: () -> Unit) {
    val rep = s.report
    if (rep == null) {
        Column(
            modifier = Modifier.fillMaxSize().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("No report yet. Apply changes then measure report.", color = Palette.TextSecondary, fontSize = 14.sp)
            PrimaryPillButton(
                text = "Measure report now",
                onClick = { tap(); vm.generateReport() },
                enabled = s.scan != null,
                modifier = Modifier.fillMaxWidth()
            )
        }
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            GroupedCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(rep.device.fullName, fontWeight = FontWeight.Medium, fontSize = 17.sp, color = Palette.TextPrimary)
                    Text("Android ${rep.device.release} · ${rep.device.skinName} ${rep.device.skinVersion}", color = Palette.TextSecondary, fontSize = 12.sp)
                    HorizontalDivider(color = Palette.Hairline)
                    MetricRow("Apps installed", "${rep.before.totalPackages}", "${rep.after.totalPackages}", "${rep.after.totalPackages - rep.before.totalPackages}")
                    MetricRow("System apps", "${rep.before.systemPackages}", "${rep.after.systemPackages}", "${rep.after.systemPackages - rep.before.systemPackages}")
                    MetricRow("Downloaded apps", "${rep.before.downloadedPackages}", "${rep.after.downloadedPackages}", "${rep.after.downloadedPackages - rep.before.downloadedPackages}")
                    MetricRow("Disabled apps", "${rep.before.disabledPackages}", "${rep.after.disabledPackages}", "${rep.after.disabledPackages - rep.before.disabledPackages}")
                    MetricRow("Storage used", rep.before.dataUsedMb?.let { "${it}M" } ?: "n/a", rep.after.dataUsedMb?.let { "${it}M" } ?: "n/a", "—")
                    MetricRow("Storage free", rep.before.dataFreeMb?.let { "${it}M" } ?: "n/a", rep.after.dataFreeMb?.let { "${it}M" } ?: "n/a", "—")
                    MetricRow("Removed PSS RAM", "%.1fM".format(rep.removedPssMb), "0M", "-%.1fM".format(rep.removedPssMb))
                    MetricRow("Used RAM", rep.before.usedRamMb?.let { "${it}M" } ?: "n/a", rep.after.usedRamMb?.let { "${it}M" } ?: "n/a", "—")
                }
            }
        }

        if (rep.reEnabledAfterBoot.isNotEmpty()) {
            item {
                GroupedCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Re-enabled by OS after boot", color = Palette.Warn, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                        rep.reEnabledAfterBoot.forEach { Text(it, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Palette.TextSecondary) }
                    }
                }
            }
        }

        item { SectionLabel("Exports") }

        item {
            GroupedCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinePillButton(text = "rollback.sh", onClick = { tap(); vm.shareExport("rollback.sh") }, modifier = Modifier.weight(1f))
                        OutlinePillButton(text = "rollback.bat", onClick = { tap(); vm.shareExport("rollback.bat") }, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinePillButton(text = "removal_log.csv", onClick = { tap(); vm.shareExport("removal_log.csv") }, modifier = Modifier.weight(1f))
                        OutlinePillButton(text = "report.md", onClick = { tap(); vm.shareExport("report.md") }, modifier = Modifier.weight(1f))
                    }
                    Text(
                        "When finished, turn off Wireless debugging, USB debugging, and Developer options.",
                        fontSize = 12.sp,
                        color = Palette.Good
                    )
                }
            }
        }
    }
}

private fun activeDeviceLabel(s: UiState): String {
    s.device?.let { d ->
        val lbl = "${d.brand} ${d.model}".trim()
        if (lbl.isNotBlank()) return lbl
    }
    val active = s.savedDevices.firstOrNull { it.id == s.activeDeviceId } ?: s.savedDevices.firstOrNull()
    val name = active?.name?.trim().orEmpty()
    return if (name.equals("This phone", true) || name.equals("Remote phone", true) || name.startsWith("Phone (", true)) {
        ""
    } else name
}

private fun scopedSwitchedOff(s: UiState): List<RevertRecord> {
    val label = activeDeviceLabel(s)
    if (label.isBlank()) return s.revertHistory
    return s.revertHistory.filter { it.deviceLabel.equals(label, ignoreCase = true) }
}

@Composable
private fun SwitchedOffScreen(s: UiState, vm: MainViewModel, tap: () -> Unit) {
    var searchQuery by remember { mutableStateOf("") }
    val deviceLabel = activeDeviceLabel(s)
    val deviceRecords = scopedSwitchedOff(s)
    val filtered = if (searchQuery.isBlank()) {
        deviceRecords
    } else {
        deviceRecords.filter {
            it.displayName.contains(searchQuery, ignoreCase = true) ||
                it.packageName.contains(searchQuery, ignoreCase = true)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    text = if (deviceLabel.isNotBlank()) "Switched off (${deviceRecords.size})" else "Switched off",
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Medium,
                    color = Palette.TextPrimary,
                    letterSpacing = (-0.5).sp
                )
            }
            item {
                Text(
                    text = if (s.isConnected) {
                        val scope = if (deviceLabel.isNotBlank()) "Showing apps for $deviceLabel. " else ""
                        "${scope}Put any app back individually over ADB. Downloaded-type (†) apps must be reinstalled from Google Play."
                    } else {
                        val scope = if (deviceLabel.isNotBlank()) "Showing saved apps for $deviceLabel. " else ""
                        "${scope}Connect to your phone first to put apps back."
                    },
                    fontSize = 14.sp,
                    color = if (s.isConnected) Palette.TextSecondary else Palette.Warn,
                    lineHeight = 20.sp
                )
            }

            if (deviceRecords.isNotEmpty()) {
                item {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search app name or package", fontSize = 13.sp) },
                        leadingIcon = { Icon(Icons.Rounded.Search, null, tint = Palette.TextMuted, modifier = Modifier.size(18.dp)) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Rounded.Close, "Clear search", tint = Palette.TextMuted, modifier = Modifier.size(16.dp))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (s.revertLogs.isNotEmpty()) {
                item {
                    MonoWell(
                        text = s.revertLogs.take(6).joinToString("\n"),
                        maxLines = 8
                    )
                }
            }

            if (filtered.isEmpty()) {
                item {
                    Text(
                        when {
                            searchQuery.isNotBlank() -> "No switched-off apps match \"$searchQuery\"."
                            deviceLabel.isNotBlank() -> "No switched-off apps saved for $deviceLabel."
                            else -> "No switched-off apps saved yet."
                        },
                        fontSize = 13.sp,
                        color = Palette.TextMuted,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            } else {
                items(filtered, key = { it.id }) { rec ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Palette.Surface,
                        border = BorderStroke(1.dp, Palette.Hairline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    "${rec.displayName} · ${rec.actionLabel}",
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp,
                                    color = Palette.TextPrimary
                                )
                                Text(rec.packageName, fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = Palette.TextMuted)
                                Text(
                                    "${rec.timestamp}${if (rec.deviceLabel.isNotBlank()) " · ${rec.deviceLabel}" else ""}",
                                    fontSize = 11.sp,
                                    color = Palette.TextSecondary
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            OutlinePillButton(
                                text = "Put back",
                                onClick = { tap(); vm.revertOne(rec) },
                                enabled = !s.busy && s.isConnected
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RevertScreen(s: UiState, vm: MainViewModel, tap: () -> Unit) {
    var showUndoConfirm by remember { mutableStateOf(false) }
    val zipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            vm.exportRestoreZip(uri)
        }
    }
    val savedLabel = s.revertHistory.firstOrNull()?.timestamp ?: ""

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Restore point",
            fontSize = 30.sp,
            fontWeight = FontWeight.Medium,
            color = Palette.TextPrimary,
            letterSpacing = (-0.5).sp
        )
        Text(
            text = if (savedLabel.isNotBlank()) "Saved $savedLabel" else "No restore point saved yet",
            fontSize = 14.sp,
            color = Palette.TextSecondary
        )

        GroupedCard {
            ChevronRow(
                title = "Undo everything",
                subtitle = if (savedLabel.isNotBlank()) {
                    "Put the phone back to how it was on $savedLabel"
                } else {
                    "No saved actions to undo yet"
                },
                onClick = {
                    tap()
                    if (s.revertHistory.isEmpty()) return@ChevronRow
                    if (!s.isConnected) {
                        vm.openLeftoversCheck()
                    } else {
                        showUndoConfirm = true
                    }
                }
            )
            CardDivider()
            ChevronRow(
                title = "Save a copy",
                subtitle = "Saves a zip file to a place you choose.",
                onClick = {
                    tap()
                    val stamp = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
                    zipLauncher.launch("cleanphone-restore-$stamp.zip")
                }
            )
        }

        if (s.revertHistory.isNotEmpty()) {
            GroupedCard {
                ChevronRow(
                    title = "View switched-off apps (${s.revertHistory.size})",
                    subtitle = "Put back individual apps instead of everything",
                    onClick = {
                        tap()
                        vm.goToStep(WizardStep.SWITCHED_OFF)
                    }
                )
            }
        }

        if (s.status.isNotBlank() && s.status.startsWith("Saved restore point")) {
            Text(s.status, fontSize = 12.sp, color = Palette.Good)
        }

        if (s.revertLogs.isNotEmpty()) {
            SectionLabel("Last restore log")
            MonoWell(
                text = s.revertLogs.take(10).joinToString("\n"),
                maxLines = 12
            )
        }
    }

    if (showUndoConfirm) {
        AlertDialog(
            onDismissRequest = { showUndoConfirm = false },
            containerColor = Palette.Surface,
            titleContentColor = Palette.TextPrimary,
            textContentColor = Palette.TextSecondary,
            title = { Text("Undo everything?", fontSize = 18.sp, fontWeight = FontWeight.Medium) },
            text = {
                Text(
                    "Reverts all ${s.revertHistory.size} saved change(s) over ADB. Downloaded-type (†) apps still need to be reinstalled from Google Play.",
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            },
            dismissButton = {
                TextButton(onClick = { showUndoConfirm = false }) {
                    Text("Cancel", color = Palette.TextSecondary)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        tap()
                        showUndoConfirm = false
                        vm.revertAll()
                    }
                ) {
                    Text("Undo everything", color = Palette.TextPrimary, fontWeight = FontWeight.Medium)
                }
            }
        )
    }
}

@Composable
private fun MetricRow(label: String, before: String, after: String, delta: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, fontSize = 12.sp, color = Palette.TextSecondary, modifier = Modifier.weight(1.6f))
        Text(before, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Palette.TextPrimary, modifier = Modifier.weight(0.8f))
        Text(after, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Palette.TextPrimary, modifier = Modifier.weight(0.8f))
        Text(delta, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Palette.Good, modifier = Modifier.weight(0.7f))
    }
}
