package com.v2ray.ang.dto

import java.io.Serializable

/**
 * One second of traffic, sent from the daemon process to the UI process.
 *
 * Only the scalars travel: the home screen keeps its own sparkline history, so we do not
 * ship the whole sample window across a broadcast every tick.
 *
 * @param upSpeed/downSpeed bytes per second over the last tick (proxy + direct)
 * @param sessionUp/sessionDown bytes accumulated since the session started
 * @param connectedSince elapsed realtime millis the session started, or 0 when not connected
 */
data class TrafficTick(
    val upSpeed: Double = 0.0,
    val downSpeed: Double = 0.0,
    val sessionUp: Long = 0L,
    val sessionDown: Long = 0L,
    val connectedSince: Long = 0L,
) : Serializable {
    companion object {
        private const val serialVersionUID = 1L
    }
}
