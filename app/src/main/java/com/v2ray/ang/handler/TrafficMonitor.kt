package com.v2ray.ang.handler

import android.content.Context
import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.dto.TrafficTick
import com.v2ray.ang.helper.MessageHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Single owner of outbound traffic polling.
 *
 * The core drains its counters on every read: whatever one caller queries is gone for the
 * next one. Two independent pollers would therefore split the numbers between them, so
 * every consumer (speed notification, home screen) reads this shared state instead of
 * calling [CoreServiceManager.queryAllOutboundTrafficStats] directly.
 *
 * This object only ever polls inside the `:daemon` process, where the core lives. The UI runs
 * in a different process and gets its own empty copy of this singleton, so [state] is useless
 * there: every tick is additionally broadcast as [AppConfig.MSG_STATE_TRAFFIC] and the UI
 * consumes that instead.
 */
object TrafficMonitor {

    private const val POLL_INTERVAL_MS = 1000L

    /** Roughly a minute of history at one sample per second. */
    private const val HISTORY = 60

    /**
     * @param proxyUp/proxyDown bytes moved through proxy outbounds during the last tick
     * @param sessionUp/sessionDown bytes accumulated since the current session started
     * @param upSpeed/downSpeed bytes per second over the last tick (proxy + direct)
     * @param connectedSince elapsed realtime millis the session started, or 0 when not connected
     */
    data class Snapshot(
        val proxyUp: Long = 0L,
        val proxyDown: Long = 0L,
        val directUp: Long = 0L,
        val directDown: Long = 0L,
        val proxyUpSpeed: Double = 0.0,
        val proxyDownSpeed: Double = 0.0,
        val directUpSpeed: Double = 0.0,
        val directDownSpeed: Double = 0.0,
        val sessionUp: Long = 0L,
        val sessionDown: Long = 0L,
        val connectedSince: Long = 0L,
        /** Recent per-second samples, oldest first, for the sparklines. */
        val upSamples: List<Float> = emptyList(),
        val downSamples: List<Float> = emptyList(),
    ) {
        val upSpeed: Double get() = proxyUpSpeed + directUpSpeed
        val downSpeed: Double get() = proxyDownSpeed + directDownSpeed
    }

    private val _state = MutableStateFlow(Snapshot())
    val state: StateFlow<Snapshot> = _state.asStateFlow()

    private var job: Job? = null
    private var appContext: Context? = null

    /**
     * Whether a UI screen is currently showing the numbers. Written from the broadcast
     * receiver thread and read from the polling coroutine, hence volatile.
     */
    @Volatile
    private var uiSubscribed = false
    private var lastQueryTime = 0L
    private var sessionUp = 0L
    private var sessionDown = 0L
    private var connectedSince = 0L
    private val upHistory = ArrayDeque<Float>()
    private val downHistory = ArrayDeque<Float>()

    /**
     * Starts polling. Safe to call repeatedly; only the first call takes effect.
     *
     * @param context any context from the daemon process; used to push ticks to the UI process.
     */
    @Synchronized
    fun start(context: Context) {
        if (job != null) return

        appContext = context.applicationContext
        lastQueryTime = android.os.SystemClock.elapsedRealtime()
        connectedSince = lastQueryTime
        sessionUp = 0L
        sessionDown = 0L
        upHistory.clear()
        downHistory.clear()
        _state.value = Snapshot(connectedSince = connectedSince)

        job = CoroutineScope(Dispatchers.IO).launch {
            while (isActive) {
                val fast = uiSubscribed || runCatching { MmkvManager.decodeSettingsBool(AppConfig.PREF_SPEED_ENABLED) }.getOrDefault(false)
                delay(if (fast) POLL_INTERVAL_MS else 5000L)
                try {
                    pollOnce(coroutineContext[Job]!!)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    com.v2ray.ang.util.LogUtil.e(AppConfig.TAG, "Traffic polling failed", e)
                }
            }
        }
    }

