package com.v2ray.ang.handler

import com.v2ray.ang.dto.entities.SubscriptionItem

internal fun sameSubscriptionUrl(first: String, second: String): Boolean {
    val key = first.trim().substringBefore('#')
    return key.isNotBlank() && key == second.trim().substringBefore('#')
}

internal fun orderByDelay(ids: List<String>, read: (String) -> Long?): List<String> =
    ids.map { id -> id to (read(id)?.takeIf { it > 0 } ?: Long.MAX_VALUE) }
        .sortedBy { it.second }.map { it.first }

/** Preserve progress made while the editor was open. Reject conflicting settings changes. */
internal fun mergeSubscriptionEdit(
    original: SubscriptionItem, current: SubscriptionItem, edited: SubscriptionItem
): SubscriptionItem? {
    if (original.copy(lastUpdated = current.lastUpdated, usage = current.usage) != current) return null
    return if (current.url == edited.url) edited.copy(lastUpdated = current.lastUpdated, usage = current.usage)
    else edited.copy(lastUpdated = -1L, usage = null)
}

/** Must run under the same index lock as edits and deletes. */
internal fun commitIfCurrent(
    current: SubscriptionItem?,
    expected: SubscriptionItem,
    save: () -> Int,
    markUpdated: (SubscriptionItem) -> Unit
): Int {
    if (current != expected || !current.enabled) return 0
    val count = save()
    if (count > 0) markUpdated(current.copy(lastUpdated = System.currentTimeMillis()))
    return count
}

internal fun removableProfiles(
    candidates: Collection<String>,
    indexed: List<String>,
    selected: String?
): Set<String> = candidates.intersect(indexed.toSet()).filterTo(mutableSetOf()) { it != selected }
