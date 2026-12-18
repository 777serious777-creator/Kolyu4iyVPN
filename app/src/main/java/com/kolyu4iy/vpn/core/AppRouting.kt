package com.kolyu4iy.vpn.core

/** How traffic is sent into the VPN tunnel. */
enum class AppRoutingMode(val id: String, val title: String) {
    ALL("all", "Весь интернет"),
    SELECTED("selected", "Только выбранные сервисы");

    companion object {
        fun fromId(id: String?): AppRoutingMode = entries.firstOrNull { it.id == id } ?: ALL
    }
}

/** What per-app routing resolves to on this device right now. */
data class RoutingPlan(
    /** Package names for IncludedApplications; empty means the tunnel carries all traffic. */
    val includedPackages: List<String>,
    /** Human-readable description of the effective routing, shown in the UI. */
    val summary: String,
    val installedServices: Int = 0,
    val installedApps: Int = 0,
) {
    val restrictsApps: Boolean get() = includedPackages.isNotEmpty()
}

/**
 * Pure helpers for per-app split routing. Config keys mirror AmneziaWG's wg-quick format:
 * `IncludedApplications = pkg1, pkg2` (GoBackend forwards them to VpnService.Builder as
 * addAllowedApplication). Included and excluded lists cannot be mixed on Android, so injecting
 * an included list removes any ExcludedApplications lines from the configuration.
 */
object AppRouting {
    const val INCLUDE_KEY = "IncludedApplications"
    const val EXCLUDE_KEY = "ExcludedApplications"

    private val PACKAGE_PATTERN = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")

    fun isValidPackage(name: String): Boolean = name.length <= 200 && PACKAGE_PATTERN.matches(name)

    /**
     * Resolves the effective routing. In [AppRoutingMode.SELECTED] only packages of the chosen
     * services that are actually installed are tunneled, plus [ownPackage] so the app's own
     * traffic checks go through the tunnel too. When nothing matches (or mode is ALL) the tunnel
     * carries the whole internet; the summary says so honestly.
     */
    fun plan(
        mode: AppRoutingMode,
        selectedServiceIds: Set<String>,
        isInstalled: (String) -> Boolean,
        ownPackage: String?,
    ): RoutingPlan {
        if (mode == AppRoutingMode.ALL) return RoutingPlan(emptyList(), "Весь интернет")
        val packages = LinkedHashSet<String>()
        var services = 0
        for (preset in ServiceCatalog.presets) {
            if (preset.id !in selectedServiceIds) continue
            var found = false
            for (pkg in preset.packages) {
                if (!isValidPackage(pkg)) continue
                if (runCatching { isInstalled(pkg) }.getOrDefault(false)) {
                    packages += pkg
                    found = true
                }
            }
            if (found) services++
        }
        if (packages.isEmpty()) {
            return RoutingPlan(emptyList(), "Весь интернет — выбранные сервисы не найдены на телефоне")
        }
        val apps = packages.size
        if (ownPackage != null && isValidPackage(ownPackage)) packages.add(ownPackage)
        return RoutingPlan(
            includedPackages = packages.toList(),
            summary = "Только выбранные сервисы · $services серв. · $apps прил.",
            installedServices = services,
            installedApps = apps,
        )
    }

    /**
     * Rewrites [config] so it carries [packages] as `IncludedApplications` inside [Interface].
     * Existing application lists are replaced (Android allows only one mode at a time). Returns
     * the input unchanged when no valid package names are supplied.
     */
    fun injectIncludedApplications(config: String, packages: List<String>): String {
        val valid = packages.map { it.trim() }.filter { isValidPackage(it) }.distinct()
        if (valid.isEmpty()) return config
        val lines = config.replace("\r\n", "\n").replace('\r', '\n').split('\n').toMutableList()
        lines.removeAll { line ->
            val key = line.substringBefore('=').trim()
            line.contains('=') && (key.equals(INCLUDE_KEY, ignoreCase = true) || key.equals(EXCLUDE_KEY, ignoreCase = true))
        }
        val includeLine = "$INCLUDE_KEY = ${valid.joinToString(", ")}"
        val interfaceIndex = lines.indexOfFirst { it.trim().equals("[Interface]", ignoreCase = true) }
        if (interfaceIndex < 0) {
            return (listOf("[Interface]", includeLine, "") + lines).joinToString("\n")
        }
        var sectionEnd = lines.size
        for (i in interfaceIndex + 1 until lines.size) {
            if (lines[i].trim().startsWith("[")) {
                sectionEnd = i
                break
            }
        }
        var insertAt = sectionEnd
        while (insertAt > interfaceIndex + 1 && lines[insertAt - 1].isBlank()) insertAt--
        lines.add(insertAt, includeLine)
        return lines.joinToString("\n")
    }
}
