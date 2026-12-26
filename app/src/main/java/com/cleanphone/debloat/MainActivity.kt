package com.cleanphone.debloat

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.graphics.Color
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
    BackHandler(enabled = s.step != WizardStep.HOME) {
        tap()
        vm.navigateBack()
    }

    val statusLabel = when {
        s.isConnected && s.device != null -> "${s.device.fullName} · Connected"
        s.isConnected -> "Phone · Connected"
        s.pairedHosts.isNotEmpty() -> "Phone · Debugging off"
        else -> "Phone · Offline"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Background)
            .systemBarsPadding()
    ) {
        // Top chrome varies cleanly between Home, Settings, and inner tool screens
        when (s.step) {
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

            WizardStep.SETTINGS, WizardStep.PROBLEM_REPORT -> {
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
        if (!s.isConnected && s.step != WizardStep.HOME && s.step != WizardStep.CONNECT && s.step != WizardStep.SETTINGS && s.step != WizardStep.PROBLEM_REPORT) {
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
                WizardStep.HOME -> HomeScreen(s, vm, tap)
                WizardStep.CONNECT -> ConnectScreen(s, vm, tap)
                WizardStep.SCAN -> ScanScreen(s, vm, tap)
                WizardStep.REVIEW -> ReviewScreen(s, vm, tap)
                WizardStep.APPLY -> ApplyScreen(s, vm, tap)
                WizardStep.REPORT -> ReportScreen(s, vm, tap)
                WizardStep.REVERT -> RevertScreen(s, vm, tap)
                WizardStep.SETTINGS -> SettingsScreen(s, vm, tap)
                WizardStep.PROBLEM_REPORT -> ProblemReportScreen(s, vm, tap)
            }
        }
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
    WizardStep.HOME -> "CleanPhone"
    WizardStep.CONNECT -> "Connect"
    WizardStep.SCAN -> "Phone scan"
    WizardStep.REVIEW -> "Review apps"
    WizardStep.APPLY -> "Applying changes"
    WizardStep.REPORT -> "Report"
    WizardStep.REVERT -> "Restore point"
    WizardStep.SETTINGS -> "App settings"
    WizardStep.PROBLEM_REPORT -> "Report a problem"
}

@Composable
private fun HomeScreen(s: UiState, vm: MainViewModel, tap: () -> Unit) {
    val deviceTitle = s.device?.fullName ?: if (s.mode == ConnectionMode.THIS_PHONE) "This phone" else "Remote phone"
    val deviceMeta = when {
        s.scan != null && s.lastCheckedLabel.isNotBlank() ->
            "Checked ${s.lastCheckedLabel} · ${s.candidates.size} items"
        s.lastCheckedLabel.isNotBlank() -> "Checked ${s.lastCheckedLabel}"
        s.isConnected -> "Ready to scan"
        s.pairedHosts.isNotEmpty() -> "Paired · enable Wireless debugging to connect"
        else -> "Connect over Wireless debugging or Wi-Fi ADB"
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Text(
                text = "CleanPhone",
                fontSize = 30.sp,
                fontWeight = FontWeight.Medium,
                color = Palette.TextPrimary,
                letterSpacing = (-0.5).sp
            )
        }

        // Hero Device Frame Card (reference image 2 layout, quiet graphite craft)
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
                            .height(148.dp)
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
                            } else {
                                Text(
                                    text = if (s.isConnected) "ADB session active" else "No active session",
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
                        OutlinePillButton(
                            text = if (s.isConnected) "Manage" else "Connect",
                            onClick = {
                                tap()
                                vm.goToStep(WizardStep.CONNECT)
                            }
                        )
                    }
                }
            }
        }

        // Primary CTA pill (matches quiet tonal pill feel from reference image 2)
        item {
            PrimaryPillButton(
                text = when {
                    !s.isConnected -> "Connect phone"
                    s.scan == null -> "Scan phone"
                    else -> "Run scan again"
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

        // Grouped action rows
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
                    title = "High storage and RAM",
                    subtitle = if (s.scan != null) "Inspect largest apps and background memory" else "Measured during scan",
                    onClick = {
                        tap()
                        vm.goToStep(if (s.scan != null) WizardStep.REVIEW else if (s.isConnected) WizardStep.SCAN else WizardStep.CONNECT)
                    }
                )
                CardDivider()
                ChevronRow(
                    title = "Restore point (${s.revertHistory.size})",
                    subtitle = if (s.revertHistory.isEmpty()) "No saved actions yet" else "Undo any previous change",
                    onClick = {
                        tap()
                        vm.goToStep(WizardStep.REVERT)
                    }
                )
                CardDivider()
                ChevronRow(
                    title = "Report",
                    subtitle = if (s.report != null) "Before and after summary ready" else "Measured after applying changes",
                    onClick = {
                        tap()
                        vm.goToStep(if (s.report != null) WizardStep.REPORT else if (s.scan != null) WizardStep.APPLY else WizardStep.CONNECT)
                    }
                )
                CardDivider()
                ChevronRow(
                    title = "App settings",
                    subtitle = "Haptics, screen wake, phone key",
                    onClick = {
                        tap()
                        vm.openSettings()
                    }
                )
            }
        }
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
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Text("Version 1.0.0", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Palette.TextPrimary)
                }
                CardDivider()
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Bundled database", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Palette.TextPrimary)
                    MonoWell("uad_lists.json · Universal Android Debloater NG")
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
                    LicenceRow("libadb-android 3.1.1", "MuntashirAkon · GPL-3.0 / Apache-2.0")
                    CardDivider()
                    LicenceRow("Universal Android Debloater NG", "uad_lists.json · GPL-3.0")
                    CardDivider()
                    LicenceRow("BouncyCastle 1.81", "MIT Licence")
                    CardDivider()
                    LicenceRow("Conscrypt 2.5.3", "Apache-2.0")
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
                    "Nothing leaves your phone on its own. CleanPhone connects directly to your phone or another phone on your local Wi-Fi over ADB.",
                    fontSize = 14.sp,
                    color = Palette.TextSecondary,
                    lineHeight = 20.sp
                )
                Text(
                    "The bundled UAD-ng database stays offline inside the app. Your ADB key, paired devices, restore history, and exports are stored only in app-private storage.",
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
                            vm.sharePlainText("CleanPhone connection details", details)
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
                vm.sharePlainText("CleanPhone problem report", report)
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
                    }
                    Text(
                        if (s.mode == ConnectionMode.THIS_PHONE)
                            "Android 11+: Developer options → Wireless debugging → Pair device with pairing code (use split-screen)."
                        else
                            "Keep both phones on the same Wi-Fi. Enable Wireless debugging on the target phone.",
                        fontSize = 12.sp,
                        color = Palette.TextSecondary,
                        lineHeight = 17.sp
                    )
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
        it.group == s.activeGroup &&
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
    var showTopConsumers by remember { mutableStateOf(false) }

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
        Column(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "${scan.device.fullName} · ${scan.before.totalPackages} apps · ${scan.protectedPackages.size} protected",
                fontSize = 12.sp,
                color = Palette.TextSecondary
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(CandidateGroup.entries) { g ->
                    val count = s.candidates.count { it.group == g }
                    val sel = s.candidates.count { it.group == g && it.selected }
                    FilterChip(
                        selected = s.activeGroup == g,
                        onClick = { tap(); vm.setActiveGroup(g) },
                        label = { Text("${g.label} ($sel/$count)", fontSize = 11.sp) }
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = s.searchQuery,
                    onValueChange = vm::updateSearch,
                    placeholder = { Text("Search name or package", fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, tint = Palette.TextMuted, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (s.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { vm.updateSearch("") }) {
                                Icon(Icons.Rounded.Close, "Clear search", tint = Palette.TextMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { tap(); vm.setGroupSelection(s.activeGroup, true) }) {
                    Text("All", color = Palette.TextPrimary, fontSize = 12.sp)
                }
                TextButton(onClick = { tap(); vm.setGroupSelection(s.activeGroup, false) }) {
                    Text("None", color = Palette.TextMuted, fontSize = 12.sp)
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                item { Text("Sort:", fontSize = 11.sp, color = Palette.TextMuted) }
                items(SortMode.entries) { m ->
                    FilterChip(
                        selected = s.sortMode == m,
                        onClick = { tap(); vm.setSortMode(m) },
                        label = { Text(m.label, fontSize = 11.sp) }
                    )
                }
                item {
                    Spacer(Modifier.width(4.dp))
                    Text("If refused:", fontSize = 11.sp, color = Palette.TextMuted)
                }
                items(RefusalPolicy.entries) { p ->
                    FilterChip(
                        selected = s.refusalPolicy == p,
                        onClick = { tap(); vm.setRefusalPolicy(p) },
                        label = { Text(p.label, fontSize = 11.sp) }
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // High storage & RAM expandable card
            item {
                GroupedCard(modifier = Modifier.clickable { tap(); showTopConsumers = !showTopConsumers }) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.Storage, null, tint = Palette.TextSecondary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "High storage and RAM apps",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = Palette.TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = if (showTopConsumers) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = if (showTopConsumers) "Collapse" else "Expand",
                                tint = Palette.TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        if (showTopConsumers) {
                            Text("Top by storage (app + data + cache)", fontSize = 11.sp, color = Palette.TextMuted)
                            if (topStorage.isEmpty()) {
                                Text("Per-app storage sizes not reported by this Android version.", fontSize = 11.sp, color = Palette.TextSecondary)
                            } else {
                                topStorage.forEach { (pkg, bytes) ->
                                    Row(modifier = Modifier.fillMaxWidth()) {
                                        Text(pkg, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Spacer(Modifier.width(8.dp))
                                        Text(formatBytesMb(bytes), fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = Palette.Warn)
                                    }
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text("Top by active RAM (PSS)", fontSize = 11.sp, color = Palette.TextMuted)
                            if (topRam.isEmpty()) {
                                Text("No per-app RAM entries reported.", fontSize = 11.sp, color = Palette.TextSecondary)
                            } else {
                                topRam.forEach { (pkg, kb) ->
                                    Row(modifier = Modifier.fillMaxWidth()) {
                                        Text(pkg, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Spacer(Modifier.width(8.dp))
                                        Text(formatRamMb(kb), fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = Palette.Info)
                                    }
                                }
                            }
                        } else {
                            val hint = when {
                                topStorage.isNotEmpty() -> "Largest: ${topStorage.first().key.substringAfterLast('.')} (${formatBytesMb(topStorage.first().value)})"
                                topRam.isNotEmpty() -> "Highest RAM: ${topRam.first().key.substringAfterLast('.')} (${formatRamMb(topRam.first().value)})"
                                else -> "Tap to inspect top consumers"
                            }
                            Text(hint, fontSize = 11.sp, color = Palette.TextSecondary)
                        }
                    }
                }
            }

            if (filtered.isEmpty()) {
                item {
                    Text(
                        "No items in this category.",
                        color = Palette.TextMuted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            items(filtered, key = { it.packageName }) { c ->
                var expanded by remember(c.packageName) { mutableStateOf(false) }
                var hasOverflow by remember(c.packageName, c.description) { mutableStateOf(false) }
                val (recLabel, recColor, recBg) = when (c.group) {
                    CandidateGroup.GROUP_A, CandidateGroup.GROUP_B_RECOMMENDED ->
                        Triple("Recommended to remove", Palette.Good, Palette.GoodBg)
                    CandidateGroup.GROUP_B_ADVANCED, CandidateGroup.GROUP_C ->
                        Triple("Optional — review first", Palette.Warn, Palette.WarnBg)
                    CandidateGroup.GROUP_B_EXPERT ->
                        Triple("Not recommended", Palette.Danger, Palette.DangerBg)
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Palette.Surface,
                    border = BorderStroke(1.dp, if (c.selected) Palette.HairlineStrong else Palette.Hairline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { tap(); vm.toggleCandidate(c.packageName) }
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                        Checkbox(
                            checked = c.selected,
                            onCheckedChange = { tap(); vm.toggleCandidate(c.packageName) },
                            colors = CheckboxDefaults.colors(
                                checkedColor = Palette.ActionBg,
                                checkmarkColor = Palette.ActionFg,
                                uncheckedColor = Palette.TextMuted
                            )
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "${c.displayName}${if (c.isDownloadedType) " †" else ""}",
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp,
                                    color = Palette.TextPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                SubtleBadge(
                                    text = c.action.label,
                                    fg = Palette.TextSecondary,
                                    bg = Palette.SurfaceRaised
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                SubtleBadge(text = recLabel, fg = recColor, bg = recBg)
                                if (c.sizeBytes > 0L) {
                                    SubtleBadge(text = formatBytesMb(c.sizeBytes), fg = Palette.Warn, bg = Palette.WarnBg)
                                }
                                if (c.ramKb > 0L) {
                                    SubtleBadge(text = "${formatRamMb(c.ramKb)} RAM", fg = Palette.Info, bg = Palette.InfoBg)
                                }
                            }
                            Text(c.packageName, fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = Palette.TextMuted)
                            Text(
                                text = c.description,
                                fontSize = 12.sp,
                                color = Palette.TextSecondary,
                                lineHeight = 17.sp,
                                maxLines = if (expanded) Int.MAX_VALUE else 2,
                                overflow = if (expanded) TextOverflow.Clip else TextOverflow.Ellipsis,
                                onTextLayout = { layout ->
                                    if (!expanded && layout.hasVisualOverflow) hasOverflow = true
                                }
                            )
                            if (hasOverflow || expanded || c.description.length > 90) {
                                Text(
                                    text = if (expanded) "Show less" else "Show more",
                                    fontSize = 11.sp,
                                    color = Palette.TextPrimary,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .clickable { tap(); expanded = !expanded }
                                        .padding(vertical = 2.dp)
                                )
                            }
                            Text(
                                "${c.source}${if (c.isAlreadyOff) " · already off" else ""}${if (c.isPartnerPreload) " · partner preload" else ""} · Lose: ${c.whatYouLose}",
                                fontSize = 11.sp,
                                color = Palette.TextMuted
                            )
                            c.warning?.let {
                                Text(it, fontSize = 11.sp, color = Palette.Warn)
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
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "$totalSelected selected",
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    color = Palette.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                PrimaryPillButton(
                    text = "Approve and apply",
                    onClick = { tap(); vm.applySelected() },
                    enabled = !s.busy && totalSelected > 0
                )
            }
        }
    }
}

@Composable
private fun ApplyScreen(s: UiState, vm: MainViewModel, tap: () -> Unit) {
    val failedWithFallback = s.logs.count { !it.success && it.fallbackAction != null }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (s.progressTotal > 0) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LinearProgressIndicator(
                    progress = { (s.progressCurrent.toFloat() / s.progressTotal.toFloat()).coerceIn(0f, 1f) },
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

@Composable
private fun RevertScreen(s: UiState, vm: MainViewModel, tap: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                GroupedCard {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (s.isConnected) "Undo saved actions over ADB, newest first."
                            else "Connect to your phone first to run revert commands.",
                            fontSize = 13.sp,
                            color = if (s.isConnected) Palette.TextSecondary else Palette.Warn
                        )
                        Text(
                            "Downloaded-type (†) apps cannot be restored by ADB — reinstall them from Google Play.",
                            fontSize = 12.sp,
                            color = Palette.TextMuted
                        )
                        if (s.revertHistory.isNotEmpty()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinePillButton(text = "rollback.sh", onClick = { tap(); vm.shareExport("rollback.sh") }, modifier = Modifier.weight(1f))
                                OutlinePillButton(text = "rollback.bat", onClick = { tap(); vm.shareExport("rollback.bat") }, modifier = Modifier.weight(1f))
                            }
                        }
                    }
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

            if (s.revertHistory.isEmpty()) {
                item {
                    Text(
                        "No saved reversible changes yet.",
                        fontSize = 13.sp,
                        color = Palette.TextMuted,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            } else {
                items(s.revertHistory, key = { it.id }) { rec ->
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
                                text = "Revert",
                                onClick = { tap(); vm.revertOne(rec) },
                                enabled = !s.busy && s.isConnected
                            )
                        }
                    }
                }
            }
        }

        if (s.revertHistory.isNotEmpty()) {
            Surface(
                color = Palette.Surface,
                border = BorderStroke(1.dp, Palette.Hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${s.revertHistory.size} saved",
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp,
                        color = Palette.TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    PrimaryPillButton(
                        text = "Revert all",
                        onClick = { tap(); vm.revertAll() },
                        enabled = !s.busy && s.isConnected
                    )
                }
            }
        }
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
