package com.cleanphone.debloat

import android.app.Application
import android.content.Intent
import android.net.Uri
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
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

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
    val step: WizardStep = WizardStep.HOME,
    val previousStep: WizardStep = WizardStep.HOME,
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
    val sortMode: SortMode = SortMode.DEFAULT,
    val progressCurrent: Int = 0,
    val progressTotal: Int = 0,
    val logs: List<ExecutionEntry> = emptyList(),
    val report: ReportData? = null,
    val revertHistory: List<RevertRecord> = emptyList(),
    val revertLogs: List<String> = emptyList(),
    val hapticsEnabled: Boolean = true,
    val keepScreenOn: Boolean = true,
    val certFingerprint: String = "",
    val showLicencesDialog: Boolean = false,
    val lastCheckedLabel: String = "",
    val savedDevices: List<SavedDevice> = emptyList(),
    val activeDeviceId: String? = null,
    val showLeftoversWaitingSheet: Boolean = false,
    val usbDeviceNames: List<String> = emptyList(),
    val uadCount: Int = 0,
    val uadDownloading: Boolean = false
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

    init {
        adb.onConnectionChanged = { connected ->
            _ui.update { it.copy(isConnected = connected) }
        }
        viewModelScope.launch {
            val fp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                adb.getCertFingerprint()
            }
            val count = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                rules.cachedDatabaseCount()
            }
            _ui.update { it.copy(certFingerprint = fp, uadCount = count) }
        }
    }

    fun downloadUadDatabase() {
        if (_ui.value.uadDownloading) return
        viewModelScope.launch {
            _ui.update { it.copy(uadDownloading = true, error = null, status = "Downloading UAD-ng package database...") }
            val res = rules.downloadDatabase()
            res.onSuccess { count ->
                _ui.update {
                    it.copy(
                        uadDownloading = false,
                        uadCount = count,
                        status = "UAD-ng database ready ($count packages)."
                    )
                }
            }.onFailure { err ->
                _ui.update {
                    it.copy(
                        uadDownloading = false,
                        error = err.message ?: "Database download failed."
                    )
                }
            }
        }
    }

    fun setHapticsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("haptics_enabled", enabled).apply()
        _ui.update { it.copy(hapticsEnabled = enabled) }
    }

    fun setKeepScreenOn(enabled: Boolean) {
        prefs.edit().putBoolean("keep_screen_on", enabled).apply()
        _ui.update { it.copy(keepScreenOn = enabled) }
    }

    fun setShowLicencesDialog(show: Boolean) {
        _ui.update { it.copy(showLicencesDialog = show) }
    }

    fun openSettings() {
        val cur = _ui.value.step
        val back = if (cur == WizardStep.SETTINGS) _ui.value.previousStep else cur
        _ui.update { it.copy(previousStep = back, step = WizardStep.SETTINGS, error = null) }
    }

    fun openProblemReport() {
        _ui.update { it.copy(step = WizardStep.PROBLEM_REPORT, error = null) }
    }

    fun completeLanding(goToConnect: Boolean) {
        prefs.edit().putBoolean("onboarding_done", true).apply()
        adb.stopDiscovery()
        _ui.update {
            it.copy(
                step = if (goToConnect) WizardStep.CONNECT else WizardStep.HOME,
                error = null
            )
        }
    }

    fun openLeftoversCheck() {
        val s = _ui.value
        if (s.isConnected) {
            goToStep(WizardStep.SCAN)
            runScan()
        } else {
            _ui.update { it.copy(showLeftoversWaitingSheet = true, error = null) }
            startDiscovery()
        }
    }

    fun dismissLeftoversWaitingSheet() {
        adb.stopDiscovery()
        _ui.update { it.copy(showLeftoversWaitingSheet = false) }
    }

    fun navigateBack() {
        val cur = _ui.value.step
        val target = when (cur) {
            WizardStep.PROBLEM_REPORT -> WizardStep.SETTINGS
            WizardStep.SETTINGS -> _ui.value.previousStep
            WizardStep.LANDING -> WizardStep.LANDING
            WizardStep.HOME -> WizardStep.HOME
            else -> WizardStep.HOME
        }
        goToStep(target)
    }

    private fun redactAddresses(text: String): String =
        text.replace(Regex("""\b(?:\d{1,3}\.){3}\d{1,3}(?::\d+)?\b"""), "<redacted-address>")

    fun buildProblemReport(): String {
        val s = _ui.value
        val d = s.device
        val dateStr = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        return buildString {
            append("Clean My Phone: problem report\n")
            append("App: 1.0.0 (debug)\n")
            append("Controller phone: ${android.os.Build.BRAND} ${android.os.Build.MODEL}, Android ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT})\n\n")
            if (d != null) {
                append("Target device\n")
                append("Brand: ${d.brand}\n")
                append("Manufacturer: ${d.manufacturer}\n")
                append("Model: ${d.model}\n")
                append("Android: ${d.release} (SDK ${d.sdk})\n")
                append("Skin: ${d.skinName} ${d.skinVersion}\n")
                append("Google Play services/store: ${if (d.hasPlayStore) "yes" else "no"}\n")
                append("Read date: $dateStr\n\n")
            } else {
                append("Target device: not scanned yet\n\n")
            }
            append("State\n")
            append("Mode: ${s.mode.name}\n")
            append("Connected: ${if (s.isConnected) "yes" else "no"}\n")
            append("Saved paired devices: ${s.pairedHosts.size}\n")
            append("Saved revert entries: ${s.revertHistory.size}\n")
            if (s.logs.isNotEmpty()) {
                append("\nRecent actions (${s.logs.size})\n")
                s.logs.takeLast(12).forEach { e ->
                    val status = if (e.success) "ok" else "failed"
                    append("- ${e.packageName} [${e.action.label}] -> $status: ${redactAddresses(e.message).take(120)}\n")
                }
            }
            if (s.scanLogs.isNotEmpty()) {
                append("\nRecent scan log\n")
                s.scanLogs.takeLast(8).forEach { line ->
                    append("- ${redactAddresses(line)}\n")
                }
            }
        }.trim()
    }

    fun buildConnectionDetails(): String {
        val s = _ui.value
        val cm = getApplication<Application>().getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        val transport = when {
            caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true -> "Wi-Fi"
            caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) == true -> "Ethernet"
            caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "Mobile data"
            else -> "Unknown"
        }
        val pairCount = s.discovered.count { it.serviceType.contains("pairing") }
        val connectCount = s.discovered.count { it.serviceType.contains("connect") }
        return buildString {
            append("Clean My Phone: connection details\n")
            append("App: 1.0.0\n")
            append("Network transport: $transport\n")
            append("Mode: ${if (s.mode == ConnectionMode.THIS_PHONE) "This phone (Wireless debugging)" else "Another phone (Wi-Fi ADB)"}\n")
            append("ADB connected: ${if (s.isConnected) "yes" else "no"}\n")
            append("Saved paired devices: ${s.pairedHosts.size}\n")
            append("Last target model: ${s.device?.fullName ?: "none"}\n")
            append("mDNS services seen: $pairCount pairing, $connectCount connect\n")
            append("Connect port configured: ${if (s.connectPort.isNotBlank()) "yes" else "default (5555)"}\n")
            append("Addresses, Wi-Fi names, serial numbers and keys are omitted.")
        }
    }

    fun sharePlainText(subject: String, body: String) {
        try {
            val app = getApplication<Application>()
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, body)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            app.startActivity(Intent.createChooser(intent, subject).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            _ui.update { it.copy(error = "Could not share: ${e.message}") }
        }
    }

    fun resetKey() {
        if (_ui.value.busy) return
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null, status = "Resetting phone key...") }
            val newFp = adb.resetKey()
            prefs.edit()
                .remove("paired_hosts")
                .apply()
            _ui.update {
                it.copy(
                    busy = false,
                    isConnected = false,
                    pairedHosts = emptySet(),
                    showPairing = true,
                    certFingerprint = newFp,
                    status = "Phone key reset. Phones will ask to pair again."
                )
            }
        }
    }

    fun deleteEverything() {
        if (_ui.value.busy) return
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null, status = "Deleting saved data...") }
            scanJob?.cancel()
            timerJob?.cancel()
            adb.stopDiscovery()
            val newFp = adb.resetKey()
            val app = getApplication<Application>()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                rules.clearCache()
                File(app.filesDir, "rollback_history.json").delete()
                File(app.filesDir, "exports").deleteRecursively()
            }
            prefs.edit().clear().apply()
            _ui.value = UiState(
                step = WizardStep.LANDING,
                certFingerprint = newFp,
                status = "All saved app data deleted."
            )
        }
    }

    fun syncConnectionState() {
        val real = adb.isConnected
        if (_ui.value.isConnected != real) {
            _ui.update {
                it.copy(
                    isConnected = real,
                    status = if (!real && it.step != WizardStep.CONNECT && it.step != WizardStep.HOME && it.step != WizardStep.SETTINGS)
                        "ADB disconnected. Tap Reconnect or open Connect."
                    else it.status
                )
            }
        }
    }

    fun onAppResume() {
        syncConnectionState()
    }

    fun onAppBackground() {
        adb.stopDiscovery()
    }

    fun refreshUsbDevices() {
        val list = adb.findUsbDevices().map { d ->
            val label = d.productName?.takeIf { it.isNotBlank() } ?: "USB ADB device"
            "$label (${d.vendorId}:${d.productId})"
        }
        _ui.update { it.copy(usbDeviceNames = list) }
    }

    fun connectUsb() {
        if (_ui.value.busy) return
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null, status = "Requesting USB permission & connecting...") }
            val res = adb.connectUsb()
            res.onSuccess { label ->
                upsertSavedDevice("usb", "", ConnectionMode.USB_OTG)
                _ui.update {
                    it.copy(
                        busy = false,
                        isConnected = true,
                        host = "usb",
                        connectPort = "",
                        status = "Connected over USB ($label)",
                        step = WizardStep.SCAN
                    )
                }
                runScan()
            }.onFailure { err ->
                refreshUsbDevices()
                _ui.update {
                    it.copy(
                        busy = false,
                        isConnected = false,
                        error = err.message ?: "USB connection failed"
                    )
                }
            }
        }
    }

    fun reconnect() {
        if (_ui.value.busy) return
        val s = _ui.value
        val port = s.connectPort.toIntOrNull()
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null, status = "Reconnecting over ADB...") }
            try {
                val res = when {
                    s.mode == ConnectionMode.USB_OTG -> adb.connectUsb().map { true }
                    s.mode == ConnectionMode.THIS_PHONE -> {
                        if (port != null) {
                            val direct = adb.connect(s.host, port)
                            if (direct.isSuccess) direct else adb.autoConnectLocal(6000)
                        } else {
                            adb.autoConnectLocal(6000)
                        }
                    }
                    s.host.isNotBlank() && port != null -> adb.connect(s.host, port)
                    s.host.isNotBlank() && s.mode == ConnectionMode.ANOTHER_PHONE -> adb.connect(s.host, 5555)
                    else -> Result.failure(IllegalStateException("Open Connect to enter IP and port."))
                }
                res.onSuccess {
                    _ui.update { it.copy(busy = false, isConnected = true, error = null, status = "Connected") }
                }.onFailure { err ->
                    _ui.update {
                        it.copy(
                            busy = false,
                            isConnected = false,
                            error = err.message ?: "Could not reconnect. Open Connect to check port."
                        )
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                _ui.update {
                    it.copy(
                        busy = false,
                        isConnected = false,
                        error = t.message ?: "Could not reconnect. Open Connect and try again."
                    )
                }
            }
        }
    }

    private fun loadSavedDevices(): List<SavedDevice> {
        val raw = prefs.getString("saved_devices_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val mode = runCatching {
                        ConnectionMode.valueOf(o.optString("mode", ConnectionMode.THIS_PHONE.name))
                    }.getOrDefault(ConnectionMode.THIS_PHONE)
                    add(
                        SavedDevice(
                            id = o.optString("id"),
                            name = o.optString("name", "Android phone"),
                            model = o.optString("model", ""),
                            host = o.optString("host", "127.0.0.1"),
                            connectPort = o.optString("connectPort", ""),
                            mode = mode,
                            androidLabel = o.optString("androidLabel", ""),
                            lastChecked = o.optString("lastChecked", ""),
                            switchedOffCount = o.optInt("switchedOffCount", 0)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistSavedDevices(list: List<SavedDevice>) {
        val arr = JSONArray()
        list.forEach { d ->
            arr.put(
                JSONObject().apply {
                    put("id", d.id)
                    put("name", d.name)
                    put("model", d.model)
                    put("host", d.host)
                    put("connectPort", d.connectPort)
                    put("mode", d.mode.name)
                    put("androidLabel", d.androidLabel)
                    put("lastChecked", d.lastChecked)
                    put("switchedOffCount", d.switchedOffCount)
                }
            )
        }
        prefs.edit().putString("saved_devices_json", arr.toString()).apply()
    }

    private fun upsertSavedDevice(
        host: String,
        connectPort: String,
        mode: ConnectionMode,
        device: DeviceInfo? = null,
        checkedDate: String? = null
    ) {
        val h = host.trim().ifBlank { return }
        val id = "${mode.name}:$h"
        val cur = _ui.value
        val existing = cur.savedDevices.firstOrNull { it.id == id }
        val name = device?.fullName?.takeIf { it.isNotBlank() }
            ?: existing?.name
            ?: if (mode == ConnectionMode.THIS_PHONE) "This phone" else "Phone ($h)"
        val androidLabel = if (device != null) {
            "Android ${device.release}${if (device.skinName.isNotBlank()) " · ${device.skinName}" else ""}"
        } else {
            existing?.androidLabel ?: ""
        }
        val entry = SavedDevice(
            id = id,
            name = name,
            model = device?.model ?: existing?.model ?: "",
            host = h,
            connectPort = connectPort.ifBlank { existing?.connectPort ?: "" },
            mode = mode,
            androidLabel = androidLabel,
            lastChecked = checkedDate ?: existing?.lastChecked ?: "",
            switchedOffCount = cur.revertHistory.size
        )
        val updated = listOf(entry) + cur.savedDevices.filterNot { it.id == id }
        persistSavedDevices(updated)
        prefs.edit()
            .putString("active_device_id", entry.id)
            .putBoolean("onboarding_done", true)
            .apply()
        _ui.update { it.copy(savedDevices = updated, activeDeviceId = entry.id) }
    }

    fun selectSavedDevice(dev: SavedDevice) {
        prefs.edit()
            .putString("last_host", dev.host)
            .putString("last_connect_port", dev.connectPort)
            .putString("last_mode", dev.mode.name)
            .putString("active_device_id", dev.id)
            .apply()
        _ui.update {
            it.copy(
                activeDeviceId = dev.id,
                host = dev.host,
                connectPort = dev.connectPort,
                mode = dev.mode,
                showPairing = !it.pairedHosts.contains(dev.host),
                lastCheckedLabel = dev.lastChecked,
                step = WizardStep.CONNECT,
                error = null
            )
        }
    }

    fun removeSavedDevice(id: String) {
        val updated = _ui.value.savedDevices.filterNot { it.id == id }
        persistSavedDevices(updated)
        val newActive = if (_ui.value.activeDeviceId == id) updated.firstOrNull()?.id else _ui.value.activeDeviceId
        prefs.edit().putString("active_device_id", newActive ?: "").apply()
        _ui.update { it.copy(savedDevices = updated, activeDeviceId = newActive) }
    }

    private fun loadInitialState(): UiState {
        val paired = prefs.getStringSet("paired_hosts", emptySet())?.toSet() ?: emptySet()
        val lastHost = prefs.getString("last_host", "127.0.0.1") ?: "127.0.0.1"
        val lastPort = prefs.getString("last_connect_port", "") ?: ""
        val modeName = prefs.getString("last_mode", ConnectionMode.THIS_PHONE.name)
        val mode = runCatching { ConnectionMode.valueOf(modeName ?: "") }.getOrDefault(ConnectionMode.THIS_PHONE)
        val alreadyPaired = paired.contains(lastHost)
        val history = engine.loadRevertHistory()
        val haptics = prefs.getBoolean("haptics_enabled", true)
        val keepAwake = prefs.getBoolean("keep_screen_on", true)
        val lastChecked = prefs.getString("last_checked_label", "") ?: ""
        val saved = loadSavedDevices()
        val activeId = prefs.getString("active_device_id", null)?.takeIf { id -> saved.any { it.id == id } }
            ?: saved.firstOrNull()?.id
        val onboardingDone = prefs.getBoolean("onboarding_done", false) || saved.isNotEmpty() || history.isNotEmpty()
        return UiState(
            step = if (onboardingDone) WizardStep.HOME else WizardStep.LANDING,
            mode = mode,
            host = lastHost,
            connectPort = lastPort,
            pairedHosts = paired,
            showPairing = !alreadyPaired,
            revertHistory = history,
            hapticsEnabled = haptics,
            keepScreenOn = keepAwake,
            lastCheckedLabel = lastChecked,
            savedDevices = saved,
            activeDeviceId = activeId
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
        upsertSavedDevice(h, port, _ui.value.mode)
    }

    fun toggleShowPairing() = _ui.update { it.copy(showPairing = !it.showPairing) }

    fun setMode(mode: ConnectionMode) {
        prefs.edit().putString("last_mode", mode.name).apply()
        _ui.update {
            val newHost = when (mode) {
                ConnectionMode.THIS_PHONE -> "127.0.0.1"
                ConnectionMode.USB_OTG -> "usb"
                ConnectionMode.ANOTHER_PHONE -> prefs.getString("last_host", "")?.takeIf { h -> h != "127.0.0.1" && h != "usb" } ?: ""
            }
            it.copy(
                mode = mode,
                host = newHost,
                showPairing = mode != ConnectionMode.USB_OTG && !it.pairedHosts.contains(newHost),
                error = null
            )
        }
        if (mode == ConnectionMode.USB_OTG) refreshUsbDevices()
    }

    fun updateHost(v: String) = _ui.update { it.copy(host = v) }
    fun updateConnectPort(v: String) = _ui.update { it.copy(connectPort = v.filter(Char::isDigit)) }
    fun updatePairPort(v: String) = _ui.update { it.copy(pairPort = v.filter(Char::isDigit)) }
    fun updatePairCode(v: String) = _ui.update { it.copy(pairCode = v.filter(Char::isDigit).take(6)) }
    fun updateSearch(v: String) = _ui.update { it.copy(searchQuery = v) }
    fun setActiveGroup(g: CandidateGroup) = _ui.update { it.copy(activeGroup = g) }
    fun setSortMode(m: SortMode) = _ui.update { it.copy(sortMode = m) }
    fun setRefusalPolicy(p: RefusalPolicy) = _ui.update { it.copy(refusalPolicy = p) }
    fun clearError() = _ui.update { it.copy(error = null) }
    fun goToStep(step: WizardStep) {
        syncConnectionState()
        _ui.update { it.copy(step = step, error = null) }
    }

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
        if (_ui.value.busy) return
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
                _ui.update { it.copy(status = "Paired! Connecting...") }
                val cPort = s.connectPort.toIntOrNull()
                if (cPort != null) {
                    doConnectDirect(s.host, cPort)
                } else if (s.mode == ConnectionMode.THIS_PHONE) {
                    doAutoConnectLocal()
                } else {
                    _ui.update { it.copy(busy = false, status = "Paired! Enter Connect Port from the main Wireless debugging screen and tap Connect & Scan.") }
                }
            }.onFailure { err ->
                _ui.update { it.copy(busy = false, error = err.message ?: "Pairing failed") }
            }
        }
    }

    fun connectDirect() {
        if (_ui.value.busy) return
        val s = _ui.value
        val port = s.connectPort.toIntOrNull() ?: if (s.mode == ConnectionMode.ANOTHER_PHONE) 5555 else null
        if (s.host.isBlank() || port == null) {
            _ui.update { it.copy(error = "Enter host IP and connect port (default 5555 for legacy ADB).") }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null) }
            doConnectDirect(s.host, port)
        }
    }

    private suspend fun doConnectDirect(host: String, port: Int) {
        _ui.update { it.copy(status = "Connecting to $host:$port...") }
        val res = adb.connect(host, port)
        res.onSuccess {
            savePaired(host, port.toString())
            adb.stopDiscovery()
            _ui.update { it.copy(busy = false, isConnected = true, status = "Connected to $host:$port", step = WizardStep.SCAN) }
            runScan()
        }.onFailure { err ->
            _ui.update { it.copy(busy = false, isConnected = false, error = err.message ?: "Connection failed") }
        }
    }

    fun autoConnectLocal() {
        if (_ui.value.busy) return
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null) }
            doAutoConnectLocal()
        }
    }

    private suspend fun doAutoConnectLocal() {
        _ui.update { it.copy(status = "Auto-connecting to Wireless Debugging on this phone...") }
        val res = adb.autoConnectLocal(7000)
        res.onSuccess {
            savePaired("127.0.0.1")
            adb.stopDiscovery()
            _ui.update { it.copy(busy = false, isConnected = true, status = "Connected to this phone!", step = WizardStep.SCAN) }
            runScan()
        }.onFailure { err ->
            _ui.update { it.copy(busy = false, isConnected = false, error = err.message ?: "Auto-connect failed") }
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
        if (_ui.value.busy) return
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
                if (!adb.isConnected) {
                    appendScanLog("→ Connection dropped — attempting auto-reconnect…")
                    val reconnected = adb.ensureConnected(forceReconnect = true)
                    if (!reconnected) {
                        throw AdbDisconnectedException("ADB disconnected. Tap Reconnect or open Connect tab.")
                    }
                    _ui.update { it.copy(isConnected = true) }
                    appendScanLog("✓ Reconnected!")
                }
                if (rules.cachedDatabaseCount() == 0) {
                    appendScanLog("→ Downloading UAD-ng database for full app classification…")
                    val dbRes = rules.downloadDatabase()
                    dbRes.onSuccess { count ->
                        _ui.update { it.copy(uadCount = count) }
                        appendScanLog("✓ UAD-ng database ready ($count packages).")
                    }.onFailure { err ->
                        appendScanLog("⚠ Offline fallback (built-in safety rules only): ${err.message}")
                    }
                }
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
                val checkedDate = java.text.SimpleDateFormat("d MMM, HH:mm", java.util.Locale.US).format(java.util.Date())
                prefs.edit().putString("last_checked_label", checkedDate).apply()
                upsertSavedDevice(_ui.value.host, _ui.value.connectPort, _ui.value.mode, device = device, checkedDate = checkedDate)
                _ui.update {
                    it.copy(
                        busy = false,
                        scan = scan,
                        candidates = scan.candidates,
                        lastCheckedLabel = checkedDate,
                        status = "Scan complete in ${it.scanElapsedSec}s · ${scan.candidates.size} items",
                        step = WizardStep.REVIEW
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                val disconnected = adb.isConnectionLostError(e)
                val msg = if (disconnected) {
                    "ADB connection lost. Tap Reconnect above (or re-open Connect tab)."
                } else {
                    "Scan failed: ${e.javaClass.simpleName}: ${e.message}"
                }
                _ui.update {
                    it.copy(
                        busy = false,
                        isConnected = if (disconnected) false else it.isConnected,
                        error = msg,
                        status = if (disconnected) "Disconnected" else "Scan failed",
                        scanSteps = it.scanSteps.map { st ->
                            if (st.state == ScanStepState.RUNNING) st.copy(state = ScanStepState.FAILED, detail = e.message ?: "failed") else st
                        }
                    )
                }
                appendScanLog("✕ $msg")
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
        if (group == CandidateGroup.PROBABLY_YOURS && selected) return
        _ui.update { st ->
            st.copy(candidates = st.candidates.map {
                if (it.group == group) it.copy(selected = selected) else it
            })
        }
    }

    fun applySelected() {
        if (_ui.value.busy) return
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
            var res: List<ExecutionEntry> = emptyList()
            try {
                if (!adb.isConnected && !adb.ensureConnected(forceReconnect = true)) {
                    throw AdbDisconnectedException("ADB disconnected. Tap Reconnect before applying changes.")
                }
                res = engine.applyCandidates(
                    device = scan.device,
                    selected = allowed,
                    policy = s.refusalPolicy,
                    alreadyDisabled = scan.before.rawDisabled,
                    onEntry = { entry ->
                        _ui.update { it.copy(logs = listOf(entry) + it.logs) }
                    }
                ) { cur, tot, msg ->
                    _ui.update { it.copy(progressCurrent = cur, progressTotal = tot, status = "[$cur/$tot] $msg") }
                }
                val updatedHistory = engine.recordSuccessfulChanges(scan.device, res)
                val disconnectedMidway = res.any { !it.success && it.message.contains("disconnected", true) }
                _ui.update {
                    it.copy(
                        busy = false,
                        isConnected = if (disconnectedMidway) false else adb.isConnected,
                        logs = res,
                        revertHistory = updatedHistory,
                        error = if (disconnectedMidway) "ADB disconnected midway. Completed items were saved to Revert tab." else null,
                        status = "Done: ${res.count { e -> e.success }} succeeded, ${res.count { e -> !e.success }} failed."
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (res.isNotEmpty()) {
                    val saved = engine.recordSuccessfulChanges(scan.device, res)
                    _ui.update { it.copy(revertHistory = saved, logs = res) }
                }
                val disconnected = adb.isConnectionLostError(e)
                _ui.update {
                    it.copy(
                        busy = false,
                        isConnected = if (disconnected) false else it.isConnected,
                        error = if (disconnected) "ADB disconnected. Tap Reconnect and try again." else "Apply failed: ${e.message}"
                    )
                }
            }
        }
    }

    fun applyFallbacksForFailed() {
        if (_ui.value.busy) return
        val s = _ui.value
        val scan = s.scan ?: return
        val failed = s.logs.filter { !it.success && it.fallbackAction != null }
        if (failed.isEmpty()) return
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null, status = "Applying fallback to ${failed.size} refused item(s)...") }
            val extra = mutableListOf<ExecutionEntry>()
            try {
                if (!adb.isConnected && !adb.ensureConnected(forceReconnect = true)) {
                    throw AdbDisconnectedException("ADB disconnected. Tap Reconnect first.")
                }
                for ((idx, entry) in failed.withIndex()) {
                    val c = s.candidates.firstOrNull { it.packageName == entry.packageName } ?: continue
                    if (c.isAlreadyOff) continue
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
            } catch (e: Throwable) {
                val updatedHistory = if (extra.isNotEmpty()) engine.recordSuccessfulChanges(scan.device, extra) else _ui.value.revertHistory
                val disconnected = adb.isConnectionLostError(e)
                _ui.update {
                    it.copy(
                        busy = false,
                        isConnected = if (disconnected) false else it.isConnected,
                        logs = it.logs + extra,
                        revertHistory = updatedHistory,
                        error = if (disconnected) "ADB disconnected during fallback. Completed items saved to Revert tab." else "Fallback error: ${e.message}"
                    )
                }
            }
        }
    }

    fun revertOne(record: RevertRecord) {
        if (_ui.value.busy) return
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null, status = "Reverting ${record.displayName}...") }
            if (!adb.isConnected && !adb.ensureConnected(forceReconnect = true)) {
                _ui.update { it.copy(busy = false, isConnected = false, error = "ADB disconnected. Tap Reconnect first to revert.") }
                return@launch
            }
            val (ok, msg) = engine.revertRecord(record)
            val updated = if (ok) engine.removeRevertRecord(record.id) else _ui.value.revertHistory
            val line = "${if (ok) "✓" else "✕"} ${record.displayName} (${record.actionLabel}): $msg"
            _ui.update {
                it.copy(
                    busy = false,
                    isConnected = adb.isConnected,
                    revertHistory = updated,
                    revertLogs = (listOf(line) + it.revertLogs).take(50),
                    status = if (ok) "Reverted ${record.displayName}." else "Revert failed: $msg",
                    error = if (ok) null else "Could not revert ${record.displayName}: $msg"
                )
            }
        }
    }

    fun revertAll() {
        if (_ui.value.busy) return
        val list = _ui.value.revertHistory.toList()
        if (list.isEmpty()) return
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null, status = "Reverting ${list.size} change(s)...") }
            if (!adb.isConnected && !adb.ensureConnected(forceReconnect = true)) {
                _ui.update { it.copy(busy = false, isConnected = false, error = "ADB disconnected. Tap Reconnect first to revert.") }
                return@launch
            }
            var okCount = 0
            var failCount = 0
            var stoppedDisconnect = false
            val newLogs = mutableListOf<String>()
            for ((idx, rec) in list.withIndex()) {
                _ui.update { it.copy(status = "[${idx + 1}/${list.size}] Reverting ${rec.displayName}...") }
                val (ok, msg) = engine.revertRecord(rec)
                if (ok) {
                    okCount++
                    val updated = engine.removeRevertRecord(rec.id)
                    _ui.update { it.copy(revertHistory = updated) }
                } else {
                    failCount++
                    if (!adb.isConnected || msg.contains("disconnected", true) || msg.contains("connect() must be called first", true)) {
                        stoppedDisconnect = true
                        newLogs.add("✕ ${rec.displayName}: $msg (stopped — ADB disconnected)")
                        break
                    }
                }
                newLogs.add("${if (ok) "✓" else "✕"} ${rec.displayName}: $msg")
            }
            _ui.update {
                it.copy(
                    busy = false,
                    isConnected = if (stoppedDisconnect) false else adb.isConnected,
                    revertLogs = (newLogs.asReversed() + it.revertLogs).take(50),
                    error = if (stoppedDisconnect) "ADB disconnected during revert. $okCount restored; reconnect to finish the rest." else null,
                    status = "Revert complete: $okCount restored, $failCount failed. Reboot recommended if system apps were restored."
                )
            }
        }
    }

    fun rebootDevice() {
        if (_ui.value.busy) return
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null, status = "Sending reboot command...") }
            val res = adb.reboot()
            res.onSuccess {
                _ui.update { it.copy(busy = false, isConnected = false, status = "Reboot sent. Reconnect after unlock to measure Report.") }
            }.onFailure { err ->
                _ui.update { it.copy(busy = false, isConnected = false, error = err.message ?: "Reboot failed") }
            }
        }
    }

    fun generateReport() {
        if (_ui.value.busy) return
        val s = _ui.value
        val scan = s.scan ?: return
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null, status = "Capturing after measurements & building report...") }
            try {
                if (!adb.isConnected && !adb.ensureConnected(forceReconnect = true)) {
                    throw AdbDisconnectedException("ADB disconnected. Tap Reconnect before measuring report.")
                }
                val rep = engine.buildReport(scan, s.logs)
                _ui.update { it.copy(busy = false, isConnected = adb.isConnected, report = rep, step = WizardStep.REPORT, status = "Report ready.") }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                val disconnected = adb.isConnectionLostError(e)
                _ui.update {
                    it.copy(
                        busy = false,
                        isConnected = if (disconnected) false else it.isConnected,
                        error = if (disconnected) "ADB connection lost. Tap Reconnect and retry Measure Report." else "Report failed: ${e.message}"
                    )
                }
            }
        }
    }

    fun shareExport(fileName: String) {
        try {
            val app = getApplication<Application>()
            val file = File(app.filesDir, "exports/$fileName")
            if (!file.exists()) {
                _ui.update { it.copy(error = "File $fileName not generated yet. Apply changes or measure report first.") }
                return
            }
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = when {
                    fileName.endsWith(".csv") -> "text/csv"
                    fileName.endsWith(".md") -> "text/markdown"
                    else -> "text/plain"
                }
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Clean My Phone $fileName")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            app.startActivity(Intent.createChooser(intent, "Share $fileName").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            _ui.update { it.copy(error = "Could not share $fileName: ${e.message}") }
        }
    }

    fun exportRestoreZip(uri: Uri) {
        viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                val count = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    var entries = 0
                    app.contentResolver.openOutputStream(uri)?.use { os ->
                        ZipOutputStream(os).use { zos ->
                            val candidates = listOf(
                                File(app.filesDir, "rollback_history.json") to "rollback_history.json",
                                File(app.filesDir, "exports/rollback.sh") to "rollback.sh",
                                File(app.filesDir, "exports/rollback.bat") to "rollback.bat",
                                File(app.filesDir, "exports/removal_log.csv") to "removal_log.csv"
                            )
                            candidates.forEach { (file, entryName) ->
                                if (file.exists()) {
                                    zos.putNextEntry(ZipEntry(entryName))
                                    file.inputStream().use { it.copyTo(zos) }
                                    zos.closeEntry()
                                    entries++
                                }
                            }
                            if (entries == 0) {
                                zos.putNextEntry(ZipEntry("restore_point.txt"))
                                zos.write("Clean My Phone restore point: no actions saved yet.\n".toByteArray())
                                zos.closeEntry()
                                entries = 1
                            }
                        }
                    } ?: throw IllegalStateException("Could not open selected destination.")
                    entries
                }
                _ui.update { it.copy(status = "Saved restore point zip ($count file(s)).", error = null) }
            } catch (e: Exception) {
                _ui.update { it.copy(error = "Could not save zip: ${e.message}") }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        adb.stopDiscovery()
    }
}
