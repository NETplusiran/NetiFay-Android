package com.v2ray.ang.handler

import java.io.InputStream
import java.io.IOException

internal fun <T> applyVerifiedScope(previous: T, next: T, write: (T) -> Boolean, rollbackFailed: () -> Unit): Boolean {
    if (runCatching { write(next) }.getOrDefault(false)) return true
    if (!runCatching { write(previous) }.getOrDefault(false)) rollbackFailed()
    return false
}

internal fun deletionGroups(
    ids: List<String>, invalidOnly: Boolean, delay: (String) -> Long?, owner: (String) -> String?
): Map<String, List<String>> = ids.asSequence().filter { it.isNotBlank() }.distinct()
    .filter { !invalidOnly || (delay(it) ?: 0L) < 0L }
    .mapNotNull { id -> owner(id)?.let { it to id } }
    .groupBy({ it.first }, { it.second })

internal class PendingOperations {
    private var count = 0
    fun begin(): Boolean = ++count > 0
    fun finish(): Boolean {
        check(count > 0)
        return --count > 0
    }
}

// Keep concurrent additions in their existing slots, never restore deleted IDs.
internal fun mergeOrder(current: List<String>, requested: List<String>): List<String> {
    val live = current.toHashSet()
    val order = requested.distinct().filter { it in live }
    val moved = order.toHashSet()
    val iterator = order.iterator()
    return current.distinct().map { if (it in moved) iterator.next() else it }
}

// An unreadable sibling index cannot prove that a payload belongs only to this group.
internal fun exclusiveProfiles(ids: List<String>, shared: Set<String>?): List<String>? {
    if (ids.isEmpty()) return emptyList()
    if (shared == null) return null
    return ids.distinct().filterNot { it in shared }
}

internal fun readConfigText(input: InputStream, limit: Int = 4 * 1024 * 1024): String {
    val bytes = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        if (n > limit - bytes.size()) throw IOException("Configuration exceeds import limit")
        bytes.write(buffer, 0, n)
    }
    return bytes.toString("UTF-8")
}
