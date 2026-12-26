package com.cleanphone.debloat

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val BgDark = Color(0xFF0B1120)
private val CardDark = Color(0xFF151E32)
private val Accent = Color(0xFF22C55E)
private val Warn = Color(0xFFF59E0B)
private val Err = Color(0xFFEF4444)
private val Muted = Color(0xFF94A3B8)

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = BgDark,
                    surface = CardDark,
                    primary = Accent,
                    secondary = Color(0xFF38BDF8),
                    error = Err,
                    onBackground = Color.White,
                    onSurface = Color.White
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = BgDark) {
                    CleanPhoneApp(vm)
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
private fun CleanPhoneApp(vm: MainViewModel) {
    val s by vm.ui.collectAsState()

    Column(modifier = Modifier.fillMaxSize().systemBarsPadding()) {
        // Header
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("CleanPhone", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.weight(1f))
                Text(
                    if (s.isConnected) "ADB Connected" else "Offline",
                    fontSize = 12.sp,
                    color = if (s.isConnected) Accent else Muted,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(8.dp))
            StepTabs(s.step) { target ->
                if (target == WizardStep.CONNECT || target == WizardStep.REVERT || s.isConnected || s.scan != null || s.report != null) {
                    vm.goToStep(target)
                }
            }
        }

        if (!s.isConnected && s.step != WizardStep.CONNECT) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF3B2F0B)),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "ADB disconnected in background",
                        color = Warn,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = vm::reconnect, enabled = !s.busy) {
                        Text("Reconnect", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        if (s.error != null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF3B1219)),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(s.error ?: "", color = Color(0xFFFCA5A5), fontSize = 13.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = vm::clearError) { Text("OK", color = Color.White) }
                }
            }
        }

        if (s.busy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        }

        Text(
            s.status,
            fontSize = 12.sp,
            color = Muted,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (s.step) {
                WizardStep.CONNECT -> ConnectScreen(s, vm)
                WizardStep.SCAN -> ScanScreen(s, vm)
                WizardStep.REVIEW -> ReviewScreen(s, vm)
                WizardStep.APPLY -> ApplyScreen(s, vm)
                WizardStep.REPORT -> ReportScreen(s, vm)
                WizardStep.REVERT -> RevertScreen(s, vm)
            }
        }
    }
}

