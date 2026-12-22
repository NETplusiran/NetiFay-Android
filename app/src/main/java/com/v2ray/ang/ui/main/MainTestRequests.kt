package com.v2ray.ang.ui.main

import java.util.UUID
import com.v2ray.ang.R

enum class ConnectionMode(val key: String, val title: Int, val option: Int) {
    MANUAL("manual", R.string.net_mode_manual, R.string.net_mode_pick),
    QUICK("quick", R.string.net_mode_quick, R.string.net_mode_quick_option),
    OPTIMAL("optimal", R.string.net_mode_optimal, R.string.net_mode_optimal_option);

    companion object {
        fun restore(key: String?, legacyAuto: Boolean): ConnectionMode =
            if (key == null && legacyAuto) QUICK else entries.firstOrNull { it.key == key } ?: MANUAL
    }
}

/** Main-thread request ownership; a late reply must not complete a newer test. */
internal class MainTestRequests {
    class Bulk(val id: String, val groupId: String, val autoConnect: Boolean = false,
               val sortAfter: Boolean = false, val optimal: Boolean = false) {
        private val received = mutableSetOf<String>()
        var expected: Set<String>? = null
        val complete get() = expected?.let { it == received } ?: true
        var resultsReceived = 0
            private set
        var canRefresh = false
        var isRefresh = false
        var fallback: com.v2ray.ang.dto.RealPingResult? = null
        val needsRefresh: Boolean
            get() = canRefresh && (fastest?.delayMillis ?: Long.MAX_VALUE) > 500L

        var fastest: com.v2ray.ang.dto.RealPingResult? = null
            private set

        val readyForQuickConnect get() = autoConnect && !optimal && (fastest?.delayMillis ?: Long.MAX_VALUE) < 200L
        var runnerUp: com.v2ray.ang.dto.RealPingResult? = null
            private set

        fun record(result: com.v2ray.ang.dto.RealPingResult) {
            if (expected?.contains(result.guid) == false) return
            if (!received.add(result.guid)) return
            resultsReceived++
            if (autoConnect && result.delayMillis > 0 && result.delayMillis < (fastest?.delayMillis ?: Long.MAX_VALUE)) {
                runnerUp = fastest
                fastest = result
            } else if (autoConnect && result.delayMillis > 0 && result.delayMillis < (runnerUp?.delayMillis ?: Long.MAX_VALUE)) {
                runnerUp = result
            }
        }
    }

    private var current: String? = null
    var bulk: Bulk? = null
        private set
    val currentActive: Boolean get() = current != null
    val isTesting: Boolean get() = current != null || bulk != null

    fun beginCurrent(): String = UUID.randomUUID().toString().also { current = it }

    fun completeCurrent(id: String): Boolean {
        if (id != current) return false
        current = null
        return true
    }

    fun invalidateCurrent() {
        current = null
    }

    fun beginBulk(groupId: String, autoConnect: Boolean = false, sortAfter: Boolean = false, optimal: Boolean = false): Bulk =
        Bulk(UUID.randomUUID().toString(), groupId, autoConnect, sortAfter, optimal).also { bulk = it }

    fun completeBulk(id: String): Bulk? {
        val request = bulk?.takeIf { it.id == id } ?: return null
        bulk = null
        return request
    }

    fun cancelIfCurrent(id: String): Boolean {
        if (bulk?.id != id) return false
        bulk = null
        return true
    }

    fun cancelBulk() {
        bulk = null
    }
}
