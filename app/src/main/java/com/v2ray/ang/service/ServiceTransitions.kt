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

/** Main-thread commands, with a volatile stop signal for the network worker. */
internal class StopGate {
    @Volatile var stopping = false
        private set
    private var restart = false
    fun requestRestart(value: Boolean) { restart = value }
    fun begin(): Boolean {
        if (stopping) return false
        stopping = true
        return true
    }
    fun finish(stopped: Boolean): Boolean {
        val launch = stopping && stopped && restart
        restart = false
        stopping = false
        return launch
    }
}
