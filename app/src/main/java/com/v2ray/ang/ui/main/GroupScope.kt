package com.v2ray.ang.ui.main

import com.v2ray.ang.AppConfig
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.withPermit
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.dto.entities.ServersCache

internal fun filterProfiles(servers: List<ServersCache>, query: String): List<ServersCache> {
    val keyword = query.trim()
    if (keyword.isEmpty()) return servers
    val pattern = searchPattern(keyword)
    return servers.filter { server ->
        val profile = server.profile
        pattern.containsMatchIn(profile.remarks) ||
            pattern.containsMatchIn(profile.description.orEmpty()) ||
            pattern.containsMatchIn(profile.server.orEmpty()) ||
            pattern.containsMatchIn(profile.configType.name)
    }
}

internal suspend fun <T : Any> cachedGroup(
    refresh: Boolean, cached: suspend () -> T?, load: suspend () -> T
): T = if (refresh) load() else cached() ?: load()

// The test service interprets an empty index as a request for all profiles.
internal fun testIndex(group: String): String = when (group) {
    ALL_GROUP -> ""
    "" -> AppConfig.DEFAULT_SUBSCRIPTION_ID
    else -> group
}

internal fun locateIndex(
    groups: List<String>, expanded: Collection<String>,
    rows: Map<String, List<ServersCache>>, target: com.v2ray.ang.dto.LocateTarget
): Int? {
    var position = 0
    for (group in groups) {
        if (group == target.groupId && target.serverGuid.isEmpty()) return position
        position++ // header
        if (group !in expanded) continue
        val servers = rows[group].orEmpty()
        if (group == target.groupId) {
            val offset = servers.indexOfFirst { it.guid == target.serverGuid }
            return if (offset < 0) null else position + offset
        }
        position += servers.size
    }
    return null
}

internal const val ALL_GROUP = "__all_profiles__"

internal fun String.isSubscriptionGroup() =
    isNotBlank() && this != ALL_GROUP && this != AppConfig.DEFAULT_SUBSCRIPTION_ID

internal fun sortTargets(group: String, subscriptions: List<String>): List<String> =
    if (group == ALL_GROUP) listOf("") + subscriptions.filter { it.isSubscriptionGroup() }
    else listOf(group)

internal fun duplicateGuids(servers: List<ServersCache>, selected: String?): List<String> {
    val seen = hashSetOf<Pair<String, com.v2ray.ang.dto.entities.ProfileItem>>()
    return servers.sortedByDescending { it.guid == selected }.mapNotNull { server ->
        val profile = server.profile
        if (profile.configType.isComplexType()) return@mapNotNull null
        server.guid.takeUnless { seen.add(profile.subscriptionId to profile.duplicateIdentity()) }
    }
}

internal fun searchPattern(keyword: String): Regex = try {
    Regex(keyword, RegexOption.IGNORE_CASE)
} catch (_: java.util.regex.PatternSyntaxException) {
    Regex(Regex.escape(keyword), RegexOption.IGNORE_CASE)
}

internal data class AutoPingTargets(
    val guids: List<String>,
    val refreshed: Boolean? = null,
    val canRefresh: Boolean = false
)

internal suspend fun autoPingTargets(
    subscriptions: List<com.v2ray.ang.dto.entities.SubscriptionCache>,
    refresh: suspend (com.v2ray.ang.dto.entities.SubscriptionCache) -> Boolean,
    servers: (String) -> List<String>,
    retry: Boolean = false
): AutoPingTargets {
    val eligible = subscriptions.filter {
        it.guid.isSubscriptionGroup() && it.subscription.enabled && it.subscription.autoUpdate && it.subscription.url.isNotBlank()
    }
    // Read the complete index after updates, including manual and unchanged profiles.
    val refreshed = if (retry) kotlinx.coroutines.coroutineScope {
        val permits = kotlinx.coroutines.sync.Semaphore(3)
        eligible.map { sub -> async { permits.withPermit { refresh(sub) } } }.awaitAll().any { it }
    } else null
    return AutoPingTargets(servers(ALL_GROUP), refreshed, !retry && eligible.isNotEmpty())
}
