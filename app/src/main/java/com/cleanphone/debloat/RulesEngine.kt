package com.cleanphone.debloat

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class RulesEngine(private val context: Context) {

    private var uadCache: Map<String, UadEntry>? = null

    private fun cacheFile(): File = File(context.filesDir, CACHE_FILE)

    fun cachedDatabaseCount(): Int = loadUadList().size

    fun clearCache() {
        uadCache = null
        cacheFile().delete()
    }

    suspend fun downloadDatabase(): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val conn = (URL(UAD_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 25_000
                requestMethod = "GET"
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                return@withContext Result.failure(IllegalStateException("Download failed (HTTP $code)."))
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(body)
            val count = root.length()
            if (count < 100) {
                return@withContext Result.failure(IllegalStateException("Downloaded database looks incomplete ($count entries)."))
            }
            cacheFile().writeText(body)
            uadCache = parseUad(body)
            Result.success(count)
        } catch (t: Throwable) {
            Result.failure(Exception("Could not download UAD-ng database: ${t.message}", t))
        }
    }

    private fun parseUad(raw: String): Map<String, UadEntry> {
        val map = HashMap<String, UadEntry>(4000)
        val root = JSONObject(raw)
        val keys = root.keys()
        while (keys.hasNext()) {
            val pkg = keys.next()
            val obj = root.optJSONObject(pkg) ?: continue
            val deps = mutableListOf<String>()
            obj.optJSONArray("dependencies")?.let { arr ->
                for (i in 0 until arr.length()) deps.add(arr.optString(i))
            }
            val neededBy = mutableListOf<String>()
            obj.optJSONArray("neededBy")?.let { arr ->
                for (i in 0 until arr.length()) neededBy.add(arr.optString(i))
            }
            map[pkg.lowercase()] = UadEntry(
                packageName = pkg,
                list = obj.optString("list", ""),
                description = obj.optString("description", ""),
                dependencies = deps,
                neededBy = neededBy,
                removal = obj.optString("removal", "")
            )
        }
        return map
    }

    fun loadUadList(): Map<String, UadEntry> {
        uadCache?.let { return it }
        val file = cacheFile()
        val map = if (file.exists()) {
            try {
                parseUad(file.readText())
            } catch (_: Exception) {
                emptyMap()
            }
        } else {
            emptyMap()
        }
        uadCache = map
        return map
    }

    fun buildCandidates(
        device: DeviceInfo,
        installed: Set<String>,
        downloaded: Set<String>,
        disabled: Set<String>,
        apkPaths: Map<String, String>,
        protectedPkgs: Map<String, String>,
        overlayAllowed: Set<String>,
        installExistingSupported: Boolean
    ): ClassificationResult {
        val uad = loadUadList()

        // Determine downloaded-type (†) and OEM preload-path packages
        val downloadedType = mutableSetOf<String>()
        downloadedType.addAll(downloaded)
        val preloadPathPkgs = mutableSetOf<String>()
        apkPaths.forEach { (pkg, path) ->
            val inPreloadDir = path.startsWith("/my_preload") ||
                path.startsWith("/my_stock/del-app") ||
                path.startsWith("/my_product/del-app") ||
                path.startsWith("/product/data-app") ||
                path.startsWith("/cust/app") ||
                (device.isVivoFamily && path.startsWith("/system/custom/app"))
            if (inPreloadDir) {
                preloadPathPkgs.add(pkg)
                if (device.isVivoFamily && path.startsWith("/system/custom/app")) {
                    downloadedType.add(pkg)
                }
            }
        }

        val safetyKept = mutableListOf<Pair<String, String>>()
        val probablyYours = mutableListOf<Pair<String, String>>()
        val rawCandidates = mutableListOf<Candidate>()
        val assigned = mutableSetOf<String>()

        fun sysUninstallOrDisable(pkg: String): DebloatAction {
            return when {
                downloadedType.contains(pkg) -> DebloatAction.UNINSTALL
                device.sdk >= 26 -> DebloatAction.UNINSTALL
                device.sdk in 23..25 && installExistingSupported -> DebloatAction.UNINSTALL
                device.sdk in 23..25 -> DebloatAction.DISABLE
                else -> DebloatAction.HIDE
            }
        }

        // First mark Glance/lock-screen feeds (A1)
        val glanceMatched = mutableListOf<String>()
        val glanceCheckList = listOf(
            "com.glance.internet", "com.glance.lockscreenM", "com.inmobi.weather", "com.inmobi.installer",
            "com.miui.android.fashiongallery", "com.mfashiongallery.emag", "com.heytap.pictorial",
            "com.haokan.pictorial", "com.coloros.pictorial", "com.vivo.magazine",
            "com.transsion.magazineservice.hios", "com.transsion.magazineservice.xos",
            "com.huawei.magazine", "com.hihonor.magazine", "com.taboola.mip", "com.taboola.scoop",
            "com.samsung.android.dynamiclock"
        )

        for (pkg in installed.sorted()) {
            if (protectedPkgs.containsKey(pkg)) continue
            val entry = uad[pkg.lowercase()]
            if (isGlanceOrFeed(pkg, entry)) {
                glanceMatched.add(pkg)
                assigned.add(pkg)
                val isUnsafe = entry?.removal.equals("Unsafe", true) || pkg == "com.coloros.pictorial"
                val action = if (isUnsafe) DebloatAction.RESTRICT_OVERLAY else sysUninstallOrDisable(pkg)
                val desc = when {
                    pkg == "com.samsung.android.dynamiclock" -> "Glance (via Samsung Wallpaper services)"
                    entry != null && entry.description.isNotBlank() -> shortDesc(entry.description)
                    else -> "Lock-screen stories / wallpaper feed"
                }
                val warn = when {
                    isUnsafe -> "Rated Unsafe — restrict only; disable in Settings."
                    pkg == "com.samsung.android.dynamiclock" && installed.contains("com.samsung.systemui.lockstar") ->
                        "LockStar customisation will stop working."
                    device.isColorOsFamily && isUnsafe -> "ColorOS may block app-op changes."
                    pkg == "com.vivo.magazine" -> "OriginOS may refuse uninstall."
                    else -> null
                }
                rawCandidates.add(
                    Candidate(
                        id = "",
                        packageName = pkg,
                        displayName = friendlyName(pkg, entry),
                        subGroup = "Lock-screen feeds",
                        description = desc,
                        whatYouLose = if (isUnsafe) "Lock-screen feed pop-ups restricted." else "No lock-screen stories/ads.",
                        group = CandidateGroup.GROUP_A,
                        action = action,
                        source = if (entry != null) "UAD-ng" else "AI",
                        isDownloadedType = downloadedType.contains(pkg),
                        isAlreadyOff = disabled.contains(pkg),
                        warning = warn,
                        selected = true
                    )
                )
            }
        }

        // A2: Ad services & promo installers
        for (pkg in installed.sorted()) {
            if (pkg in assigned || protectedPkgs.containsKey(pkg)) continue
            val entry = uad[pkg.lowercase()]
            if (isHardDenylisted(pkg, entry, device)) continue
            if (isAdOrPromo(pkg, entry, device)) {
                assigned.add(pkg)
                rawCandidates.add(
                    Candidate(
                        id = "",
                        packageName = pkg,
                        displayName = friendlyName(pkg, entry),
                        subGroup = "Ads and promos",
                        description = entry?.description?.let(::shortDesc) ?: "Ad service or promo installer",
                        whatYouLose = "Nothing essential; stops promotional pushes/shortcuts.",
                        group = CandidateGroup.GROUP_A,
                        action = sysUninstallOrDisable(pkg),
                        source = if (entry != null) "UAD-ng" else "AI",
                        isDownloadedType = downloadedType.contains(pkg),
                        isAlreadyOff = disabled.contains(pkg),
                        warning = refusalHint(pkg, device),
                        selected = true
                    )
                )
            }
        }

        // A4: Preinstalled non-Google app stores
        val mutedStores = mutableSetOf<String>()
        for (pkg in installed.sorted()) {
            if (pkg == "com.android.vending" || pkg in assigned || protectedPkgs.containsKey(pkg)) continue
            val entry = uad[pkg.lowercase()]
            if (isAppStore(pkg, entry)) {
                assigned.add(pkg)
                val canUninstall = device.hasPlayStore && entry?.removal.equals("Recommended", true)
                val action = if (canUninstall) sysUninstallOrDisable(pkg) else DebloatAction.MUTE
                if (action == DebloatAction.MUTE) mutedStores.add(pkg)
                val warn = when {
                    !device.hasPlayStore -> "No Play Store installed — Mute only."
                    device.isColorOsFamily && action == DebloatAction.MUTE -> "ColorOS may block app-ops; pm revoke still attempted."
                    pkg in setOf("com.heytap.market", "com.nearme.gamecenter", "com.vivo.appstore") -> "May refuse uninstall; auto-mutes instead."
                    else -> null
                }
                rawCandidates.add(
                    Candidate(
                        id = "",
                        packageName = pkg,
                        displayName = friendlyName(pkg, entry),
                        subGroup = "App stores",
                        description = entry?.description?.let(::shortDesc) ?: "Preinstalled app store",
                        whatYouLose = if (action == DebloatAction.MUTE) "Notifications/background muted." else "Store removed; use Google Play.",
                        group = CandidateGroup.GROUP_A,
                        action = action,
                        source = if (entry != null) "UAD-ng" else "AI",
                        isDownloadedType = downloadedType.contains(pkg),
                        isAlreadyOff = disabled.contains(pkg),
                        warning = warn,
                        selected = true
                    )
                )
            }
        }

        // A3: Display over other apps restrictions (non-protected user-facing apps)
        for (pkg in overlayAllowed.sorted()) {
            if (protectedPkgs.containsKey(pkg)) continue
            if (pkg in assigned && pkg !in mutedStores) continue
            if (isOverlayKeepSystem(pkg) || isCallerIdApp(pkg)) {
                safetyKept.add(pkg to "Kept overlay permission (system/calling)")
                continue
            }
            val entry = uad[pkg.lowercase()]
            rawCandidates.add(
                Candidate(
                    id = "",
                    packageName = pkg,
                    displayName = friendlyName(pkg, entry),
                    subGroup = "Pop-up overlays",
                    description = "Allowed to draw over other apps",
                    whatYouLose = "No floating pop-ups from this app.",
                    group = CandidateGroup.GROUP_A,
                    action = DebloatAction.RESTRICT_OVERLAY,
                    source = if (entry != null) "UAD-ng" else "AI",
                    isDownloadedType = downloadedType.contains(pkg),
                    isAlreadyOff = disabled.contains(pkg),
                    warning = if (device.isColorOsFamily) "ColorOS may block app-op changes." else null,
                    selected = true
                )
            )
            assigned.add(pkg)
        }

        // Remaining packages: Safety, Always-Yours (visible opt-in), Partner Preloads, UAD-ng Group B, Group C
        for (pkg in installed.sorted()) {
            if (pkg in assigned || protectedPkgs.containsKey(pkg)) continue
            val entry = uad[pkg.lowercase()]

            if (isHardDenylisted(pkg, entry, device)) {
                safetyKept.add(pkg to "Core/protected system component")
                continue
            }
            if (isSafetyKeep(pkg, entry, device)) {
                safetyKept.add(pkg to "Left out for safety")
                continue
            }

            // Always protect WhatsApp, everyday Google apps, UPI/banking/gov/operator, Netflix, maker everyday tools
            if (isAlwaysYours(pkg)) {
                val name = friendlyName(pkg, entry)
                probablyYours.add(pkg to name)
                assigned.add(pkg)
                rawCandidates.add(
                    Candidate(
                        id = "",
                        packageName = pkg,
                        displayName = name,
                        subGroup = "Not suggested (your app)",
                        description = entry?.description?.let(::shortDesc) ?: "Everyday, messaging, banking, or system tool app",
                        whatYouLose = "Not suggested. If removed, you may lose local data and must sign in again after reinstalling.",
                        group = CandidateGroup.PROBABLY_YOURS,
                        action = DebloatAction.UNINSTALL,
                        source = if (entry != null) "UAD-ng" else "AI",
                        isDownloadedType = downloadedType.contains(pkg),
                        isAlreadyOff = disabled.contains(pkg),
                        warning = "Not suggested — opt in only if you don't use this app.",
                        selected = false
                    )
                )
                continue
            }

            // Partner preloads (exact list, preload directories, game/loan patterns, or UAD-ng preinstalled bloat)
            if (isPartnerPreload(pkg, entry, preloadPathPkgs)) {
                assigned.add(pkg)
                val pLow = pkg.lowercase()
                val loseNote = when (pLow) {
                    "com.facebook.katana", "com.instagram.android", "com.spotify.music" ->
                        "Partner preload. Your account and posts stay online; sign in again after reinstalling."
                    "net.one97.paytm", "com.phonepe.app" ->
                        "Partner preload. You must sign in again after reinstalling."
                    "com.truecaller" ->
                        "Partner preload. Your blocked-number list and settings are lost; sign in again after reinstalling."
                    else ->
                        "Partner preload. If you use it, exclude it. Reinstall from Play Store if needed."
                }
                rawCandidates.add(
                    Candidate(
                        id = "",
                        packageName = pkg,
                        displayName = friendlyName(pkg, entry),
                        subGroup = "Games and partner apps",
                        description = entry?.description?.let(::shortDesc) ?: "Preinstalled partner / bloatware app",
                        whatYouLose = loseNote,
                        group = CandidateGroup.GROUP_B_RECOMMENDED,
                        action = sysUninstallOrDisable(pkg),
                        source = if (entry != null) "UAD-ng" else "AI",
                        isDownloadedType = downloadedType.contains(pkg),
                        isAlreadyOff = disabled.contains(pkg),
                        isPartnerPreload = true,
                        warning = refusalHint(pkg, device),
                        selected = false
                    )
                )
                continue
            }

            val isUserDownloaded = downloadedType.contains(pkg)

            // Classify any non-AlwaysYours package rated by UAD-ng (Oem, Carrier, Google, Misc, Aosp),
            // even if Android reports it under pm list -3 (e.g. Google TV, Meet, News, Play Music, browsers)
            if (entry != null) {
                when (entry.removal) {
                    "Recommended" -> {
                        assigned.add(pkg)
                        rawCandidates.add(
                            Candidate(
                                id = "",
                                packageName = pkg,
                                displayName = friendlyName(pkg, entry),
                                subGroup = listSubGroup(entry.list),
                                description = shortDesc(entry.description),
                                whatYouLose = "Low risk per UAD-ng Recommended.",
                                group = CandidateGroup.GROUP_B_RECOMMENDED,
                                action = sysUninstallOrDisable(pkg),
                                source = "UAD-ng",
                                isDownloadedType = isUserDownloaded,
                                isAlreadyOff = disabled.contains(pkg),
                                warning = refusalHint(pkg, device),
                                selected = false
                            )
                        )
                        continue
                    }
                    "Advanced" -> {
                        assigned.add(pkg)
                        rawCandidates.add(
                            Candidate(
                                id = "",
                                packageName = pkg,
                                displayName = friendlyName(pkg, entry),
                                subGroup = listSubGroup(entry.list),
                                description = shortDesc(entry.description),
                                whatYouLose = "May remove a feature you use.",
                                group = CandidateGroup.GROUP_B_ADVANCED,
                                action = sysUninstallOrDisable(pkg),
                                source = "UAD-ng",
                                isDownloadedType = isUserDownloaded,
                                isAlreadyOff = disabled.contains(pkg),
                                warning = refusalHint(pkg, device),
                                selected = false
                            )
                        )
                        continue
                    }
                    "Expert" -> {
                        assigned.add(pkg)
                        rawCandidates.add(
                            Candidate(
                                id = "",
                                packageName = pkg,
                                displayName = friendlyName(pkg, entry),
                                subGroup = "Expert (disable only)",
                                description = shortDesc(entry.description),
                                whatYouLose = "Disabled only — easy to re-enable.",
                                group = CandidateGroup.GROUP_B_EXPERT,
                                action = if (device.sdk in 21..22) DebloatAction.HIDE else DebloatAction.DISABLE,
                                source = "UAD-ng",
                                isDownloadedType = isUserDownloaded,
                                isAlreadyOff = disabled.contains(pkg),
                                warning = refusalHint(pkg, device),
                                selected = false
                            )
                        )
                        continue
                    }
                    "Unsafe" -> {
                        safetyKept.add(pkg to "UAD-ng Unsafe")
                        continue
                    }
                }
            }

            // Remaining downloaded apps (likely installed by user): offer Group C bg-restrict or Your apps opt-in
            if (isUserDownloaded) {
                val name = friendlyName(pkg, entry)
                probablyYours.add(pkg to name)
                assigned.add(pkg)
                if (isGroupCCandidate(pkg)) {
                    val isEmail = pkg.lowercase().contains("mail")
                    rawCandidates.add(
                        Candidate(
                            id = "",
                            packageName = pkg,
                            displayName = name,
                            subGroup = "Rarely used apps",
                            description = entry?.description?.let(::shortDesc) ?: "Stops waking up in background",
                            whatYouLose = if (isEmail) "Email app: notifications may arrive late." else "Notifications may arrive late until opened.",
                            group = CandidateGroup.GROUP_C,
                            action = DebloatAction.BG_RESTRICT,
                            source = if (entry != null) "UAD-ng" else "AI",
                            isDownloadedType = true,
                            isAlreadyOff = disabled.contains(pkg),
                            warning = if (device.isColorOsFamily) "ColorOS may block app-ops; bucket resets on reboot." else null,
                            selected = false
                        )
                    )
                } else {
                    rawCandidates.add(
                        Candidate(
                            id = "",
                            packageName = pkg,
                            displayName = name,
                            subGroup = "Not suggested (your app)",
                            description = entry?.description?.let(::shortDesc) ?: "Installed app (kept by default)",
                            whatYouLose = "Not suggested. If removed, you must sign in again after reinstalling.",
                            group = CandidateGroup.PROBABLY_YOURS,
                            action = DebloatAction.UNINSTALL,
                            source = if (entry != null) "UAD-ng" else "AI",
                            isDownloadedType = true,
                            isAlreadyOff = disabled.contains(pkg),
                            warning = "Not suggested — opt in only if you don't use this app.",
                            selected = false
                        )
                    )
                }
            }
        }

        // Number candidates cleanly per group
        val numbered = mutableListOf<Candidate>()
        val counters = mutableMapOf<CandidateGroup, Int>()
        val prefixes = mapOf(
            CandidateGroup.GROUP_A to "A",
            CandidateGroup.GROUP_B_RECOMMENDED to "R",
            CandidateGroup.GROUP_B_ADVANCED to "V",
            CandidateGroup.GROUP_B_EXPERT to "E",
            CandidateGroup.GROUP_C to "C",
            CandidateGroup.PROBABLY_YOURS to "Y"
        )
        for (c in rawCandidates.sortedWith(compareBy({ it.group.ordinal }, { it.subGroup }, { it.displayName.lowercase() }))) {
            val n = (counters[c.group] ?: 0) + 1
            counters[c.group] = n
            numbered.add(c.copy(id = "${prefixes[c.group]}$n"))
        }

        val glanceNote = if (glanceMatched.isEmpty()) {
            "No Glance or lock-screen feed found. Checked: ${glanceCheckList.joinToString(", ")}"
        } else {
            "Found ${glanceMatched.size} Glance/lock-screen feed package(s): ${glanceMatched.joinToString(", ")}"
        }

        return ClassificationResult(
            candidates = numbered,
            safetyKept = safetyKept.distinctBy { it.first },
            probablyYours = probablyYours.distinctBy { it.first },
            glanceNote = glanceNote,
            downloadedType = downloadedType
        )
    }

    /**
     * Re-runs UAD-ng dependency safety check on the user's selected removal set.
     * Any package needed by a staying installed package is removed from execution.
     */
    fun filterByDependencies(
        allInstalled: Set<String>,
        selectedForRemoval: List<Candidate>
    ): Pair<List<Candidate>, List<Pair<Candidate, String>>> {
        val uad = loadUadList()
        val removing = selectedForRemoval.map { it.packageName.lowercase() }.toSet()
        val staying = allInstalled.map { it.lowercase() }.filterNot { it in removing }.toSet()

        val kept = mutableListOf<Pair<Candidate, String>>()
        val allowed = mutableListOf<Candidate>()

        for (c in selectedForRemoval) {
            if (c.action != DebloatAction.UNINSTALL && c.action != DebloatAction.DISABLE && c.action != DebloatAction.HIDE) {
                allowed.add(c)
                continue
            }
            val pkgL = c.packageName.lowercase()
            val entry = uad[pkgL]
            val neededByStaying = entry?.neededBy?.firstOrNull { it.lowercase() in staying }
            val reverseDep = staying.firstOrNull { stayPkg ->
                uad[stayPkg]?.dependencies?.any { it.equals(pkgL, true) } == true
            }
            when {
                neededByStaying != null -> kept.add(c to "Needed by staying app: $neededByStaying")
                reverseDep != null -> kept.add(c to "Dependency of staying app: $reverseDep")
                else -> allowed.add(c)
            }
        }
        return allowed to kept
    }

    private fun isGlanceOrFeed(pkg: String, entry: UadEntry?): Boolean {
        val p = pkg.lowercase()
        if (p == "com.lge.faceglance.trustagent" || p == "com.samsung.android.service.pentastic") return false
        if (p == "com.google.android.apps.magazines" || p == "com.oplus.keyguard.clock.magazine") return false
        val parts = p.split('.', '_')
        if (parts.any { it.contains("glance") || it.contains("pictorial") || it.contains("fashiongallery") || it == "magazine" || it == "magazineservice" }) return true
        if (p.startsWith("com.glance.") || p.startsWith("com.inmobi.") || p.startsWith("com.taboola.")) return true
        if (p in KNOWN_FEEDS) return true
        val desc = entry?.description?.lowercase() ?: ""
        return desc.contains("glance") || desc.contains("lock screen stories") || desc.contains("lock screen magazine") || desc.contains("wallpaper carousel")
    }

    private fun isAdOrPromo(pkg: String, entry: UadEntry?, device: DeviceInfo): Boolean {
        val p = pkg.lowercase()
        if (p in KNOWN_ADS) return true
        if (p.startsWith("com.aura.oobe.") || p.startsWith("com.ironsource.appcloud.") ||
            p.startsWith("com.dti.") || p.startsWith("com.digitalturbine.") ||
            p.startsWith("com.android.partnerbrowsercustomizations.")) return true
        if (device.isSamsung && p in SAMSUNG_ADS) return true
        if (device.isMotorola && p in MOTOROLA_ADS) return true
        if (device.isColorOsFamily && p in COLOROS_ADS) return true
        val desc = entry?.description?.lowercase() ?: ""
        val removal = entry?.removal ?: ""
        if (removal == "Recommended" || removal == "Advanced") {
            return desc.contains("adware") || desc.contains("shows ads") || desc.contains("promotional notifications") ||
                desc.contains("lock-screen ads") || desc.contains("sponsored apps")
        }
        return false
    }

    private fun isAppStore(pkg: String, entry: UadEntry?): Boolean {
        if (pkg == "com.android.vending") return false
        if (pkg.lowercase() in KNOWN_STORES) return true
        val desc = entry?.description?.lowercase() ?: ""
        return desc.contains("app store") && !desc.contains("google play")
    }

    private fun isPartnerPreload(pkg: String, entry: UadEntry?, preloadPathPkgs: Set<String>): Boolean {
        val p = pkg.lowercase()
        if (p in PARTNER_PRELOADS || p.contains("katanlabs")) return true
        if (pkg in preloadPathPkgs) return true
        if (GAME_OR_LOAN_PATTERNS.any { p.contains(it) }) return true
        val desc = entry?.description?.lowercase() ?: ""
        return entry?.removal.equals("Recommended", true) &&
            (desc.contains("pre-installed") || desc.contains("preinstalled") || desc.contains("bloatware"))
    }

    private fun isHardDenylisted(pkg: String, entry: UadEntry?, device: DeviceInfo): Boolean {
        val p = pkg.lowercase()
        if (p in CORE_DENYLIST) return true
        if (p.startsWith("com.android.providers.") || p.startsWith("com.android.networkstack") ||
            p.startsWith("com.android.wifi") || p.startsWith("com.google.android.trichromelibrary")) return true
        if (device.sdk in 24..28 && p == "com.android.chrome") return true
        if (entry?.removal.equals("Unsafe", true)) return true
        val parts = p.split('.', '_')
        return parts.any { part ->
            DENY_WORDS.any { w -> part.startsWith(w) || part.endsWith(w) }
        }
    }

    private fun isSafetyKeep(pkg: String, entry: UadEntry?, device: DeviceInfo): Boolean {
        val p = pkg.lowercase()
        if (p in SAFETY_KEEP_EXACT) return true
        if (device.isSamsung && (p in SAMSUNG_SAFETY || p.contains("knox"))) return true
        if (device.isVivoFamily && p in VIVO_SAFETY) return true
        if (device.isColorOsFamily && p in COLOROS_SAFETY) return true
        val parts = p.split('.', '_')
        if (parts.any { it.startsWith("uim") || it.startsWith("sim") || it.startsWith("daemon") }) return true
        if (SAFETY_SUBSTRINGS.any { p.contains(it) }) return true
        val desc = entry?.description?.lowercase() ?: ""
        return desc.contains("emergency alert") || desc.contains("wi-fi calling") || desc.contains("aptx") || desc.contains("captive portal")
    }

    private fun isAlwaysYours(pkg: String): Boolean {
        val p = pkg.lowercase()
        if (p in PROBABLY_YOURS_EXACT) return true
        if (p in PARTNER_PRELOADS) return false
        return ALWAYS_YOURS_PATTERNS.any { p.contains(it) }
    }

    private fun isGroupCCandidate(pkg: String): Boolean {
        val p = pkg.lowercase()
        if (p in PROBABLY_YOURS_EXACT) return false
        val blocked = listOf(
            "whatsapp", "telegram", "signal", "messaging", "dialer", "telecom", "pay", "upi",
            "bank", "bhim", "cred", "alarm", "clock", "health", "fit", "vpn", "keyboard", "inputmethod",
            "launcher", "digilocker", "umang", "aadhaar", "sancharsaathi",
            "email", "gmail", "calendar", "assistantfunction", "step", "wellbeing", "forest",
            "recorder", "notes", "calculator", "weather"
        )
        return blocked.none { p.contains(it) }
    }

    private fun isOverlayKeepSystem(pkg: String): Boolean {
        val p = pkg.lowercase()
        return p.startsWith("android") || p.startsWith("com.android.systemui") ||
            p.startsWith("com.android.settings") || p.startsWith("com.android.incallui") ||
            p.contains("permissioncontroller") || p.contains("powerkeeper") || p.contains("securitycore") ||
            p.contains("xmsf") || p.contains("gms") || p.contains("finddevice") || p.contains("updater")
    }

    private fun isCallerIdApp(pkg: String): Boolean {
        val p = pkg.lowercase()
        return p == "com.truecaller" || p.contains("hiya") || p.contains("showcaller")
    }

    private fun refusalHint(pkg: String, device: DeviceInfo): String? {
        if (device.sdk >= 37) return "Android 17+ may refuse preinstalled uninstall; disable fallback."
        if (device.isColorOsFamily && pkg in COLOROS_REFUSALS) return "ColorOS may refuse uninstall."
        if (device.isVivoFamily && pkg in VIVO_REFUSALS) return "OriginOS/vOS may refuse uninstall."
        return null
    }

    private fun listSubGroup(listName: String): String = when (listName.lowercase()) {
        "oem" -> "Phone-maker apps"
        "carrier" -> "Carrier apps"
        "google" -> "Google extras"
        "aosp" -> "Android extras"
        else -> "Other extras"
    }

    private fun friendlyName(pkg: String, entry: UadEntry?): String {
        EXACT_NAMES[pkg.lowercase()]?.let { return it }
        val desc = entry?.description ?: ""
        val tail = pkg.substringAfterLast('.').replace('_', ' ').replaceFirstChar { it.uppercase() }
        return if (tail.length <= 2 && desc.isNotBlank()) desc.substringBefore('.').take(28) else tail
    }

    private fun shortDesc(desc: String): String {
        return desc.replace(Regex("\\s+"), " ").trim()
    }

    companion object {
        const val UAD_URL =
            "https://raw.githubusercontent.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation/main/resources/assets/uad_lists.json"
        private const val CACHE_FILE = "uad_lists.json"

        private val KNOWN_FEEDS = setOf(
            "com.glance.internet", "com.glance.lockscreenm", "com.inmobi.weather", "com.inmobi.installer",
            "com.miui.android.fashiongallery", "com.mfashiongallery.emag", "com.heytap.pictorial",
            "com.haokan.pictorial", "com.coloros.pictorial", "com.vivo.magazine",
            "com.transsion.magazineservice.hios", "com.transsion.magazineservice.xos",
            "com.huawei.magazine", "com.hihonor.magazine", "com.taboola.mip", "com.taboola.scoop",
            "com.samsung.android.dynamiclock"
        )
        private val KNOWN_ADS = setOf(
            "com.miui.msa.global", "com.miui.systemadsolution", "com.miui.hybrid",
            "com.mi.globalminusscreen", "com.mi.android.globalminusscreen",
            "com.heytap.browser", "net.oneplus.push", "com.orange.aura.oobe",
            "com.tblenovo.lenovotips", "com.transsion.chromecustomization",
            "com.facebook.appmanager", "com.facebook.services", "com.facebook.system"
        )
        private val MOTOROLA_ADS = setOf(
            "com.motorola.ccc.notification", "com.motorola.brapps", "com.motorola.paks",
            "com.motorola.paks.notification", "android.autoinstalls.config.motorola.layout",
            "com.motorola.playautoinstallext", "com.aura.oobe.motorola", "com.dti.motorola",
            "com.motorola.smartfeed"
        )
        private val SAMSUNG_ADS = setOf(
            "android.autoinstalls.config.samsung", "com.aura.oobe.samsung",
            "com.samsung.android.mapsagent", "com.samsung.android.app.omcagent",
            "com.samsung.android.service.stplatform", "com.samsung.android.mfi",
            "com.samsung.discover", "com.samsung.discover.sep",
            "com.mygalaxy", "com.mygalaxy.service", "com.samsung.ecomm.global.in",
            "com.samsung.android.app.spage", "com.samsung.android.setupindiaservicestnc",
            "com.sec.android.app.chromecustomizations", "com.samsung.sree"
        )
        private val COLOROS_ADS = setOf("com.heytap.store", "com.oplus.member", "com.oplus.tips")
        private val KNOWN_STORES = setOf(
            "com.xiaomi.mipicks", "com.xiaomi.market", "com.mi.global.shop",
            "com.sec.android.app.samsungapps", "com.heytap.market", "com.oppo.market",
            "com.nearme.gamecenter", "com.bbk.appstore", "com.vivo.appstore",
            "com.huawei.appmarket", "com.hihonor.appmarket", "com.transsnet.store",
            "net.bat.store", "com.lenovo.leos.appstore", "com.indus.appstore"
        )
        private val PARTNER_PRELOADS = setOf(
            // Shopping, travel, food & delivery
            "in.amazon.mshop.android.shopping", "com.meesho.supply", "com.flipkart.android",
            "com.myntra.android", "in.swiggy.android", "com.application.zomato",
            "com.agoda.mobile.consumer", "com.makemytrip", "com.booking",
            "com.tripadvisor.tripadvisor", "com.nykaa.app", "com.grofers.customerapp",
            "com.zeptoconsumerapp",
            // Social, short-video, news & reading
            "com.snapchat.android", "com.linkedin.android", "com.openai.chatgpt",
            "com.eterno", "com.eterno.shortvideos", "in.mohalla.sharechat", "in.mohalla.video",
            "com.facebook.katana", "com.instagram.android", "app.buzz.share", "com.helo.android",
            "com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.kwai.video",
            "com.qidian.int.reader", "com.dreame.reader", "com.webnovel.reader",
            // Streaming, music, browsers & creative
            "com.spotify.music", "com.spotify.lite", "com.gaana", "com.jio.media.jiobeats",
            "com.bsbportal.music", "in.startv.hotstar", "com.mxtech.videoplayer.ad",
            "org.mozilla.firefox", "com.opera.browser", "com.opera.mini.native",
            "com.opera.browser.beta", "com.ucmobile.intl", "com.adobe.spark.post",
            // Partner finance/loan & caller ID preloads
            "net.one97.paytm", "com.phonepe.app", "com.finshell.fin", "com.truecaller",
            "com.kreditbee.android", "com.naviapp", "com.cashe.android",
            "com.moneytap.android", "com.whizdm.moneyview.loans",
            // Casual & real-money preloaded games
            "com.nebula.arrows", "com.block.juggle", "com.king.candycrushsaga",
            "com.king.candycrushsodasaga", "com.vitastudio.mahjong", "com.oakever.tiletrip",
            "com.tripledot.woodoku", "com.dream11.fantasy", "com.mpl.androidapp",
            "com.ludo.king", "com.jungleerummy.playcashgame", "com.rummycircle.android",
            // OEM companion/browser/video bloat across major brands (fallback when missing in UAD-ng)
            "com.mi.globalbrowser", "com.miui.videoplayer", "com.mi.global.bbs", "com.miui.yellowpage",
            "com.heytap.browser", "com.heytap.music", "com.oplus.games", "com.coloros.gamespaceui",
            "com.samsung.android.app.watchmanagerstub", "com.samsung.android.game.gamehome",
            "com.samsung.android.arzone", "com.samsung.android.bixby.agent",
            "com.motorola.demo", "com.motorola.genie",
            "com.transsion.phoenix", "com.transsion.aha", "com.talpa.hibrowser",
            "com.vivo.website", "com.vivo.childrenmode", "com.vivo.easyshare",
            "com.vivo.browser", "com.vivo.video", "com.vivo.compass",
            "com.vivo.space", "com.vivo.feedback", "com.vivo.tips", "com.vivo.hybrid"
        )
        private val GAME_OR_LOAN_PATTERNS = listOf(
            "candycrush", "blockblast", "block.juggle", "mahjong", "tiletrip", "woodoku",
            "rummy", "dream11", "ludo.king", "bubblepop", "bubbleshooter", "watersort",
            "wordconnect", "rotatering", "rotate.ring", "webnovel", "qidian", "dreame.reader",
            "kreditbee", "moneyview", "cashe.android", "finshell", "app.buzz.share"
        )
        private val ALWAYS_YOURS_PATTERNS = listOf(
            "whatsapp", "telegram", "signal", "digilocker", "umang", "maadhaar", "aarogyasetu",
            "bhim", "amazonpay", "mobikwik", "cred", "upiapp", "myairtelapp", "myjio",
            "calculator", "soundrecorder", "screenrecorder", "filemanager", "bbkmusic", "vivo.notes",
            "vivo.weather", "miui.notes", "miui.weather2", "popupcalculator"
        )
        private val CORE_DENYLIST = setOf(
            "android", "com.android.systemui", "com.android.settings", "com.android.shell",
            "com.android.phone", "com.android.server.telecom", "com.android.packageinstaller",
            "com.google.android.packageinstaller", "com.android.permissioncontroller",
            "com.google.android.permissioncontroller", "com.android.bluetooth", "com.android.nfc",
            "com.android.se", "com.android.location.fused", "com.android.externalstorage",
            "com.android.documentsui", "com.google.android.documentsui", "com.android.mtp",
            "com.android.inputdevices", "com.android.keychain", "com.android.certinstaller",
            "com.android.vpndialogs", "com.android.captiveportallogin", "com.android.extservices",
            "com.google.android.ext.services", "com.android.modulemetadata",
            "com.google.android.modulemetadata", "com.android.carrierconfig", "com.android.provision",
            "com.google.android.gms", "com.google.android.gsf", "com.android.vending",
            "com.google.android.webview", "com.android.webview", "com.google.android.setupwizard",
            "com.huawei.photos", "com.hihonor.photos", "com.android.stk", "com.android.mms",
            "com.android.mms.service"
        )
        private val DENY_WORDS = listOf(
            "ims", "telephony", "volte", "vowifi", "wfc", "cellbroadcast", "emergency", "sos",
            "overlay", "rro", "framework", "setupwizard", "provision", "updater", "ota", "fota",
            "systemupdate", "biometric", "fingerprint", "faceunlock", "facerecognition",
            "camera", "snapcam", "gallery", "album", "keyguard", "lockscreen", "mediaprovider",
            "securitycenter", "knox", "findmy"
        )
        private val SAFETY_KEEP_EXACT = setOf(
            "com.qualcomm.qti.xrcb", "com.mediatek.wfo.impl", "com.volte.config",
            "com.miui.systemui.plugin", "com.motorola.launcherconfig", "com.motorola.launcher3",
            "com.motorola.ccc.ota", "com.iqoo.secure"
        )
        private val SAMSUNG_SAFETY = setOf(
            "com.sec.spp.push", "com.samsung.android.app.updatecenter", "com.samsung.android.rampart",
            "com.hiya.star", "com.samsung.android.smartcallprovider", "com.samsung.android.fmm",
            "com.samsung.android.authfw", "com.samsung.android.samsungpass",
            "com.samsung.android.samsungpassautofill"
        )
        private val VIVO_SAFETY = setOf(
            "com.vivo.upslide", "com.vivo.secime.service", "com.vivo.daemonservice",
            "com.volte.config", "com.mediatek.wfo.impl"
        )
        private val COLOROS_SAFETY = setOf("com.oplus.securepay", "com.oplus.phonemanager")
        private val SAFETY_SUBSTRINGS = listOf(
            "atfwd", "iwlan", "volte", "vowifi", "wfc", "wfo", "xdivert", "qcrilmsgtunnel",
            "confdialer", "vsim", "simactivate", "entitlement", "kryten", "mainline",
            "adservices", "ondevicepersonalization", "federatedcompute", "colorservice",
            "qcolor", "powersavemode", "ifaa", "soter", "trustservice", "touchservice",
            "credentialmanager", "secime"
        )
        private val PROBABLY_YOURS_EXACT = setOf(
            "com.google.android.youtube", "com.google.android.apps.maps", "com.google.android.gm",
            "com.google.android.apps.docs", "com.google.android.apps.photos", "com.google.android.calendar",
            "com.google.android.apps.bard", "com.google.android.apps.messaging",
            "com.google.android.apps.nbu.files", "com.google.android.apps.youtube.mango",
            "com.google.android.apps.mapslite", "com.google.android.gm.lite",
            "com.google.android.apps.nbu.paisa.user", "in.org.npci.upiapp",
            "com.dot.app.sancharsaathi", "com.jio.myjio", "com.myairtelapp",
            "com.whatsapp", "com.netflix.mediaclient", "com.samsung.android.forest",
            "com.vivo.assistantfunction", "com.google.android.apps.wellbeing"
        )
        private val COLOROS_REFUSALS = setOf(
            "com.heytap.market", "com.nearme.gamecenter", "com.nearme.instant.platform", "com.oplus.olc"
        )
        private val VIVO_REFUSALS = setOf(
            "com.vivo.appstore", "com.vivo.pushservice", "com.vivo.assistant", "com.vivo.assistantfunction",
            "com.bbk.iqoo.logsystem", "com.bbk.cloud", "com.vivo.doubleinstance", "com.vivo.floatingball",
            "com.vivo.gamewatch", "com.vivo.minscreen", "com.vivo.smartkey", "com.vivo.vms",
            "com.vivo.vtouch", "com.vivo.weather.provider", "com.vivo.magazine"
        )
        private val EXACT_NAMES = mapOf(
            "com.samsung.android.dynamiclock" to "Glance (Samsung Wallpaper services)",
            "com.glance.internet" to "Glance",
            "com.glance.lockscreenm" to "Glance for Motorola",
            "com.miui.android.fashiongallery" to "Wallpaper Carousel (Glance)",
            "com.miui.msa.global" to "MSA Ad Service",
            "com.miui.systemadsolution" to "System Ad Solution",
            "com.heytap.pictorial" to "Lock Screen Magazine",
            "com.coloros.pictorial" to "Lock Screen Magazine",
            "com.vivo.magazine" to "Lock Screen Poster",
            "com.vivo.browser" to "vivo Browser",
            "com.vivo.website" to "vivo.com",
            "com.vivo.space" to "vivo.com Space",
            "com.vivo.childrenmode" to "Kids Mode",
            "com.vivo.easyshare" to "EasyShare",
            "com.vivo.compass" to "vivo Compass",
            "com.vivo.video" to "vivo Video",
            "com.vivo.feedback" to "vivo Feedback",
            "com.vivo.hybrid" to "Quick Apps",
            "com.vivo.imanager" to "iManager",
            "com.bbk.theme" to "Themes",
            "com.oplus.themestore" to "Theme Store",
            "com.android.thememanager" to "Themes",
            "com.samsung.android.themestore" to "Galaxy Themes",
            "com.motorola.smartfeed" to "Moto Smart Feed",
            "com.motorola.brapps" to "App Box",
            "com.motorola.ccc.notification" to "Moto Notifications",
            "com.sec.android.app.samsungapps" to "Galaxy Store",
            "com.heytap.market" to "App Market",
            "com.nearme.gamecenter" to "Game Center",
            "com.xiaomi.mipicks" to "GetApps",
            "com.vivo.appstore" to "V-Appstore",
            "com.indus.appstore" to "Indus Appstore",
            "com.samsung.android.app.spage" to "Samsung Free",
            "com.mygalaxy" to "My Galaxy",
            "com.finshell.fin" to "FinShell Pay",
            "in.amazon.mshop.android.shopping" to "Amazon Shopping",
            "com.facebook.katana" to "Facebook",
            "com.instagram.android" to "Instagram",
            "app.buzz.share" to "Helo",
            "com.helo.android" to "Helo",
            "com.qidian.int.reader" to "Webnovel",
            "com.webnovel.reader" to "Webnovel",
            "com.dreame.reader" to "Dreame",
            "com.spotify.music" to "Spotify",
            "com.gaana" to "Gaana",
            "in.startv.hotstar" to "JioHotstar",
            "org.mozilla.firefox" to "Firefox",
            "com.opera.browser" to "Opera Browser",
            "com.opera.mini.native" to "Opera Mini",
            "com.opera.browser.beta" to "Opera Beta",
            "com.ucmobile.intl" to "UC Browser",
            "com.block.juggle" to "Block Blast",
            "net.one97.paytm" to "Paytm",
            "com.phonepe.app" to "PhonePe",
            "com.truecaller" to "Truecaller",
            "com.whatsapp" to "WhatsApp",
            "com.netflix.mediaclient" to "Netflix",
            "com.google.android.gm" to "Gmail",
            "com.google.android.apps.docs" to "Google Drive",
            "com.google.android.apps.maps" to "Google Maps",
            "com.google.android.apps.photos" to "Google Photos",
            "com.google.android.youtube" to "YouTube",
            "com.google.android.calendar" to "Google Calendar",
            "com.google.android.apps.bard" to "Gemini",
            "com.google.android.apps.messaging" to "Google Messages",
            "com.google.android.apps.nbu.files" to "Files by Google",
            "com.google.android.apps.googleassistant" to "Google Assistant",
            "com.google.android.videos" to "Google TV",
            "com.google.android.apps.tachyon" to "Google Meet",
            "com.google.android.apps.magazines" to "Google News",
            "com.google.android.music" to "Google Play Music",
            "com.google.android.apps.nbu.paisa.user" to "Google Pay"
        )
    }
}

data class ClassificationResult(
    val candidates: List<Candidate>,
    val safetyKept: List<Pair<String, String>>,
    val probablyYours: List<Pair<String, String>>,
    val glanceNote: String,
    val downloadedType: Set<String>
)
