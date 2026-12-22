package com.v2ray.ang.service

/** Only the currently selected upstream may clear or update the VPN binding. */
internal class Upstream<T : Any> {
    private var current: T? = null
    private var seen = false
    fun available(value: T): Boolean {
        val changed = seen && current != value
        current = value
        seen = true
        return changed
    }
    fun matches(value: T) = current == value
    fun lost(value: T): Boolean {
        if (!matches(value)) return false
        current = null
        return true
    }
}

internal fun recoveryDelay(attempt: Int): Long =
    (750L shl attempt.coerceIn(0, 7)).coerceAtMost(60_000L)

internal fun mayRecover(stopping: Boolean, sameOwner: Boolean, running: Boolean, recovering: Boolean) =
    !stopping && sameOwner && (running || recovering)

/** A quiet tunnel is normal. Only sustained one-way traffic warrants a warning. */
internal class TunnelProgress {
    private var previous: LongArray? = null
    private var oneWay = 0
    fun stalled(stats: LongArray): Boolean {
        require(stats.size >= 4)
        val old = previous
        previous = stats.copyOf()
        if (old == null) return false
        val sent = stats[0] > old[0] || stats[1] > old[1]
        val received = stats[2] > old[2] || stats[3] > old[3]
        oneWay = if (sent && !received) oneWay + 1 else 0
        return oneWay >= 3
    }
}

internal fun requiresConfirmation(delay: Long) = delay <= 0L

/** Never apply destructive cleanup when the entire network may be down. */
internal fun confirmedFailures(results: Map<String, Long>): List<String> =
    if (results.values.none { it > 0L }) emptyList()
    else results.filterValues { it < 0L }.keys.toList()

/** Main-thread commands, with a volatile stop signal for the network worker. */
internal class StopGate {
    @Volatile var stopping = false
        private set
    var stopUnconfirmed = false
        private set
    private var restart = false
    fun requestRestart(value: Boolean) { restart = value }
    fun acceptsSettingsRestart() = !stopping && !stopUnconfirmed
    fun begin(): Boolean {
        if (stopping) return false
        stopping = true
        return true
    }
    fun finish(stopped: Boolean): Boolean {
        if (stopping) stopUnconfirmed = !stopped
        val launch = stopping && stopped && restart
        restart = false
        stopping = false
        return launch
    }
}
