package com.cleanphone.debloat

enum class ConnectionMode {
    THIS_PHONE,
    ANOTHER_PHONE,
    USB_OTG
}

enum class WizardStep {
    LANDING,
    HOME,
    CONNECT,
    SCAN,
    REVIEW,
    APPLY,
    REPORT,
    SWITCHED_OFF,
    REVERT,
    SETTINGS,
    PROBLEM_REPORT
}

enum class ScanStepState {
    PENDING,
    RUNNING,
    DONE,
    FAILED
}

data class ScanStep(
    val id: Int,
    val title: String,
    val estimate: String,
    val state: ScanStepState = ScanStepState.PENDING,
    val detail: String = "",
    val durationMs: Long? = null
)

enum class CandidateGroup(val label: String) {
    GROUP_A("Ads & Feeds"),
    GROUP_B_RECOMMENDED("Recommended"),
    GROUP_B_ADVANCED("Advanced"),
    GROUP_B_EXPERT("Expert (Caution)"),
    GROUP_C("Background Limit"),
    PROBABLY_YOURS("Your apps")
}

enum class SortMode(val label: String) {
    DEFAULT("Default"),
    SIZE("Largest size"),
    RAM("Highest RAM")
}

enum class DebloatAction(val label: String) {
    UNINSTALL("uninstall"),
    DISABLE("disable"),
    HIDE("hide"),
    MUTE("mute"),
    RESTRICT_OVERLAY("restrict"),
    BG_RESTRICT("bg-restrict")
}

enum class RefusalPolicy(val label: String) {
    ASK("Ask at end"),
    DISABLE("Disable"),
    RESTRICT("Restrict bg"),
    LEAVE("Leave")
}

data class DiscoveredEndpoint(
    val name: String,
    val host: String,
    val port: Int,
    val serviceType: String
)

data class SavedDevice(
    val id: String,
    val name: String,
    val model: String = "",
    val host: String,
    val connectPort: String = "",
    val mode: ConnectionMode = ConnectionMode.THIS_PHONE,
    val androidLabel: String = "",
    val lastChecked: String = "",
    val switchedOffCount: Int = 0
)

data class DeviceInfo(
    val manufacturer: String = "",
    val brand: String = "",
    val model: String = "",
    val release: String = "",
    val sdk: Int = 0,
    val displayId: String = "",
    val skinName: String = "",
    val skinVersion: String = "",
    val carrier: String = "not reported",
    val isLowRam: Boolean = false,
    val isDeviceOwnerManaged: Boolean = false,
    val hasPlayStore: Boolean = true,
    val userCount: Int = 1,
    val limitsNote: String = ""
) {
    val fullName: String
        get() = if (brand.isNotBlank() && model.startsWith(brand, ignoreCase = true)) model else "$brand $model".trim()

    val isColorOsFamily: Boolean
        get() {
            val s = "$skinName $brand $manufacturer".lowercase()
            return s.contains("coloros") || s.contains("oxygenos") || s.contains("realme") || s.contains("oppo") || s.contains("oneplus")
        }

    val isVivoFamily: Boolean
        get() {
            val s = "$skinName $brand $manufacturer".lowercase()
            return s.contains("vivo") || s.contains("iqoo") || s.contains("funtouch") || s.contains("originos") || s.contains("vos")
        }

    val isSamsung: Boolean
        get() = brand.lowercase().contains("samsung") || manufacturer.lowercase().contains("samsung")

    val isXiaomiFamily: Boolean
        get() {
            val s = "$brand $manufacturer $skinName".lowercase()
            return s.contains("xiaomi") || s.contains("redmi") || s.contains("poco") || s.contains("miui") || s.contains("hyperos")
        }

    val isMotorola: Boolean
        get() = brand.lowercase().contains("motorola") || manufacturer.lowercase().contains("motorola")
}

data class MetricsSnapshot(
    val totalPackages: Int = 0,
    val systemPackages: Int = 0,
    val downloadedPackages: Int = 0,
    val disabledPackages: Int = 0,
    val dataUsedMb: Long? = null,
    val dataFreeMb: Long? = null,
    val totalRamMb: Long? = null,
    val usedRamMb: Long? = null,
    val freeRamMb: Long? = null,
    val uptimeSeconds: Long? = null,
    val pssByPackageKb: Map<String, Long> = emptyMap(),
    val diskSizeByPackageBytes: Map<String, Long> = emptyMap(),
    val rawPackages: Set<String> = emptySet(),
    val rawDisabled: Set<String> = emptySet()
)

data class UadEntry(
    val packageName: String,
    val list: String,
    val description: String,
    val dependencies: List<String>,
    val neededBy: List<String>,
    val removal: String
)

data class Candidate(
    val id: String,
    val packageName: String,
    val displayName: String,
    val subGroup: String,
    val description: String,
    val whatYouLose: String,
    val group: CandidateGroup,
    val action: DebloatAction,
    val source: String, // "UAD-ng" or "AI"
    val isDownloadedType: Boolean = false,
    val isAlreadyOff: Boolean = false,
    val isPartnerPreload: Boolean = false,
    val warning: String? = null,
    val sizeBytes: Long = 0L,
    val ramKb: Long = 0L,
    val selected: Boolean = false
)

data class ScanResult(
    val device: DeviceInfo,
    val before: MetricsSnapshot,
    val candidates: List<Candidate>,
    val protectedPackages: Map<String, String>,
    val safetyKept: List<Pair<String, String>>,
    val probablyYours: List<Pair<String, String>>,
    val glanceCheckedNote: String,
    val apkPaths: Map<String, String>,
    val overlayAllowed: Set<String>,
    val installExistingSupported: Boolean
)

data class ExecutionEntry(
    val timestamp: String,
    val packageName: String,
    val displayName: String,
    val group: CandidateGroup,
    val action: DebloatAction,
    val success: Boolean,
    val message: String,
    val rollbackCommands: List<String> = emptyList(),
    val fallbackAction: DebloatAction? = null,
    val fallbackApplied: Boolean = false
)

data class RevertRecord(
    val id: String,
    val timestamp: String,
    val deviceLabel: String,
    val packageName: String,
    val displayName: String,
    val actionLabel: String,
    val rollbackCommands: List<String>
)

data class ReportData(
    val device: DeviceInfo,
    val before: MetricsSnapshot,
    val after: MetricsSnapshot,
    val logs: List<ExecutionEntry>,
    val removedPssMb: Double,
    val estimatedStorageFreedMb: Double?,
    val disappearedUnexpected: List<String>,
    val appearedNew: List<String>,
    val reEnabledAfterBoot: List<String>,
    val rollbackSh: String,
    val rollbackBat: String,
    val removalCsv: String,
    val reportMarkdown: String
)
