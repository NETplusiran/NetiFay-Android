package com.v2ray.ang.ui

/**
 * Pure selection operations shared by application-list screens.
 *
 * Keeping the calculations separate lets bulk actions build one result before it is published.
 */
internal object AppSelection {

    fun invert(currentSelection: Set<String>, packageNames: Collection<String>): Set<String> {
        return currentSelection.toMutableSet().apply {
            packageNames.forEach { packageName ->
                if (!add(packageName)) {
                    remove(packageName)
                }
            }
        }
    }

    // An exported list contains the selected packages, including in bypass mode.
    private val packageName = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)*")

    fun imported(text: String, installed: Set<String>, currentBypass: Boolean = false): Pair<Boolean, Set<String>>? {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val mode = lines.firstOrNull()?.toBooleanStrictOrNull()
        val names = if (mode == null) lines else lines.drop(1)
        if (names.any { !packageName.matches(it) || it !in installed }) return null
        val selected = names.intersect(installed)
        // Older plain lists describe which apps should be proxied.
        if (mode == null) {
            if (selected.isEmpty()) return null
            return currentBypass to if (currentBypass) installed - selected else selected
        }
        val bypass = mode
        if (selected.isEmpty() && (names.isNotEmpty() || !bypass)) return null
        return bypass to selected
    }

    fun fromProxyList(
        packageNames: Collection<String>,
        proxyAppList: String,
        bypassApps: Boolean,
        forceGoogleApps: Boolean
    ): Set<String> {
        val packages = proxyAppList.lineSequence().map { it.substringBefore('#').trim() }.toSet()
        return buildSet(packageNames.size) {
            packageNames.forEach { packageName ->
                val shouldProxy = shouldProxy(packageName, packages, forceGoogleApps)
                val shouldSelect = if (bypassApps) !shouldProxy else shouldProxy
                if (shouldSelect) {
                    add(packageName)
                }
            }
        }
    }

    private fun shouldProxy(packageName: String, proxyAppList: Set<String>, forceGoogleApps: Boolean): Boolean {
        if (forceGoogleApps) {
            if (packageName == "com.google.android.webview") return false
            if (packageName.startsWith("com.google.")) return true
        }
        return proxyAppList.contains(packageName)
    }
}