@Composable
private fun StepTabs(current: WizardStep, onClick: (WizardStep) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(WizardStep.entries) { step ->
            val active = step == current
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = if (active) Accent else CardDark,
                modifier = Modifier.clickable { onClick(step) }
            ) {
                Text(
                    text = step.name.lowercase().replaceFirstChar { it.uppercase() },
                    color = if (active) Color(0xFF052E16) else Muted,
                    fontSize = 12.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun ConnectScreen(s: UiState, vm: MainViewModel) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = CardDark)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Connection Mode", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = s.mode == ConnectionMode.THIS_PHONE,
                            onClick = { vm.setMode(ConnectionMode.THIS_PHONE) },
                            label = { Text("This Phone (Wireless)") }
                        )
                        FilterChip(
                            selected = s.mode == ConnectionMode.ANOTHER_PHONE,
                            onClick = { vm.setMode(ConnectionMode.ANOTHER_PHONE) },
                            label = { Text("Another Phone (Wi-Fi)") }
                        )
                    }
                    Text(
                        if (s.mode == ConnectionMode.THIS_PHONE)
                            "Android 11+: Developer options → Wireless debugging → Pair device with pairing code (use split-screen so the code stays visible)."
                        else
                            "Both phones on same Wi-Fi. On target phone enable Wireless debugging (TLS pairing) or TCP/IP port 5555.",
                        fontSize = 12.sp,
                        color = Muted
                    )
                }
            }
        }

        if (s.mode == ConnectionMode.THIS_PHONE) {
            item {
                Button(
                    onClick = vm::autoConnectLocal,
                    enabled = !s.busy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Auto-Connect (Already Paired)")
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = vm::startDiscovery, modifier = Modifier.weight(1f)) {
                    Text("Discover Wi-Fi ADB")
                }
                OutlinedButton(onClick = vm::stopDiscovery, modifier = Modifier.weight(1f)) {
                    Text("Stop Scan")
                }
            }
        }

        if (s.discovered.isNotEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = CardDark)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Discovered Endpoints", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        s.discovered.forEach { ep ->
                            val kind = if (ep.serviceType.contains("pairing")) "PAIR" else "CONNECT"
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { vm.pickEndpoint(ep) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("[$kind]", color = if (kind == "PAIR") Warn else Accent, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                Spacer(Modifier.width(8.dp))
                                Text("${ep.host}:${ep.port}", fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                                Spacer(Modifier.weight(1f))
                                Text(ep.name.take(18), fontSize = 11.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }

        if (!s.showPairing) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = CardDark)) {
                    Row(
                        modifier = Modifier.padding(14.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Already paired", color = Accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text("Saved: ${s.host.ifBlank { "tap Discover Wi-Fi ADB" }}", fontSize = 11.sp, color = Muted)
                        }
                        TextButton(onClick = vm::toggleShowPairing) {
                            Text("Pair new / re-pair")
                        }
                    }
                }
            }
        } else {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = CardDark)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("1. Wireless Debugging Pairing (first time)", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    OutlinedTextField(
                        value = s.host, onValueChange = vm::updateHost,
                        label = { Text("IP Address") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = s.pairPort, onValueChange = vm::updatePairPort,
                            label = { Text("Pairing Port") }, singleLine = true, modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = s.pairCode, onValueChange = vm::updatePairCode,
                            label = { Text("6-Digit Code") }, singleLine = true, modifier = Modifier.weight(1f)
                        )
                    }
                    Button(
                        onClick = vm::pairAndOptionallyConnect,
                        enabled = !s.busy,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Pair Device") }
                }
            }
        }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = CardDark)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Connect (Wireless Port or 5555)", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    if (!s.showPairing) {
                        OutlinedTextField(
                            value = s.host, onValueChange = vm::updateHost,
                            label = { Text("IP Address") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                        )
                    }
                    OutlinedTextField(
                        value = s.connectPort, onValueChange = vm::updateConnectPort,
                        label = { Text("Connect Port (blank = 5555)") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = vm::connectDirect,
                        enabled = !s.busy,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Connect & Scan") }
                }
            }
        }
    }
}

