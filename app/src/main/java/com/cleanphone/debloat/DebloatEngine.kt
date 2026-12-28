package com.cleanphone.debloat

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class DebloatEngine(
    private val context: Context,
    private val adb: AdbClient,
    private val rules: RulesEngine
) {
    private val promptVersion = "2026-12-18.2"

    private fun parseAllProps(raw: String): Map<String, String> {
        val map = HashMap<String, String>(512)
        val regex = Regex("""^\[([^\]]+)\]:\s*\[(.*)\]$""")
        for (line in raw.lines()) {
            val m = regex.matchEntire(line.trim()) ?: continue
            map[m.groupValues[1]] = m.groupValues[2]
        }
        return map
    }

    suspend fun identifyDevice(
        onLog: (String) -> Unit = {},
        onStep: (Int, ScanStepState, String, Long?) -> Unit = { _, _, _, _ -> }
    ): DeviceInfo {
        val t0 = System.currentTimeMillis()
        onStep(1, ScanStepState.RUNNING, "getprop", null)
        onLog("→ Running: getprop")
        val props = parseAllProps(adb.shell("getprop", timeoutMs = 15_000L))
        fun prop(name: String): String = props[name]?.trim() ?: ""

        val manufacturer = prop("ro.product.manufacturer")
        val brand = prop("ro.product.brand")
        val model = prop("ro.product.model")
        val release = prop("ro.build.version.release")
        val sdkRaw = prop("ro.build.version.sdk")
        val sdk = sdkRaw.toIntOrNull() ?: mapReleaseToSdk(release)
        val displayId = prop("ro.build.display.id")
        val oneui = prop("ro.build.version.oneui")
        val miui = prop("ro.miui.ui.version.name")
        val hyperos = prop("ro.mi.os.version.name")
        val opporom = prop("ro.build.version.opporom")
        val realmeui = prop("ro.build.version.realmeui")
        val oplusDisp = prop("ro.build.version.oplusrom.display")
        val vivoVer = prop("ro.vivo.os.version")
        val vivoName = prop("ro.vivo.os.name")
        val emui = prop("ro.build.version.emui")
        val magic = prop("ro.build.version.magic")
        val oxygen = prop("ro.oxygen.version")
        val simCarrier = prop("gsm.sim.operator.alpha")
        val netCarrier = prop("gsm.operator.alpha")
        val carrier = listOf(simCarrier, netCarrier)
            .map { it.trim(',', ' ') }
            .firstOrNull { it.isNotBlank() } ?: "not reported"
        val isLowRam = prop("ro.config.low_ram").equals("true", true)

        val (skinName, skinVer) = when {
            oneui.isNotBlank() -> "One UI" to oneui
            hyperos.isNotBlank() -> "HyperOS" to hyperos
            miui.isNotBlank() -> "MIUI" to miui
            realmeui.isNotBlank() -> "realme UI" to realmeui
            oxygen.isNotBlank() -> "OxygenOS" to oxygen
            oplusDisp.isNotBlank() -> "ColorOS" to oplusDisp
            opporom.isNotBlank() -> "ColorOS" to opporom
            vivoName.isNotBlank() -> vivoName to vivoVer
            magic.isNotBlank() -> "MagicOS" to magic
            emui.isNotBlank() -> "EMUI" to emui
            else -> "Android" to release
        }
        onStep(1, ScanStepState.DONE, "$brand $model • Android $release ($skinName)", System.currentTimeMillis() - t0)
        onLog("✓ Found $brand $model (Android $release, SDK $sdk, ${props.size} props)")

        val t1 = System.currentTimeMillis()
        onStep(2, ScanStepState.RUNNING, "pm list users & device_policy", null)
        onLog("→ Running: pm list users")
        val usersOut = adb.shell("pm list users", timeoutMs = 8_000L)
        val userCount = usersOut.lines().count { it.contains("UserInfo{") }.coerceAtLeast(1)

        onLog("→ Running: dumpsys device_policy")
        val policyOut = adb.shell("dumpsys device_policy", timeoutMs = 10_000L)
        val managed = policyOut.contains("Device Owner:", true) || policyOut.contains("Profile Owner:", true)

        onLog("→ Checking Google Play Store")
        val hasPlay = adb.shell("pm list packages --user 0 com.android.vending", timeoutMs = 8_000L).contains("com.android.vending")
        onStep(2, ScanStepState.DONE, "$userCount user(s) • Play Store: ${if (hasPlay) "Yes" else "No"}", System.currentTimeMillis() - t1)

        val limits = when {
            sdk < 21 -> "Android 4.4 or older: ADB cannot remove per-user apps without root."
            sdk in 21..22 -> "Android 5: system apps are hidden (pm hide), not uninstalled; storage freed comes mainly from downloaded apps."
            sdk in 23..25 -> "Android 6–7: system apps are disabled unless install-existing exists; notifications must be muted manually."
            sdk in 26..32 -> "Android 8–12L: app-store notification permission must be turned off manually in Settings."
            sdk >= 37 -> "Android 17+: preinstalled uninstall may be refused without root; disable fallback available."
            else -> "All standard ADB debloat commands supported."
        }

        return DeviceInfo(
            manufacturer = manufacturer,
            brand = brand,
            model = model,
            release = release,
            sdk = sdk,
            displayId = displayId,
            skinName = skinName,
            skinVersion = skinVer,
            carrier = carrier,
            isLowRam = isLowRam,
            isDeviceOwnerManaged = managed,
            hasPlayStore = hasPlay,
            userCount = userCount,
            limitsNote = limits
        )
    }

    suspend fun scan(
        device: DeviceInfo,
        onStatus: (String) -> Unit,
        onLog: (String) -> Unit = {},
        onStep: (Int, ScanStepState, String, Long?) -> Unit = { _, _, _, _ -> }
    ): ScanResult {
        val t3 = System.currentTimeMillis()
        onStatus("Listing installed apps...")
        onStep(3, ScanStepState.RUNNING, "pm list packages --user 0", null)
        onLog("→ Running: pm list packages --user 0 -f -u")
        val allWithPaths = parsePackagePaths(adb.shell("pm list packages --user 0 -f -u", timeoutMs = 15_000L))
        onLog("→ Running: pm list packages --user 0 (all/system/3rd/disabled)")
        val pkgList = parsePackages(adb.shell("pm list packages --user 0", timeoutMs = 12_000L))
        val sysList = parsePackages(adb.shell("pm list packages --user 0 -s", timeoutMs = 12_000L))
        val dlList = parsePackages(adb.shell("pm list packages --user 0 -3", timeoutMs = 12_000L))
        val disList = parsePackages(adb.shell("pm list packages --user 0 -d", timeoutMs = 12_000L))

        var installExistingOk = device.sdk >= 26
        if (device.sdk in 23..25) {
            val probe = adb.shell("cmd package install-existing", timeoutMs = 8_000L)
            installExistingOk = probe.contains("argument", true) || probe.contains("package", true)
        }
        onStep(3, ScanStepState.DONE, "${pkgList.size} total (${sysList.size} sys, ${dlList.size} user, ${disList.size} off)", System.currentTimeMillis() - t3)
        onLog("✓ Listed ${pkgList.size} packages")

        val t4 = System.currentTimeMillis()
        onStatus("Detecting protected roles...")
        onStep(4, ScanStepState.RUNNING, "Home, Dialer, SMS, Camera, WebView...", null)
        onLog("→ Detecting protected roles (Home, Keyboard, Dialer, SMS, Browser, WebView)")
        val protected = detectProtected(device)
        onStep(4, ScanStepState.DONE, "${protected.size} protected role package(s)", System.currentTimeMillis() - t4)
        onLog("✓ Protected ${protected.size} essential package(s)")

        val t5 = System.currentTimeMillis()
        onStatus("Checking pop-up overlay permissions...")
        onStep(5, ScanStepState.RUNNING, "cmd appops query-op SYSTEM_ALERT_WINDOW", null)
        onLog("→ Running: cmd appops query-op SYSTEM_ALERT_WINDOW allow")
        val overlayAllowed = if (device.sdk >= 24) {
            val q = adb.shell("cmd appops query-op SYSTEM_ALERT_WINDOW allow", timeoutMs = 10_000L)
            if (q.contains("Unknown", true) || q.contains("not found", true)) emptySet()
            else q.lines().map { it.trim() }.filter { it.contains('.') }.toSet()
        } else emptySet()
        onStep(5, ScanStepState.DONE, "${overlayAllowed.size} app(s) allowed to draw pop-ups", System.currentTimeMillis() - t5)

        val t6 = System.currentTimeMillis()
        onStatus("Measuring storage, RAM & uptime...")
        onStep(6, ScanStepState.RUNNING, "df /data, meminfo, diskstats", null)
        onLog("→ Running: df /data, dumpsys meminfo, dumpsys diskstats")
        val before = captureMetrics(pkgList, sysList, dlList, disList, includeDiskstats = true)
        onStep(6, ScanStepState.DONE, "Free: ${fmtMb(before.dataFreeMb)} • RAM free: ${fmtMb(before.freeRamMb)}", System.currentTimeMillis() - t6)

        val t7 = System.currentTimeMillis()
        val dbCount = rules.cachedDatabaseCount()
        onStatus("Classifying apps with UAD-ng rules...")
        onStep(7, ScanStepState.RUNNING, if (dbCount > 0) "Matching UAD-ng ($dbCount entries)" else "Built-in rules (offline)", null)
        onLog(if (dbCount > 0) "→ Classifying ${pkgList.size} packages against $dbCount UAD-ng entries" else "→ Classifying ${pkgList.size} packages (UAD-ng offline fallback)")
        val classified = rules.buildCandidates(
            device = device,
            installed = pkgList,
            downloaded = dlList,
            disabled = disList,
            apkPaths = allWithPaths,
            protectedPkgs = protected,
            overlayAllowed = overlayAllowed,
            installExistingSupported = installExistingOk
        )
        val ramByPkg = mutableMapOf<String, Long>()
        before.pssByPackageKb.forEach { (proc, kb) ->
            val owner = proc.substringBefore(':')
            ramByPkg[owner] = (ramByPkg[owner] ?: 0L) + kb
        }
        val enrichedCandidates = classified.candidates.map { c ->
            c.copy(
                sizeBytes = before.diskSizeByPackageBytes[c.packageName] ?: 0L,
                ramKb = ramByPkg[c.packageName] ?: 0L
            )
        }
        onStep(7, ScanStepState.DONE, "${enrichedCandidates.size} item(s) ready for review", System.currentTimeMillis() - t7)
        onLog("✓ Scan finished: ${enrichedCandidates.size} reviewable item(s)")

        return ScanResult(
            device = device,
            before = before,
            candidates = enrichedCandidates,
            protectedPackages = protected,
            safetyKept = classified.safetyKept,
            probablyYours = classified.probablyYours,
            glanceCheckedNote = classified.glanceNote,
            apkPaths = allWithPaths,
            overlayAllowed = overlayAllowed,
            installExistingSupported = installExistingOk
        )
    }

    suspend fun detectProtected(device: DeviceInfo): Map<String, String> {
        val map = linkedMapOf<String, String>()
        fun addPkg(raw: String, role: String) {
            extractPackageName(raw)?.let { map[it] = role }
        }

        if (device.sdk >= 24) {
            addPkg(adb.shell("cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME"), "Home screen")
            addPkg(adb.shell("cmd package resolve-activity --brief -a android.media.action.IMAGE_CAPTURE"), "Camera")
            addPkg(adb.shell("cmd package resolve-activity --brief -a android.intent.action.VIEW -d content://media/external/images/media/1 -t image/jpeg"), "Gallery")
        }
        addPkg(adb.shell("settings get secure default_input_method"), "Keyboard")

        if (device.sdk >= 29) {
            listOf(
                "android.app.role.DIALER" to "Dialer",
                "android.app.role.SMS" to "SMS",
                "android.app.role.BROWSER" to "Browser",
                "android.app.role.CALL_SCREENING" to "Caller ID",
                "android.app.role.ASSISTANT" to "Assistant"
            ).forEach { (role, label) ->
                adb.shell("cmd role get-role-holders $role").split(' ', '\n').forEach { addPkg(it, label) }
            }
        } else {
            addPkg(adb.shell("settings get secure dialer_default_application"), "Dialer")
            addPkg(adb.shell("settings get secure sms_default_application"), "SMS")
            addPkg(adb.shell("settings get secure assistant"), "Assistant")
        }

        adb.shell("settings get secure enabled_accessibility_services").split(':').forEach { addPkg(it, "Accessibility") }

        if (device.sdk >= 24) {
            val wv = adb.shell("dumpsys webviewupdate")
            Regex("""Current WebView package \(name, version\): \(([a-zA-Z0-9._-]+),""").find(wv)?.let {
                map[it.groupValues[1]] = "WebView"
            }
        } else {
            map["com.google.android.webview"] = "WebView"
            map["com.android.webview"] = "WebView"
        }

        return map
    }

    suspend fun captureMetrics(
        pkgs: Set<String>,
        sys: Set<String>,
        dl: Set<String>,
        dis: Set<String>,
        includeDiskstats: Boolean
    ): MetricsSnapshot {
        val dfOut = adb.shell("df /data")
        val (usedMb, freeMb) = parseDfData(dfOut)

        val uptimeOut = adb.shell("cat /proc/uptime")
        val uptimeSec = uptimeOut.substringBefore(' ').toDoubleOrNull()?.toLong()

        val memOut = adb.shell("dumpsys meminfo")
        val (totalRam, usedRam, freeRam, pssMap) = parseMeminfo(memOut)

        val diskMap = if (includeDiskstats) parseDiskstats(adb.shell("dumpsys diskstats")) else emptyMap()

        return MetricsSnapshot(
            totalPackages = pkgs.size,
            systemPackages = sys.size,
            downloadedPackages = dl.size,
            disabledPackages = dis.size,
            dataUsedMb = usedMb,
            dataFreeMb = freeMb,
            totalRamMb = totalRam,
            usedRamMb = usedRam,
            freeRamMb = freeRam,
            uptimeSeconds = uptimeSec,
            pssByPackageKb = pssMap,
            diskSizeByPackageBytes = diskMap,
            rawPackages = pkgs,
            rawDisabled = dis
        )
    }

    suspend fun applyCandidates(
        device: DeviceInfo,
        selected: List<Candidate>,
        policy: RefusalPolicy,
        alreadyDisabled: Set<String>,
        onEntry: (ExecutionEntry) -> Unit = {},
        onProgress: (Int, Int, String) -> Unit
    ): List<ExecutionEntry> {
        val results = mutableListOf<ExecutionEntry>()
        fun record(e: ExecutionEntry) {
            results.add(e)
            onEntry(e)
        }
        var colorOsAppOpsBlocked = false

        val ordered = selected.sortedWith(
            compareBy({ it.group.ordinal }, { it.action.ordinal })
        )

        ordered.forEachIndexed { idx, c ->
            onProgress(idx + 1, ordered.size, "${c.displayName} (${c.action.label})")
            val entry = try {
                executeOne(device, c, alreadyDisabled, colorOsAppOpsBlocked)
            } catch (e: AdbDisconnectedException) {
                val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                record(ExecutionEntry(ts, c.packageName, c.displayName, c.group, c.action, false, e.message ?: "ADB disconnected"))
                return results
            } catch (e: Throwable) {
                val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                record(ExecutionEntry(ts, c.packageName, c.displayName, c.group, c.action, false, "${e.javaClass.simpleName}: ${e.message}"))
                return@forEachIndexed
            }
            if (entry.message.contains("MANAGE_APP_OPS_MODES")) colorOsAppOpsBlocked = true

            if (!entry.success && policy != RefusalPolicy.ASK && policy != RefusalPolicy.LEAVE) {
                val fb = when {
                    policy == RefusalPolicy.DISABLE && entry.fallbackAction == DebloatAction.DISABLE -> DebloatAction.DISABLE
                    policy == RefusalPolicy.RESTRICT -> DebloatAction.BG_RESTRICT
                    else -> entry.fallbackAction
                }
                if (fb != null && !c.isAlreadyOff) {
                    val fbEntry = try {
                        executeOne(device, c.copy(action = fb), alreadyDisabled, colorOsAppOpsBlocked)
                    } catch (e: AdbDisconnectedException) {
                        record(entry)
                        return results
                    } catch (e: Throwable) {
                        record(entry)
                        return@forEachIndexed
                    }
                    record(entry)
                    record(fbEntry.copy(fallbackApplied = true))
                    return@forEachIndexed
                }
            }
            record(entry)
        }
        return results
    }

    suspend fun executeOne(
        device: DeviceInfo,
        c: Candidate,
        alreadyDisabled: Set<String>,
        appOpsBlocked: Boolean
    ): ExecutionEntry {
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val pkg = c.packageName
        val appopsPrefix = if (device.sdk >= 24) "cmd appops" else "appops"

        return when (c.action) {
            DebloatAction.UNINSTALL -> {
                val rollback = if (c.isDownloadedType) emptyList() else listOf("adb shell cmd package install-existing --user 0 $pkg")
                val out = adb.shell("pm uninstall --user 0 $pkg")
                val ok = out.contains("Success", true)
                val fb = when {
                    ok -> null
                    out.contains("non-disable", true) -> null
                    out.contains("not installed for 0", true) -> null
                    c.subGroup == "App stores" -> {
                        // A4 auto-mute fallback
                        val muteRes = executeMute(device, c, appOpsBlocked)
                        return ExecutionEntry(
                            ts, pkg, c.displayName, c.group, c.action, false,
                            "$out -> auto-muted: ${muteRes.message}",
                            rollback + muteRes.rollbackCommands
                        )
                    }
                    else -> DebloatAction.DISABLE
                }
                ExecutionEntry(ts, pkg, c.displayName, c.group, c.action, ok, out.ifBlank { "no output" }, if (ok) rollback else emptyList(), fb)
            }

            DebloatAction.DISABLE -> {
                if (pkg in alreadyDisabled) {
                    return ExecutionEntry(ts, pkg, c.displayName, c.group, c.action, true, "already disabled")
                }
                val out = adb.shell("pm disable-user --user 0 $pkg")
                val ok = out.contains("disabled-user", true)
                val fb = if (!ok && !out.contains("non-disable", true) && !out.contains("new state: default", true)) {
                    DebloatAction.BG_RESTRICT
                } else null
                ExecutionEntry(ts, pkg, c.displayName, c.group, c.action, ok, out.ifBlank { "no output" }, if (ok) listOf("adb shell pm enable --user 0 $pkg") else emptyList(), fb)
            }

            DebloatAction.HIDE -> {
                val out = adb.shell("pm hide --user 0 $pkg")
                val ok = out.contains("true", true)
                ExecutionEntry(ts, pkg, c.displayName, c.group, c.action, ok, out.ifBlank { "no output" }, if (ok) listOf("adb shell pm unhide --user 0 $pkg") else emptyList())
            }

            DebloatAction.RESTRICT_OVERLAY -> {
                if (appOpsBlocked) {
                    return ExecutionEntry(ts, pkg, c.displayName, c.group, c.action, false, "Skipped: MANAGE_APP_OPS_MODES blocked by ColorOS")
                }
                val prev = parseAppOpMode(adb.shell("$appopsPrefix get $pkg SYSTEM_ALERT_WINDOW"))
                val setOut = adb.shell("$appopsPrefix set $pkg SYSTEM_ALERT_WINDOW ignore")
                val check = adb.shell("$appopsPrefix get $pkg SYSTEM_ALERT_WINDOW")
                val ok = check.contains("ignore", true) && !setOut.contains("SecurityException")
                val rb = if (ok) listOf("adb shell $appopsPrefix set $pkg SYSTEM_ALERT_WINDOW $prev") else emptyList()
                ExecutionEntry(ts, pkg, c.displayName, c.group, c.action, ok, if (ok) "ok (ignore)" else setOut.ifBlank { check }, rb)
            }

            DebloatAction.MUTE -> executeMute(device, c, appOpsBlocked)

            DebloatAction.BG_RESTRICT -> {
                val rb = mutableListOf<String>()
                val msgs = mutableListOf<String>()
                var anyOk = false

                if (!appOpsBlocked) {
                    val ops = buildList {
                        if (device.sdk >= 28) add("RUN_ANY_IN_BACKGROUND")
                        if (device.sdk >= 24) add("RUN_IN_BACKGROUND")
                    }
                    for (op in ops) {
                        val prev = parseAppOpMode(adb.shell("$appopsPrefix get $pkg $op"))
                        val out = adb.shell("$appopsPrefix set $pkg $op ignore")
                        if (out.contains("MANAGE_APP_OPS_MODES")) {
                            msgs.add("$op: MANAGE_APP_OPS_MODES")
                            break
                        }
                        val chk = adb.shell("$appopsPrefix get $pkg $op")
                        if (chk.contains("ignore", true)) {
                            anyOk = true
                            rb.add("adb shell $appopsPrefix set $pkg $op $prev")
                        } else msgs.add("$op: ${out.ifBlank { chk }}")
                    }
                } else {
                    msgs.add("appops skipped (ColorOS block)")
                }

                if (device.sdk >= 30) {
                    val prevCode = adb.shell("am get-standby-bucket $pkg").trim().toIntOrNull()
                    if (prevCode == 5 || prevCode == 50) {
                        msgs.add("bucket=$prevCode (exempt/never, kept)")
                    } else {
                        val prevBucket = bucketName(prevCode)
                        adb.shell("am set-standby-bucket $pkg restricted")
                        val afterBucket = adb.shell("am get-standby-bucket $pkg").trim()
                        if (afterBucket == "45") {
                            anyOk = true
                            if (prevBucket != null && prevBucket != "restricted") {
                                rb.add("adb shell am set-standby-bucket $pkg $prevBucket")
                            }
                            msgs.add("bucket=45")
                        } else msgs.add("bucket=$afterBucket")
                    }
                }

                ExecutionEntry(ts, pkg, c.displayName, c.group, c.action, anyOk, msgs.joinToString("; ").ifBlank { "ok" }, rb)
            }
        }
    }

    private suspend fun executeMute(device: DeviceInfo, c: Candidate, appOpsBlocked: Boolean): ExecutionEntry {
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val pkg = c.packageName
        val appopsPrefix = if (device.sdk >= 24) "cmd appops" else "appops"
        val rb = mutableListOf<String>()
        val msgs = mutableListOf<String>()
        var anyOk = false

        if (device.sdk >= 33) {
            val dumpBefore = adb.shell("dumpsys package $pkg")
            val wasGranted = dumpBefore.contains("android.permission.POST_NOTIFICATIONS: granted=true")
            val r1 = adb.shell("pm revoke $pkg android.permission.POST_NOTIFICATIONS")
            adb.shell("pm set-permission-flags $pkg android.permission.POST_NOTIFICATIONS user-set user-fixed")
            val dumpAfter = adb.shell("dumpsys package $pkg")
            if (dumpAfter.contains("POST_NOTIFICATIONS: granted=false")) {
                anyOk = true
                msgs.add("POST_NOTIFICATIONS revoked")
                if (wasGranted) {
                    rb.add("adb shell pm clear-permission-flags $pkg android.permission.POST_NOTIFICATIONS user-set user-fixed")
                    rb.add("adb shell pm grant $pkg android.permission.POST_NOTIFICATIONS")
                }
            } else {
                msgs.add("POST_NOTIFICATIONS failed: ${r1.take(60)}")
            }
        }

        if (!appOpsBlocked) {
            val ops = buildList {
                if (device.sdk >= 33) add("POST_NOTIFICATION")
                if (device.sdk >= 28) add("RUN_ANY_IN_BACKGROUND")
                if (device.sdk >= 24) add("RUN_IN_BACKGROUND")
            }
            for (op in ops) {
                val prev = parseAppOpMode(adb.shell("$appopsPrefix get $pkg $op"))
                val out = adb.shell("$appopsPrefix set $pkg $op ignore")
                if (out.contains("MANAGE_APP_OPS_MODES")) {
                    msgs.add("$op blocked (MANAGE_APP_OPS_MODES)")
                    break
                }
                val chk = adb.shell("$appopsPrefix get $pkg $op")
                if (chk.contains("ignore", true)) {
                    anyOk = true
                    rb.add("adb shell $appopsPrefix set $pkg $op $prev")
                }
            }
        }
        return ExecutionEntry(ts, pkg, c.displayName, c.group, DebloatAction.MUTE, anyOk, msgs.joinToString("; ").ifBlank { "manual mute needed" }, rb)
    }

    suspend fun buildReport(scan: ScanResult, logs: List<ExecutionEntry>): ReportData {
        val pkgs = parsePackages(adb.shell("pm list packages --user 0"))
        val sys = parsePackages(adb.shell("pm list packages --user 0 -s"))
        val dl = parsePackages(adb.shell("pm list packages --user 0 -3"))
        val dis = parsePackages(adb.shell("pm list packages --user 0 -d"))
        val after = captureMetrics(pkgs, sys, dl, dis, includeDiskstats = false)

        val okRemoved = logs.filter { it.success && (it.action == DebloatAction.UNINSTALL || it.action == DebloatAction.DISABLE || it.action == DebloatAction.HIDE) }
            .map { it.packageName }
            .toSet()

        val reEnabled = logs.filter { it.success && it.action == DebloatAction.DISABLE }
            .map { it.packageName }
            .filter { it !in dis }

        val actuallyGoneOrDisabled = okRemoved.filter { it !in pkgs || it in dis }.toSet()

        val removedPssKb = scan.before.pssByPackageKb.entries.sumOf { (proc, kb) ->
            val owner = proc.substringBefore(':')
            if (owner in actuallyGoneOrDisabled) kb else 0L
        }
        val removedPssMb = removedPssKb / 1024.0

        val estDiskBytes = if (scan.before.diskSizeByPackageBytes.isNotEmpty()) {
            actuallyGoneOrDisabled.sumOf { scan.before.diskSizeByPackageBytes[it] ?: 0L }
        } else null

        val disappeared = (scan.before.rawPackages - pkgs).sorted()
        val okUninstalls = logs.filter { it.success && it.action == DebloatAction.UNINSTALL }.map { it.packageName }.toSet()
        val unexpectedGone = disappeared.filter { it !in okUninstalls }
        val appeared = (pkgs - scan.before.rawPackages).sorted()

        val rollbackLines = logs.asReversed().flatMap { it.rollbackCommands }.distinct()
        val rollbackSh = buildString {
            append("#!/bin/sh\n")
            append("# Generated by Clean My Phone (prompt $promptVersion) for ${scan.device.brand} ${scan.device.model}\n")
            rollbackLines.forEach { append("$it\n") }
        }
        val rollbackBat = buildString {
            append("@echo off\r\n")
            append("set ADB=adb\r\n")
            append("REM Generated by Clean My Phone (prompt $promptVersion) for ${scan.device.brand} ${scan.device.model}\r\n")
            rollbackLines.forEach { line ->
                val batLine = line.replaceFirst("adb ", "%ADB% ")
                append("$batLine\r\n")
            }
        }
        val csv = buildString {
            append("time,package,group,action,result\n")
            logs.forEach { e ->
                val msg = e.message.replace(',', ';').replace('\n', ' ')
                append("${e.timestamp},${e.packageName},${e.group.name},${e.action.label},${if (e.success) "Success" else "Failed"}: $msg\n")
            }
        }

        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val md = buildString {
            append("# Clean My Phone Report\n")
            append("Prompt version: $promptVersion\n")
            append("Device: ${scan.device.brand} ${scan.device.model} (Android ${scan.device.release}, SDK ${scan.device.sdk}, ${scan.device.skinName} ${scan.device.skinVersion})\n")
            append("Date: $dateStr\n\n")
            append("| Measure | Before | After | Change |\n")
            append("|---|---:|---:|---:|\n")
            append("| Apps installed | ${scan.before.totalPackages} | ${after.totalPackages} | ${after.totalPackages - scan.before.totalPackages} |\n")
            append("| System apps | ${scan.before.systemPackages} | ${after.systemPackages} | ${after.systemPackages - scan.before.systemPackages} |\n")
            append("| Downloaded apps | ${scan.before.downloadedPackages} | ${after.downloadedPackages} | ${after.downloadedPackages - scan.before.downloadedPackages} |\n")
            append("| Disabled apps | ${scan.before.disabledPackages} | ${after.disabledPackages} | ${after.disabledPackages - scan.before.disabledPackages} |\n")
            append("| Storage used (/data) | ${fmtMb(scan.before.dataUsedMb)} | ${fmtMb(after.dataUsedMb)} | ${deltaMb(scan.before.dataUsedMb, after.dataUsedMb)} |\n")
            append("| Storage free (/data) | ${fmtMb(scan.before.dataFreeMb)} | ${fmtMb(after.dataFreeMb)} | ${deltaMb(scan.before.dataFreeMb, after.dataFreeMb)} |\n")
            append("| RAM used by removed apps (PSS) | ${"%.1f MB".format(Locale.US, removedPssMb)} | 0 MB | -${"%.1f MB".format(Locale.US, removedPssMb)} |\n")
            append("| Used RAM (whole phone) | ${fmtMb(scan.before.usedRamMb)} | ${fmtMb(after.usedRamMb)} | ${deltaMb(scan.before.usedRamMb, after.usedRamMb)} |\n")
            append("| Free RAM (whole phone) | ${fmtMb(scan.before.freeRamMb)} | ${fmtMb(after.freeRamMb)} | ${deltaMb(scan.before.freeRamMb, after.freeRamMb)} |\n")
            append("| Uptime | ${fmtSec(scan.before.uptimeSeconds)} | ${fmtSec(after.uptimeSeconds)} | — |\n\n")
            append("Estimated storage freed (diskstats): ${estDiskBytes?.let { "%.1f MB".format(Locale.US, it / (1024.0 * 1024.0)) } ?: "not measured"}\n")
        }

        saveExports(rollbackSh, rollbackBat, csv, md)

        return ReportData(
            device = scan.device,
            before = scan.before,
            after = after,
            logs = logs,
            removedPssMb = removedPssMb,
            estimatedStorageFreedMb = estDiskBytes?.let { it / (1024.0 * 1024.0) },
            disappearedUnexpected = unexpectedGone,
            appearedNew = appeared,
            reEnabledAfterBoot = reEnabled,
            rollbackSh = rollbackSh,
            rollbackBat = rollbackBat,
            removalCsv = csv,
            reportMarkdown = md
        )
    }

    private fun saveExports(sh: String, bat: String, csv: String, md: String) {
        val dir = File(context.filesDir, "exports").apply { mkdirs() }
        File(dir, "rollback.sh").writeText(sh)
        File(dir, "rollback.bat").writeText(bat)
        File(dir, "removal_log.csv").writeText(csv)
        File(dir, "report.md").writeText(md)
    }

    private fun rollbackHistoryFile(): File = File(context.filesDir, "rollback_history.json")

    fun loadRevertHistory(): List<RevertRecord> {
        val file = rollbackHistoryFile()
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val cmdsArr = o.getJSONArray("rollbackCommands")
                    val cmds = (0 until cmdsArr.length()).map { cmdsArr.getString(it) }
                    add(
                        RevertRecord(
                            id = o.getString("id"),
                            timestamp = o.getString("timestamp"),
                            deviceLabel = o.optString("deviceLabel", ""),
                            packageName = o.getString("packageName"),
                            displayName = o.optString("displayName", o.getString("packageName")),
                            actionLabel = o.optString("actionLabel", ""),
                            rollbackCommands = cmds
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeRevertHistory(records: List<RevertRecord>) {
        val arr = JSONArray()
        records.forEach { r ->
            val o = JSONObject()
                .put("id", r.id)
                .put("timestamp", r.timestamp)
                .put("deviceLabel", r.deviceLabel)
                .put("packageName", r.packageName)
                .put("displayName", r.displayName)
                .put("actionLabel", r.actionLabel)
                .put("rollbackCommands", JSONArray(r.rollbackCommands))
            arr.put(o)
        }
        rollbackHistoryFile().writeText(arr.toString())
    }

    fun recordSuccessfulChanges(device: DeviceInfo, entries: List<ExecutionEntry>): List<RevertRecord> {
        val existing = loadRevertHistory().toMutableList()
        val label = "${device.brand} ${device.model}".trim()
        val newOnes = entries
            .filter { it.success && it.rollbackCommands.isNotEmpty() }
            .map { e ->
                RevertRecord(
                    id = UUID.randomUUID().toString(),
                    timestamp = e.timestamp,
                    deviceLabel = label,
                    packageName = e.packageName,
                    displayName = e.displayName,
                    actionLabel = e.action.label,
                    rollbackCommands = e.rollbackCommands
                )
            }
        // Newest first so revert-all undoes latest change first
        val merged = newOnes.asReversed() + existing
        writeRevertHistory(merged)
        saveRollbackScriptsFromRecords(label, merged)
        return merged
    }

    fun removeRevertRecord(id: String): List<RevertRecord> {
        val updated = loadRevertHistory().filterNot { it.id == id }
        writeRevertHistory(updated)
        saveRollbackScriptsFromRecords(updated.firstOrNull()?.deviceLabel ?: "saved", updated)
        return updated
    }

    private fun saveRollbackScriptsFromRecords(deviceLabel: String, records: List<RevertRecord>) {
        val dir = File(context.filesDir, "exports").apply { mkdirs() }
        val lines = records.flatMap { it.rollbackCommands }.distinct()
        val sh = buildString {
            append("#!/bin/sh\n")
            append("# Generated by Clean My Phone (prompt $promptVersion) for $deviceLabel\n")
            lines.forEach { append("$it\n") }
        }
        val bat = buildString {
            append("@echo off\r\n")
            append("set ADB=adb\r\n")
            append("REM Generated by Clean My Phone (prompt $promptVersion) for $deviceLabel\r\n")
            lines.forEach { line -> append("${line.replaceFirst("adb ", "%ADB% ")}\r\n") }
        }
        File(dir, "rollback.sh").writeText(sh)
        File(dir, "rollback.bat").writeText(bat)
    }

    suspend fun revertRecord(record: RevertRecord): Pair<Boolean, String> {
        val messages = mutableListOf<String>()
        var allOk = true
        for (rawCmd in record.rollbackCommands) {
            val shellCmd = rawCmd.removePrefix("adb shell ").trim()
            val out = runCatching { adb.shell(shellCmd, timeoutMs = 15_000L) }
                .getOrElse { return false to "${it.javaClass.simpleName}: ${it.message}" }
            val failed = out.contains("Error:", true) ||
                out.contains("Failure", true) ||
                out.contains("Exception", true)
            if (failed) {
                allOk = false
                messages.add("$shellCmd → $out")
            } else if (out.isNotBlank()) {
                messages.add(out)
            }
        }
        val summary = messages.joinToString("; ").ifBlank { "Restored" }
        return allOk to summary
    }

    private fun parsePackages(out: String): Set<String> =
        out.lines().mapNotNull { line ->
            if (line.startsWith("package:")) line.removePrefix("package:").trim().takeIf { it.isNotBlank() } else null
        }.toSet()

    private fun parsePackagePaths(out: String): Map<String, String> =
        out.lines().mapNotNull { line ->
            if (!line.startsWith("package:")) return@mapNotNull null
            val body = line.removePrefix("package:").trim()
            val idx = body.lastIndexOf('=')
            if (idx <= 0) null else body.substring(idx + 1) to body.substring(0, idx)
        }.toMap()

    private fun extractPackageName(raw: String): String? {
        val line = raw.lines().lastOrNull { it.isNotBlank() && !it.startsWith("priority=") } ?: return null
        val pkg = line.trim().substringBefore('/').substringBefore(' ')
        return pkg.takeIf { it.contains('.') && it != "null" && !it.contains("ResolverActivity") }
    }

    private fun parseDfData(out: String): Pair<Long?, Long?> {
        val line = out.lines().drop(1).lastOrNull { it.isNotBlank() } ?: return null to null
        val cols = line.trim().split(Regex("\\s+"))
        if (cols.size < 4) return null to null
        val used = parseSizeToMb(cols[2])
        val avail = parseSizeToMb(cols[3])
        return used to avail
    }

    private fun parseSizeToMb(token: String): Long? {
        val s = token.uppercase(Locale.US)
        return when {
            s.endsWith("G") -> s.dropLast(1).toDoubleOrNull()?.let { (it * 1024).toLong() }
            s.endsWith("M") -> s.dropLast(1).toDoubleOrNull()?.toLong()
            s.endsWith("K") -> s.dropLast(1).toDoubleOrNull()?.let { (it / 1024).toLong() }
            else -> s.toLongOrNull()?.let { it / 1024L } // df 1K-blocks
        }
    }

    private data class MemParsed(val total: Long?, val used: Long?, val free: Long?, val pss: Map<String, Long>)

    private fun parseMeminfo(out: String): MemParsed {
        fun grabMb(label: String): Long? {
            val r = Regex("""$label:\s*([\d,]+)\s*[kK][bB]?""").find(out) ?: return null
            return r.groupValues[1].replace(",", "").toLongOrNull()?.div(1024L)
        }
        val pss = mutableMapOf<String, Long>()
        var inPss = false
        for (line in out.lines()) {
            if (line.contains("Total PSS by process")) { inPss = true; continue }
            if (inPss) {
                if (line.isBlank() || line.contains("Total PSS by OOM")) break
                val m = Regex("""^\s*([\d,]+)[kK]:\s+(\S+)""").find(line)
                if (m != null) {
                    val kb = m.groupValues[1].replace(",", "").toLongOrNull() ?: continue
                    pss[m.groupValues[2]] = kb
                }
            }
        }
        return MemParsed(grabMb("Total RAM"), grabMb("Used RAM"), grabMb("Free RAM"), pss)
    }

    private fun parseDiskstats(out: String): Map<String, Long> {
        fun grabList(prefix: String): List<String>? {
            val line = out.lines().firstOrNull { it.trim().startsWith(prefix) } ?: return null
            val raw = line.substringAfter('[').substringBefore(']')
            return if (raw.isBlank()) emptyList() else raw.split(',').map { it.trim().trim('"') }
        }
        val pkgs = grabList("Package Names:") ?: return emptyMap()
        val apps = grabList("App Sizes:") ?: return emptyMap()
        val data = grabList("App Data Sizes:") ?: return emptyMap()
        val cache = grabList("Cache Sizes:") ?: return emptyMap()
        val outMap = mutableMapOf<String, Long>()
        for (i in pkgs.indices) {
            val sum = (apps.getOrNull(i)?.toLongOrNull() ?: 0L) +
                (data.getOrNull(i)?.toLongOrNull() ?: 0L) +
                (cache.getOrNull(i)?.toLongOrNull() ?: 0L)
            outMap[pkgs[i]] = sum
        }
        return outMap
    }

    private fun parseAppOpMode(out: String): String {
        val m = Regex("""mode=([a-z]+)""").find(out)
        if (m != null) return m.groupValues[1]
        return when {
            out.contains("allow", true) -> "allow"
            out.contains("ignore", true) -> "ignore"
            out.contains("deny", true) -> "deny"
            else -> "default"
        }
    }

    private fun bucketName(code: Int?): String? = when (code) {
        10 -> "active"
        20 -> "working_set"
        30 -> "frequent"
        40 -> "rare"
        45 -> "restricted"
        else -> null
    }

    private fun mapReleaseToSdk(rel: String): Int = when {
        rel.startsWith("17") -> 37
        rel.startsWith("16") -> 36
        rel.startsWith("15") -> 35
        rel.startsWith("14") -> 34
        rel.startsWith("13") -> 33
        rel.startsWith("12") -> 31
        rel.startsWith("11") -> 30
        rel.startsWith("10") -> 29
        rel.startsWith("9") -> 28
        rel.startsWith("8.1") -> 27
        rel.startsWith("8") -> 26
        rel.startsWith("7.1") -> 25
        rel.startsWith("7") -> 24
        rel.startsWith("6") -> 23
        rel.startsWith("5.1") -> 22
        rel.startsWith("5") -> 21
        else -> 30
    }

    private fun fmtMb(v: Long?): String = v?.let { "$it MB" } ?: "not measured"
    private fun deltaMb(b: Long?, a: Long?): String {
        if (b == null || a == null) return "—"
        val d = a - b
        return if (d > 0) "+$d MB" else "$d MB"
    }
    private fun fmtSec(s: Long?): String = s?.let { "${it / 60}m ${it % 60}s" } ?: "not measured"
}
