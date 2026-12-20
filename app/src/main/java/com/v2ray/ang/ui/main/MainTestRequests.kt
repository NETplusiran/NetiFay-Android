package com.v2ray.ang.ui.main

import java.util.UUID

/** Main-thread request ownership; a late reply must not complete a newer test. */
internal class MainTestRequests {
    class Bulk(val id: String, val groupId: String, val autoConnect: Boolean = false) {
        var canRefresh = false
        val needsRefresh: Boolean
            get() = canRefresh && (fastest?.delayMillis ?: Long.MAX_VALUE) > 500L

        var fastest: com.v2ray.ang.dto.RealPingResult? = null
            private set

        fun record(result: com.v2ray.ang.dto.RealPingResult) {
            if (autoConnect && result.delayMillis > 0 && result.delayMillis < (fastest?.delayMillis ?: Long.MAX_VALUE)) {
                fastest = result
            }
        }
    }

    private var current: String? = null
    var bulk: Bulk? = null
        private set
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

    fun beginBulk(groupId: String, autoConnect: Boolean = false): Bulk = Bulk(UUID.randomUUID().toString(), groupId, autoConnect).also { bulk = it }

    fun completeBulk(id: String): Bulk? {
        val request = bulk?.takeIf { it.id == id } ?: return null
        bulk = null
        return request
    }

    fun cancelBulk() {
        bulk = null
    }
}