@Composable
private fun ScanScreen(s: UiState, vm: MainViewModel) {
    val doneCount = s.scanSteps.count { it.state == ScanStepState.DONE }
    val totalCount = s.scanSteps.size.coerceAtLeast(1)
    val frac = doneCount.toFloat() / totalCount.toFloat()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = CardDark), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            if (s.busy) "Scanning phone ($doneCount/$totalCount)" else "Phone Scan",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "${s.scanElapsedSec}s • est. ~10–15s",
                            fontSize = 11.sp,
                            color = Muted
                        )
                    }
                    LinearProgressIndicator(
                        progress = { if (doneCount == 0 && s.busy) 0.06f else frac },
                        modifier = Modifier.fillMaxWidth()
                    )
                    s.device?.let { d ->
                        Spacer(Modifier.height(2.dp))
                        Text("${d.fullName} • Android ${d.release} (${d.skinName} ${d.skinVersion})", fontSize = 12.sp, color = Accent)
                        Text(d.limitsNote, fontSize = 11.sp, color = Warn)
                    }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = CardDark), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Live Progress", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    s.scanSteps.forEach { st ->
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            when (st.state) {
                                ScanStepState.RUNNING -> CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp).padding(top = 2.dp),
                                    strokeWidth = 2.dp,
                                    color = Accent
                                )
                                ScanStepState.DONE -> Text("✓", color = Accent, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.width(16.dp))
                                ScanStepState.FAILED -> Text("✕", color = Err, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.width(16.dp))
                                ScanStepState.PENDING -> Text("○", color = Muted, fontSize = 14.sp, modifier = Modifier.width(16.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "${st.id}. ${st.title}",
                                        fontSize = 13.sp,
                                        color = if (st.state == ScanStepState.PENDING) Muted else Color.White,
                                        fontWeight = if (st.state == ScanStepState.RUNNING) FontWeight.SemiBold else FontWeight.Normal,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        st.durationMs?.let { "${"%.1f".format(it / 1000.0)}s" } ?: st.estimate,
                                        fontSize = 11.sp,
                                        color = if (st.state == ScanStepState.DONE) Accent else Muted,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                                if (st.detail.isNotBlank()) {
                                    Text(st.detail, fontSize = 11.sp, color = Muted, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (s.scanLogs.isNotEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF0D1424)), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("What's happening now", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Muted)
                        s.scanLogs.takeLast(6).forEach { line ->
                            Text(
                                line,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = if (line.startsWith("✓")) Accent else Color(0xFFCBD5E1)
                            )
                        }
                    }
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (s.busy) {
                    OutlinedButton(onClick = vm::cancelScan, modifier = Modifier.fillMaxWidth()) {
                        Text("Cancel Scan")
                    }
                } else {
                    Button(onClick = vm::runScan, enabled = s.isConnected, modifier = Modifier.fillMaxWidth()) {
                        Text(if (s.scan == null) "Run Full Scan" else "Re-Scan")
                    }
                }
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
private fun ReviewScreen(s: UiState, vm: MainViewModel) {
    val scan = s.scan ?: return
    val baseFiltered = s.candidates.filter {
        it.group == s.activeGroup &&
            (s.searchQuery.isBlank() || it.displayName.contains(s.searchQuery, true) || it.packageName.contains(s.searchQuery, true) || it.description.contains(s.searchQuery, true))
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
        Column(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "${scan.device.fullName} • ${scan.before.totalPackages} apps • ${scan.protectedPackages.size} protected",
                fontSize = 12.sp, color = Muted
            )
            Text(scan.glanceCheckedNote, fontSize = 11.sp, color = Accent, maxLines = 2, overflow = TextOverflow.Ellipsis)

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(CandidateGroup.entries) { g ->
                    val count = s.candidates.count { it.group == g }
                    val sel = s.candidates.count { it.group == g && it.selected }
                    FilterChip(
                        selected = s.activeGroup == g,
                        onClick = { vm.setActiveGroup(g) },
                        label = {
                            Text("${g.label} ($sel/$count)", fontSize = 11.sp)
                        }
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = s.searchQuery,
                    onValueChange = vm::updateSearch,
                    placeholder = { Text("Search by app name or package...", fontSize = 12.sp) },
                    trailingIcon = {
                        if (s.searchQuery.isNotEmpty()) {
                            TextButton(onClick = { vm.updateSearch("") }) {
                                Text("×", color = Muted, fontSize = 16.sp)
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { vm.setGroupSelection(s.activeGroup, true) }) { Text("All") }
                TextButton(onClick = { vm.setGroupSelection(s.activeGroup, false) }) { Text("None") }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                item { Text("Sort:", fontSize = 11.sp, color = Muted) }
                items(SortMode.entries) { m ->
                    FilterChip(
                        selected = s.sortMode == m,
                        onClick = { vm.setSortMode(m) },
                        label = { Text(m.label, fontSize = 11.sp) }
                    )
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                item { Text("If refused:", fontSize = 11.sp, color = Muted) }
                items(RefusalPolicy.entries) { p ->
                    FilterChip(
                        selected = s.refusalPolicy == p,
                        onClick = { vm.setRefusalPolicy(p) },
                        label = { Text(p.label, fontSize = 11.sp) }
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF10192C)),
                    modifier = Modifier.fillMaxWidth().clickable { showTopConsumers = !showTopConsumers }
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                "High Storage & RAM Apps",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF38BDF8),
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                if (showTopConsumers) "Hide ▲" else "Show ▼",
                                fontSize = 11.sp,
                                color = Muted
                            )
                        }
                        if (showTopConsumers) {
                            Text("Top by storage (app + data + cache):", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Muted)
                            if (topStorage.isEmpty()) {
                                Text("Per-app storage sizes not reported by this Android version (diskstats).", fontSize = 11.sp, color = Muted)
                            } else {
                                topStorage.forEach { (pkg, bytes) ->
                                    Row(modifier = Modifier.fillMaxWidth()) {
                                        Text(pkg, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = Color(0xFFE2E8F0), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Spacer(Modifier.width(8.dp))
                                        Text(formatBytesMb(bytes), fontSize = 11.sp, color = Warn, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text("Top by RAM currently used (PSS):", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Muted)
                            if (topRam.isEmpty()) {
                                Text("No per-app RAM entries reported.", fontSize = 11.sp, color = Muted)
                            } else {
                                topRam.forEach { (pkg, kb) ->
                                    Row(modifier = Modifier.fillMaxWidth()) {
                                        Text(pkg, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = Color(0xFFE2E8F0), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Spacer(Modifier.width(8.dp))
                                        Text(formatRamMb(kb), fontSize = 11.sp, color = Color(0xFF38BDF8), fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        } else {
                            val topHint = when {
                                topStorage.isNotEmpty() -> "Largest: ${topStorage.first().key.substringAfterLast('.')} (${formatBytesMb(topStorage.first().value)})"
                                topRam.isNotEmpty() -> "Highest RAM: ${topRam.first().key.substringAfterLast('.')} (${formatRamMb(topRam.first().value)})"
                                else -> "Tap to inspect top consumers"
                            }
                            Text("$topHint — tap to view top 8 storage & RAM apps.", fontSize = 11.sp, color = Muted)
                        }
                    }
                }
            }

            if (filtered.isEmpty()) {
                item { Text("No items in this category.", color = Muted, fontSize = 13.sp) }
            }
            items(filtered, key = { it.packageName }) { c ->
                var expanded by remember(c.packageName) { mutableStateOf(false) }
                var hasOverflow by remember(c.packageName, c.description) { mutableStateOf(false) }
                val (recLabel, recColor, recBg) = when (c.group) {
                    CandidateGroup.GROUP_A, CandidateGroup.GROUP_B_RECOMMENDED ->
                        Triple("Recommended to remove", Accent, Color(0xFF052E16))
                    CandidateGroup.GROUP_B_ADVANCED, CandidateGroup.GROUP_C ->
                        Triple("Optional — review first", Warn, Color(0xFF3B2F0B))
                    CandidateGroup.GROUP_B_EXPERT ->
                        Triple("Not recommended", Color(0xFFFCA5A5), Color(0xFF3B1219))
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = CardDark),
                    modifier = Modifier.fillMaxWidth().clickable { vm.toggleCandidate(c.packageName) }
                ) {
                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.Top) {
                        Checkbox(checked = c.selected, onCheckedChange = { vm.toggleCandidate(c.packageName) })
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("${c.id}  ${c.displayName}", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                if (c.isDownloadedType) Text("† ", color = Warn, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Surface(color = Color(0xFF1E293B), shape = RoundedCornerShape(6.dp)) {
                                    Text(
                                        c.action.label, fontSize = 10.sp, color = Accent,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Surface(color = recBg, shape = RoundedCornerShape(6.dp)) {
                                    Text(
                                        recLabel,
                                        fontSize = 10.sp,
                                        color = recColor,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                if (c.sizeBytes > 0L) {
                                    Surface(color = Color(0xFF1E293B), shape = RoundedCornerShape(6.dp)) {
                                        Text(
                                            formatBytesMb(c.sizeBytes),
                                            fontSize = 10.sp,
                                            color = Warn,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                if (c.ramKb > 0L) {
                                    Surface(color = Color(0xFF1E293B), shape = RoundedCornerShape(6.dp)) {
                                        Text(
                                            "${formatRamMb(c.ramKb)} RAM",
                                            fontSize = 10.sp,
                                            color = Color(0xFF38BDF8),
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Text(c.packageName, fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = Muted)
                            Text(
                                text = c.description,
                                fontSize = 12.sp,
                                color = Color(0xFFE2E8F0),
                                maxLines = if (expanded) Int.MAX_VALUE else 2,
                                overflow = if (expanded) TextOverflow.Clip else TextOverflow.Ellipsis,
                                onTextLayout = { layout ->
                                    if (!expanded && layout.hasVisualOverflow) {
                                        hasOverflow = true
                                    }
                                }
                            )
                            if (hasOverflow || expanded || c.description.length > 90) {
                                Text(
                                    text = if (expanded) "Show less" else "Show more",
                                    fontSize = 11.sp,
                                    color = Color(0xFF38BDF8),
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clickable { expanded = !expanded }
                                        .padding(vertical = 2.dp)
                                )
                            }
                            Text(
                                "${c.source}${if (c.isAlreadyOff) " • already off" else ""}${if (c.isPartnerPreload) " • partner preload" else ""} • Lose: ${c.whatYouLose}",
                                fontSize = 11.sp, color = Muted
                            )
                            c.warning?.let {
                                Text("⚠ $it", fontSize = 11.sp, color = Warn)
                            }
                        }
                    }
                }
            }
        }

        Surface(color = CardDark, modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$totalSelected selected", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Button(onClick = vm::applySelected, enabled = !s.busy && totalSelected > 0) {
                    Text("Approve & Apply")
                }
            }
        }
    }
}

@Composable
private fun ApplyScreen(s: UiState, vm: MainViewModel) {
    val failedWithFallback = s.logs.count { !it.success && it.fallbackAction != null }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (s.progressTotal > 0) {
            LinearProgressIndicator(
                progress = { (s.progressCurrent.toFloat() / s.progressTotal.toFloat()).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth()
            )
            Text("${s.progressCurrent} / ${s.progressTotal}", fontSize = 12.sp, color = Muted)
        }

        if (s.dependencyKept.isNotEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B))) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text("Held back for dependency safety (${s.dependencyKept.size})", color = Warn, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    s.dependencyKept.take(5).forEach { (c, why) ->
                        Text("• ${c.displayName}: $why", fontSize = 11.sp, color = Muted)
                    }
                }
            }
        }

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(s.logs) { e ->
                Card(colors = CardDefaults.cardColors(containerColor = CardDark)) {
                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (e.success) "✓" else "✕", color = if (e.success) Accent else Err, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${e.displayName} [${e.action.label}${if (e.fallbackApplied) " fallback" else ""}]",
                                fontSize = 13.sp, fontWeight = FontWeight.Medium
                            )
                            Text(e.message, fontSize = 11.sp, color = Muted)
                        }
                    }
                }
            }
        }

        if (!s.busy && s.logs.isNotEmpty()) {
            if (failedWithFallback > 0) {
                OutlinedButton(onClick = vm::applyFallbacksForFailed, modifier = Modifier.fillMaxWidth()) {
                    Text("Apply Fallback to $failedWithFallback Refused Item(s)")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = vm::rebootDevice, modifier = Modifier.weight(1f)) {
                    Text("Reboot Phone")
                }
                Button(onClick = vm::generateReport, modifier = Modifier.weight(1f)) {
                    Text("Measure Report")
                }
            }
        }
    }
}

@Composable
private fun ReportScreen(s: UiState, vm: MainViewModel) {
    val rep = s.report
    if (rep == null) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("No report yet. Run Apply then Measure Report.", color = Muted)
            Button(onClick = vm::generateReport, enabled = s.scan != null) { Text("Measure Report Now") }
        }
        return
    }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = CardDark)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(rep.device.fullName, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("Android ${rep.device.release} • ${rep.device.skinName} ${rep.device.skinVersion}", color = Muted, fontSize = 12.sp)
                    HorizontalDivider(color = Color(0xFF334155))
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
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF3B2F0B))) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Re-enabled by OS after boot:", color = Warn, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        rep.reEnabledAfterBoot.forEach { Text("• $it", fontSize = 12.sp) }
                    }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = CardDark)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Export Undo & Logs", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { vm.shareExport("rollback.sh") }, modifier = Modifier.weight(1f)) { Text("rollback.sh") }
                        OutlinedButton(onClick = { vm.shareExport("rollback.bat") }, modifier = Modifier.weight(1f)) { Text("rollback.bat") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { vm.shareExport("removal_log.csv") }, modifier = Modifier.weight(1f)) { Text("log.csv") }
                        OutlinedButton(onClick = { vm.shareExport("report.md") }, modifier = Modifier.weight(1f)) { Text("report.md") }
                    }
                    Text(
                        "Last step: turn off Wireless debugging, USB debugging, and Developer options when done.",
                        fontSize = 12.sp, color = Accent
                    )
                }
            }
        }
    }
}

