package com.cleanphone.debloat

import android.app.Application
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

private fun defaultScanSteps(): List<ScanStep> = listOf(
    ScanStep(1, "Identify phone model, Android & skin", "~1s"),
    ScanStep(2, "Check user profiles & work/school policy", "~1s"),
    ScanStep(3, "List installed, system & disabled apps", "~2s"),
    ScanStep(4, "Detect protected apps (Home, Dialer, SMS...)", "~2s"),
    ScanStep(5, "Check pop-up overlay permissions", "~1s"),
    ScanStep(6, "Measure storage, RAM & uptime baseline", "~3s"),
    ScanStep(7, "Classify apps with UAD-ng database", "~1s")
)

data class UiState(
    val step: WizardStep = WizardStep.CONNECT,
    val mode: ConnectionMode = ConnectionMode.THIS_PHONE,
    val host: String = "127.0.0.1",
    val connectPort: String = "",
    val pairPort: String = "",
    val pairCode: String = "",
    val pairedHosts: Set<String> = emptySet(),
    val showPairing: Boolean = true,
    val discovered: List<DiscoveredEndpoint> = emptyList(),
    val isConnected: Boolean = false,
    val busy: Boolean = false,
    val status: String = "Ready",
    val error: String? = null,
    val device: DeviceInfo? = null,
    val scan: ScanResult? = null,
    val scanSteps: List<ScanStep> = defaultScanSteps(),
    val scanLogs: List<String> = emptyList(),
    val scanElapsedSec: Int = 0,
    val candidates: List<Candidate> = emptyList(),
    val dependencyKept: List<Pair<Candidate, String>> = emptyList(),
    val refusalPolicy: RefusalPolicy = RefusalPolicy.ASK,
    val searchQuery: String = "",
    val activeGroup: CandidateGroup = CandidateGroup.GROUP_A,
    val progressCurrent: Int = 0,
    val progressTotal: Int = 0,
    val logs: List<ExecutionEntry> = emptyList(),
    val report: ReportData? = null,
    val revertHistory: List<RevertRecord> = emptyList(),
    val revertLogs: List<String> = emptyList()
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("cleanphone_prefs", Application.MODE_PRIVATE)
    private val adb = AdbClient(app)
    private val rules = RulesEngine(app)
    private val engine = DebloatEngine(app, adb, rules)
    private var scanJob: Job? = null
    private var timerJob: Job? = null

    private val _ui = MutableStateFlow(loadInitialState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private fun loadInitialState(): UiState {
        val paired = prefs.getStringSet("paired_hosts", emptySet())?.toSet() ?: emptySet()
        val lastHost = prefs.getString("last_host", "127.0.0.1") ?: "127.0.0.1"
        val lastPort = prefs.getString("last_connect_port", "") ?: ""
        val modeName = prefs.getString("last_mode", ConnectionMode.THIS_PHONE.name)
        val mode = runCatching { ConnectionMode.valueOf(modeName ?: "") }.getOrDefault(ConnectionMode.THIS_PHONE)
        val alreadyPaired = paired.contains(lastHost)
        val history = engine.loadRevertHistory()
        return UiState(
            mode = mode,
            host = lastHost,
            connectPort = lastPort,
            pairedHosts = paired,
            showPairing = !alreadyPaired,
            revertHistory = history
        )
    }

    private fun savePaired(host: String, connectPort: String? = null) {
        val h = host.trim()
        if (h.isBlank()) return
        val updated = (_ui.value.pairedHosts + h).toSet()
        val port = connectPort ?: _ui.value.connectPort
        prefs.edit()
            .putStringSet("paired_hosts", updated)
            .putString("last_host", h)
            .putString("last_connect_port", port)
            .putString("last_mode", _ui.value.mode.name)
            .apply()
        _ui.update { it.copy(pairedHosts = updated, showPairing = false) }
    }

    fun toggleShowPairing() = _ui.update { it.copy(showPairing = !it.showPairing) }

    fun setMode(mode: ConnectionMode) {
        prefs.edit().putString("last_mode", mode.name).apply()
        _ui.update {
            val newHost = if (mode == ConnectionMode.THIS_PHONE) "127.0.0.1" else {
                prefs.getString("last_host", "")?.takeIf { h -> h != "127.0.0.1" } ?: ""
            }
            it.copy(
                mode = mode,
                host = newHost,
                showPairing = !it.pairedHosts.contains(newHost),
                error = null
            )
        }
    }

    fun updateHost(v: String) = _ui.update { it.copy(host = v) }
    fun updateConnectPort(v: String) = _ui.update { it.copy(connectPort = v.filter(Char::isDigit)) }
    fun updatePairPort(v: String) = _ui.update { it.copy(pairPort = v.filter(Char::isDigit)) }
    fun updatePairCode(v: String) = _ui.update { it.copy(pairCode = v.filter(Char::isDigit).take(6)) }
    fun updateSearch(v: String) = _ui.update { it.copy(searchQuery = v) }
    fun setActiveGroup(g: CandidateGroup) = _ui.update { it.copy(activeGroup = g) }
    fun setRefusalPolicy(p: RefusalPolicy) = _ui.update { it.copy(refusalPolicy = p) }
    fun clearError() = _ui.update { it.copy(error = null) }
    fun goToStep(step: WizardStep) = _ui.update { it.copy(step = step, error = null) }

    fun startDiscovery() {
        _ui.update { it.copy(status = "Scanning Wi-Fi for Wireless Debugging...") }
        adb.startDiscovery { list ->
            _ui.update { it.copy(discovered = list) }
        }
    }

    fun stopDiscovery() {
        adb.stopDiscovery()
    }

    fun pickEndpoint(ep: DiscoveredEndpoint) {
        _ui.update {
            if (ep.serviceType.contains("pairing")) {
                it.copy(host = ep.host, pairPort = ep.port.toString(), status = "Selected pairing ${ep.host}:${ep.port}")
            } else {
                it.copy(host = ep.host, connectPort = ep.port.toString(), status = "Selected connect ${ep.host}:${ep.port}")
            }
        }
    }

    fun pairAndOptionallyConnect() {
        val s = _ui.value
        val port = s.pairPort.toIntOrNull()
        if (s.host.isBlank() || port == null || s.pairCode.length != 6) {
            _ui.update { it.copy(error = "Enter host IP, pairing port, and 6-digit code.") }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null, status = "Pairing with ${s.host}:$port...") }
            val res = adb.pair(s.host, port, s.pairCode)
            res.onSuccess {
                savePaired(s.host)
                _ui.update { it.copy(status = "Paired! Now connect (or tap Auto-Connect for this phone).") }
                if (s.connectPort.toIntOrNull() != null) {
                    connectDirect()
                } else if (s.mode == ConnectionMode.THIS_PHONE) {
                    autoConnectLocal()
                } else {
                    _ui.update { it.copy(busy = false) }
                }
            }.onFailure { err ->
                _ui.update { it.copy(busy = false, error = err.message ?: "Pairing failed") }
            }
        }
    }

    fun connectDirect() {
        val s = _ui.value
        val port = s.connectPort.toIntOrNull() ?: if (s.mode == ConnectionMode.ANOTHER_PHONE) 5555 else null
        if (s.host.isBlank() || port == null) {
            _ui.update { it.copy(error = "Enter host IP and connect port (default 5555 for legacy ADB).") }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null, status = "Connecting to ${s.host}:$port...") }
            val res = adb.connect(s.host, port)
            res.onSuccess {
                savePaired(s.host, port.toString())
                adb.stopDiscovery()
                _ui.update { it.copy(busy = false, isConnected = true, status = "Connected to ${s.host}:$port", step = WizardStep.SCAN) }
                runScan()
            }.onFailure { err ->
                _ui.update { it.copy(busy = false, error = err.message ?: "Connection failed") }
            }
        }
    }

    fun autoConnectLocal() {
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null, status = "Auto-connecting to Wireless Debugging on this phone...") }
            val res = adb.autoConnectLocal(7000)
            res.onSuccess {
                savePaired("127.0.0.1")
                adb.stopDiscovery()
                _ui.update { it.copy(busy = false, isConnected = true, status = "Connected to this phone!", step = WizardStep.SCAN) }
                runScan()
            }.onFailure { err ->
                _ui.update { it.copy(busy = false, error = err.message ?: "Auto-connect failed") }
            }
        }
    }

    private fun updateScanStep(id: Int, state: ScanStepState, detail: String, durationMs: Long?) {
        _ui.update { st ->
            st.copy(
                scanSteps = st.scanSteps.map {
                    if (it.id == id) it.copy(state = state, detail = detail, durationMs = durationMs) else it
                }
            )
        }
    }

    private fun appendScanLog(line: String) {
        _ui.update { st ->
            st.copy(scanLogs = (st.scanLogs + line).takeLast(30))
        }
    }

    fun cancelScan() {
        scanJob?.cancel()
        timerJob?.cancel()
        _ui.update { it.copy(busy = false, status = "Scan cancelled.") }
        appendScanLog("Cancelled by user.")
    }

    fun runScan() {
        scanJob?.cancel()
        timerJob?.cancel()
        _ui.update {
            it.copy(
                busy = true,
                error = null,
                scanSteps = defaultScanSteps(),
                scanLogs = listOf("→ Starting scan…"),
                scanElapsedSec = 0,
                status = "Starting scan…"
            )
        }
        timerJob = viewModelScope.launch {
            while (true) {
                delay(1000)
                _ui.update { it.copy(scanElapsedSec = it.scanElapsedSec + 1) }
            }
        }
        scanJob = viewModelScope.launch {
            try {
                val device = engine.identifyDevice(
                    onLog = ::appendScanLog,
                    onStep = ::updateScanStep
                )
                if (device.sdk < 21) {
                    _ui.update { it.copy(busy = false, device = device, error = device.limitsNote) }
                    return@launch
                }
                if (device.isDeviceOwnerManaged) {
                    _ui.update { it.copy(busy = false, device = device, error = "Work/school managed phone (Device/Profile Owner). Stopping for safety.") }
                    return@launch
                }
                _ui.update { it.copy(device = device) }
                val scan = engine.scan(
                    device = device,
                    onStatus = { msg -> _ui.update { it.copy(status = msg) } },
                    onLog = ::appendScanLog,
                    onStep = ::updateScanStep
                )
                _ui.update {
                    it.copy(
                        busy = false,
                        scan = scan,
                        candidates = scan.candidates,
                        status = "Scan complete in ${it.scanElapsedSec}s: ${scan.candidates.size} items found.",
                        step = WizardStep.REVIEW
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update {
                    it.copy(
                        busy = false,
                        error = "Scan failed: ${e.javaClass.simpleName}: ${e.message}",
                        scanSteps = it.scanSteps.map { st ->
                            if (st.state == ScanStepState.RUNNING) st.copy(state = ScanStepState.FAILED, detail = e.message ?: "failed") else st
                        }
                    )
                }
                appendScanLog("✕ Error: ${e.message}")
            } finally {
                timerJob?.cancel()
            }
        }
    }

    fun toggleCandidate(pkg: String) {
        _ui.update { st ->
            st.copy(candidates = st.candidates.map {
                if (it.packageName == pkg) it.copy(selected = !it.selected) else it
            })
        }
    }

    fun setGroupSelection(group: CandidateGroup, selected: Boolean) {
        _ui.update { st ->
            st.copy(candidates = st.candidates.map {
                if (it.group == group) it.copy(selected = selected) else it
            })
        }
    }

    fun applySelected() {
        val s = _ui.value
        val scan = s.scan ?: return
        val chosen = s.candidates.filter { it.selected }
        if (chosen.isEmpty()) {
            _ui.update { it.copy(error = "Select at least one item to apply.") }
            return
        }

        // Re-check UAD-ng dependencies on actual chosen set
        val (allowed, depKept) = rules.filterByDependencies(scan.before.rawPackages, chosen)

        viewModelScope.launch {
            _ui.update {
                it.copy(
                    busy = true,
                    error = null,
                    step = WizardStep.APPLY,
                    dependencyKept = depKept,
                    logs = emptyList(),
                    progressCurrent = 0,
                    progressTotal = allowed.size,
                    status = "Applying ${allowed.size} change(s)..."
                )
            }
            val res = engine.applyCandidates(
                device = scan.device,
                selected = allowed,
                policy = s.refusalPolicy,
                alreadyDisabled = scan.before.rawDisabled
            ) { cur, tot, msg ->
                _ui.update { it.copy(progressCurrent = cur, progressTotal = tot, status = "[$cur/$tot] $msg") }
            }
            val updatedHistory = engine.recordSuccessfulChanges(scan.device, res)
            _ui.update {
                it.copy(
                    busy = false,
                    logs = res,
                    revertHistory = updatedHistory,
                    status = "Done: ${res.count { e -> e.success }} succeeded, ${res.count { e -> !e.success }} failed."
                )
            }
        }
    }

    fun applyFallbacksForFailed() {
        val s = _ui.value
        val scan = s.scan ?: return
        val failed = s.logs.filter { !it.success && it.fallbackAction != null }
        if (failed.isEmpty()) return
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, status = "Applying fallback to ${failed.size} refused item(s)...") }
            val extra = mutableListOf<ExecutionEntry>()
            failed.forEachIndexed { idx, entry ->
                val c = s.candidates.firstOrNull { it.packageName == entry.packageName } ?: return@forEachIndexed
                if (c.isAlreadyOff) return@forEachIndexed
                _ui.update { it.copy(status = "[${idx + 1}/${failed.size}] Fallback ${entry.fallbackAction!!.label}: ${c.displayName}") }
                val fbRes = engine.executeOne(scan.device, c.copy(action = entry.fallbackAction!!), scan.before.rawDisabled, false)
                extra.add(fbRes.copy(fallbackApplied = true))
            }
            val updatedHistory = engine.recordSuccessfulChanges(scan.device, extra)
            _ui.update {
                it.copy(
                    busy = false,
                    logs = it.logs + extra,
                    revertHistory = updatedHistory,
                    status = "Fallback pass finished."
                )
            }
        }
    }

    fun revertOne(record: RevertRecord) {
        if (!_ui.value.isConnected) {
            _ui.update { it.copy(error = "Connect to the phone over ADB first to revert changes.") }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null, status = "Reverting ${record.displayName}...") }
            val (ok, msg) = engine.revertRecord(record)
            val updated = if (ok) engine.removeRevertRecord(record.id) else _ui.value.revertHistory
            val line = "${if (ok) "✓" else "✕"} ${record.displayName} (${record.actionLabel}): $msg"
            _ui.update {
                it.copy(
                    busy = false,
                    revertHistory = updated,
                    revertLogs = (listOf(line) + it.revertLogs).take(50),
                    status = if (ok) "Reverted ${record.displayName}." else "Revert failed: $msg",
                    error = if (ok) null else "Could not revert ${record.displayName}: $msg"
                )
            }
        }
    }

    fun revertAll() {
        val list = _ui.value.revertHistory.toList()
        if (list.isEmpty()) return
        if (!_ui.value.isConnected) {
            _ui.update { it.copy(error = "Connect to the phone over ADB first to revert changes.") }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null, status = "Reverting ${list.size} change(s)...") }
            var okCount = 0
            var failCount = 0
            val newLogs = mutableListOf<String>()
            list.forEachIndexed { idx, rec ->
                _ui.update { it.copy(status = "[${idx + 1}/${list.size}] Reverting ${rec.displayName}...") }
                val (ok, msg) = engine.revertRecord(rec)
                if (ok) {
                    okCount++
                    val updated = engine.removeRevertRecord(rec.id)
                    _ui.update { it.copy(revertHistory = updated) }
                } else {
                    failCount++
                }
                newLogs.add("${if (ok) "✓" else "✕"} ${rec.displayName}: $msg")
            }
            _ui.update {
                it.copy(
                    busy = false,
                    revertLogs = (newLogs.asReversed() + it.revertLogs).take(50),
                    status = "Revert complete: $okCount restored, $failCount failed. Reboot recommended if system apps were restored."
                )
            }
        }
    }

    fun rebootDevice() {
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, status = "Sending reboot command...") }
            adb.reboot()
            _ui.update { it.copy(busy = false, isConnected = false, status = "Reboot sent. Reconnect after unlock to measure Report.") }
        }
    }

    fun generateReport() {
        val s = _ui.value
        val scan = s.scan ?: return
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null, status = "Capturing after measurements & building report...") }
            try {
                val rep = engine.buildReport(scan, s.logs)
                _ui.update { it.copy(busy = false, report = rep, step = WizardStep.REPORT, status = "Report ready.") }
            } catch (e: Exception) {
                _ui.update { it.copy(busy = false, error = "Report failed: ${e.message}") }
            }
        }
    }

    fun shareExport(fileName: String) {
        val app = getApplication<Application>()
        val file = File(app.filesDir, "exports/$fileName")
        if (!file.exists()) return
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = when {
                fileName.endsWith(".csv") -> "text/csv"
                fileName.endsWith(".md") -> "text/markdown"
                else -> "text/plain"
            }
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "CleanPhone $fileName")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        app.startActivity(Intent.createChooser(intent, "Share $fileName").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onCleared() {
        super.onCleared()
        adb.stopDiscovery()
    }
}