    /** Stops polling and clears the session counters. */
    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
        lastQueryTime = 0L
        sessionUp = 0L
        sessionDown = 0L
        connectedSince = 0L
        upHistory.clear()
        downHistory.clear()
        _state.value = Snapshot()
        broadcast(TrafficTick())
        // The daemon unregisters its receiver right after this, so an unsubscribe the UI sends
        // while disconnected (e.g. going to background) is never heard. Without this reset the
        // flag would stay true and the next start from the quick-settings tile would push ticks
        // to a UI nobody is looking at. A visible UI re-subscribes on its own when the tunnel
        // comes back up (StatusHeader keys its effect on isRunning); reloads never call stop().
        uiSubscribed = false
        appContext = null
    }

    /**
     * Called when the UI process starts or stops showing traffic.
     *
     * Subscribing replays the current snapshot straight away so a screen that opens mid-session
     * does not sit blank until the next poll.
     */
    fun setUiSubscribed(subscribed: Boolean) {
        if (uiSubscribed == subscribed) return
        uiSubscribed = subscribed
        if (subscribed) broadcast(state.value.toTick())
    }

    private fun Snapshot.toTick() = TrafficTick(
        upSpeed = this.upSpeed,
        downSpeed = this.downSpeed,
        sessionUp = this.sessionUp,
        sessionDown = this.sessionDown,
        connectedSince = this.connectedSince,
    )

    /**
     * Pushes one tick to the UI process.
     *
     * Skipped while no UI is subscribed: waking the other process once a second to update a
     * screen nobody is looking at costs battery for nothing.
     */
    private fun broadcast(tick: TrafficTick) {
        if (!uiSubscribed) return
        val ctx = appContext ?: return
        MessageHelper.sendMsg2UI(ctx, AppConfig.MSG_STATE_TRAFFIC, tick)
    }

    private fun pollOnce(owner: Job) {
        val stats = CoreServiceManager.queryAllOutboundTrafficStats()
        publish(owner, stats)
    }

    @Synchronized
    private fun publish(owner: Job, stats: List<com.v2ray.ang.dto.OutboundTrafficStat>) {
        if (job !== owner || !owner.isActive) return

        val now = android.os.SystemClock.elapsedRealtime()
        val elapsed = (now - lastQueryTime).coerceAtLeast(1L) / 1000.0
        lastQueryTime = now

        var proxyUp = 0L
        var proxyDown = 0L
        var directUp = 0L
        var directDown = 0L

        stats.forEach { stat ->
            when {
                stat.tag == AppConfig.TAG_DIRECT -> when (stat.direction) {
                    AppConfig.UPLINK -> directUp += stat.value
                    AppConfig.DOWNLINK -> directDown += stat.value
                }

                // Every non-blocked outbound counts as proxy, including custom subscription tags
                stat.tag != AppConfig.TAG_BLOCKED -> when (stat.direction) {
                    AppConfig.UPLINK -> proxyUp += stat.value
                    AppConfig.DOWNLINK -> proxyDown += stat.value
                }
            }
        }

        sessionUp += proxyUp + directUp
        sessionDown += proxyDown + directDown

        val upNow = ((proxyUp + directUp) / elapsed).toFloat()
        val downNow = ((proxyDown + directDown) / elapsed).toFloat()
        upHistory.addLast(upNow)
        downHistory.addLast(downNow)
        while (upHistory.size > HISTORY) upHistory.removeFirst()
        while (downHistory.size > HISTORY) downHistory.removeFirst()

        _state.value = Snapshot(
            proxyUp = proxyUp,
            proxyDown = proxyDown,
            directUp = directUp,
            directDown = directDown,
            proxyUpSpeed = proxyUp / elapsed,
            proxyDownSpeed = proxyDown / elapsed,
            directUpSpeed = directUp / elapsed,
            directDownSpeed = directDown / elapsed,
            sessionUp = sessionUp,
            sessionDown = sessionDown,
            connectedSince = connectedSince,
            upSamples = upHistory.toList(),
            downSamples = downHistory.toList(),
        )

        broadcast(
            TrafficTick(
                upSpeed = (proxyUp + directUp) / elapsed,
                downSpeed = (proxyDown + directDown) / elapsed,
                sessionUp = sessionUp,
                sessionDown = sessionDown,
                connectedSince = connectedSince,
            )
        )
    }
}