@Composable
private fun RevertScreen(s: UiState, vm: MainViewModel) {
    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = CardDark), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Revert Changes", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(
                            if (s.isConnected) "Undo saved actions right over ADB (newest first)."
                            else "Connect to the phone on the Connect tab first to run revert commands.",
                            fontSize = 12.sp,
                            color = if (s.isConnected) Muted else Warn
                        )
                        Text(
                            "Note: downloaded-type (†) apps cannot be restored by ADB — reinstall them from Google Play.",
                            fontSize = 11.sp,
                            color = Muted
                        )
                        if (s.revertHistory.isNotEmpty()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(onClick = { vm.shareExport("rollback.sh") }, modifier = Modifier.weight(1f)) {
                                    Text("rollback.sh")
                                }
                                OutlinedButton(onClick = { vm.shareExport("rollback.bat") }, modifier = Modifier.weight(1f)) {
                                    Text("rollback.bat")
                                }
                            }
                        }
                    }
                }
            }

            if (s.revertLogs.isNotEmpty()) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF0D1424)), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("Recent revert results", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Muted)
                            s.revertLogs.take(6).forEach { line ->
                                Text(
                                    line,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = if (line.startsWith("✓")) Accent else Color(0xFFFCA5A5)
                                )
                            }
                        }
                    }
                }
            }

            if (s.revertHistory.isEmpty()) {
                item {
                    Text(
                        "No saved reversible changes yet. Changes applied in this version are automatically saved here.",
                        fontSize = 13.sp,
                        color = Muted
                    )
                }
            } else {
                items(s.revertHistory, key = { it.id }) { rec ->
                    Card(colors = CardDefaults.cardColors(containerColor = CardDark), modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${rec.displayName} [${rec.actionLabel}]", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                Text(rec.packageName, fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = Muted)
                                Text(
                                    "${rec.timestamp}${if (rec.deviceLabel.isNotBlank()) " • ${rec.deviceLabel}" else ""}",
                                    fontSize = 11.sp,
                                    color = Muted
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = { vm.revertOne(rec) },
                                enabled = !s.busy && s.isConnected
                            ) {
                                Text("Revert", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        if (s.revertHistory.isNotEmpty()) {
            Surface(color = CardDark, modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${s.revertHistory.size} saved", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Button(
                        onClick = vm::revertAll,
                        enabled = !s.busy && s.isConnected
                    ) {
                        Text("Revert All")
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricRow(label: String, before: String, after: String, delta: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, fontSize = 12.sp, color = Muted, modifier = Modifier.weight(1.6f))
        Text(before, fontSize = 12.sp, modifier = Modifier.weight(0.8f))
        Text(after, fontSize = 12.sp, modifier = Modifier.weight(0.8f))
        Text(delta, fontSize = 12.sp, color = Accent, modifier = Modifier.weight(0.7f))
    }
}
