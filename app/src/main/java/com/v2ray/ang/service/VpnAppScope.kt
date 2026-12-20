package com.v2ray.ang.service

/** An empty Android allowlist would tunnel every application. */
internal fun configureAppScope(
    selected: Set<String>,
    self: String,
    bypass: Boolean,
    applyPackage: (String, Boolean) -> Boolean
): Boolean {
    if (bypass && !applyPackage(self, true)) return false
    var allowed = false
    for (name in selected) {
        if (name != self && applyPackage(name, bypass)) allowed = true
    }
    return bypass || allowed
}
