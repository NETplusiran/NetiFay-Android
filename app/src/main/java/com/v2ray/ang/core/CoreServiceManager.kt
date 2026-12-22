package com.v2ray.ang.core

import android.app.Activity
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import androidx.core.content.ContextCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.contracts.IDialerService
import com.v2ray.ang.contracts.ServiceControl
import com.v2ray.ang.dto.ConnectionTestResult
import com.v2ray.ang.dto.OutboundTrafficStat
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.BrowserDialerMode
import com.v2ray.ang.service.StopGate
import com.v2ray.ang.extension.isNotNullEmpty
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.NotificationManager
import com.v2ray.ang.handler.TrafficMonitor
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.handler.SpeedtestManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.service.DialerNativeService
import com.v2ray.ang.service.DialerWebviewService
import com.v2ray.ang.service.NetworkMonitor
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.ProcessFinder
import java.lang.ref.SoftReference
import java.net.InetSocketAddress

object CoreServiceManager {

    private val coreController: CoreController = CoreNativeManager.newCoreController(CoreCallback())
    private val mMsgReceive = ReceiveMessageHandler()
    @Volatile private var activeGuid: String? = null
    private var currentConfig: ProfileItem? = null
    private var processFinder: XrayProcessFinder? = null
    private var browserDialer: IDialerService? = null
    @Volatile private var networkMonitor: NetworkMonitor? = null
    private val gate = StopGate()
    @Volatile private var connected = false
    @Volatile private var recovering = false

    internal fun reportReady(service: Service) {
        if (service !== getService() || gate.stopping || !isRunning()) return
        recovering = false
        connected = true
        MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_START_SUCCESS, "")
    }
    private val nativeLock = Any()
    private var receiverRegistered = false
    private var shutdownJob: kotlinx.coroutines.Job? = null

    fun deferStartIfStopping(service: Service): Boolean {
        if (!gate.stopping && !gate.stopUnconfirmed) return false
        gate.requestRestart(true)
        if (!gate.stopping) serviceControl?.get()?.stopService()
        if (service !== getService()) service.stopSelf()
        return true
    }
    private val connectionTestScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var isReloading = false

    /** Tun descriptor the core was started with, null in the proxy only and root run modes. */
    private var currentVpnInterface: ParcelFileDescriptor? = null

    var serviceControl: SoftReference<ServiceControl>? = null
        set(value) {
            if (value != null && (gate.stopping || gate.stopUnconfirmed)) return
            field = value
            if (value == null) return
            val service = value.get()?.getService()
            CoreNativeManager.initCoreEnv(service)
            if (service != null && processFinder == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                processFinder = XrayProcessFinder(service)
                coreController.registerProcessFinder(processFinder)
            }
        }

    /**
     * Checks if the V2Ray service is running.
     * @return True if the service is running, false otherwise.
     */
    fun isRunning() = coreController.isRunning

    // Quick settings and widgets run inside the daemon. A recovering session can still be stopped.
    fun hasSession() = recovering || gate.stopUnconfirmed || isReloading || isRunning()

    /**
     * Gets the name of the currently running server.
     * @return The name of the running server.
     */
    fun getRunningServerName() = currentConfig?.remarks.orEmpty()

    /**
     * Refer to the official documentation for [registerReceiver](https://developer.android.com/reference/androidx/core/content/ContextCompat#registerReceiver(android.content.Context,android.content.BroadcastReceiver,android.content.IntentFilter,int):
     * `registerReceiver(Context, BroadcastReceiver, IntentFilter, int)`.
     * Starts the V2Ray core service.
     */
    fun startCoreLoop(vpnInterface: ParcelFileDescriptor?): Boolean {
        if (gate.stopping || isReloading) return false
        if (isRunning()) {
            LogUtil.w(AppConfig.TAG, "StartCore-Manager: Core already running")
            return false
        }

        val service = getService()
        if (service == null) {
            LogUtil.e(AppConfig.TAG, "StartCore-Manager: Service is null")
            return false
        }

        try {
            doStartCoreLoop(service, vpnInterface)
            return true
        } catch (e: Exception) {
            val message = e.message?.takeUnless { it.isBlank() } ?: e.javaClass.simpleName
            LogUtil.e(AppConfig.TAG, "StartCore-Manager: $message", e)
            MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_START_FAILURE, message)
            NotificationManager.cancelNotification()
            return false
        }
    }

    @Throws(Exception::class)
    private fun doStartCoreLoop(service: Service, vpnInterface: ParcelFileDescriptor?) {
        if (vpnInterface == null) SettingsManager.refreshRuntimeSocksPort()
        val mFilter = IntentFilter(AppConfig.BROADCAST_ACTION_SERVICE)
        mFilter.addAction(Intent.ACTION_SCREEN_ON)
        mFilter.addAction(Intent.ACTION_SCREEN_OFF)
        mFilter.addAction(Intent.ACTION_USER_PRESENT)
        ContextCompat.registerReceiver(service, mMsgReceive, mFilter, Utils.receiverFlags())
        receiverRegistered = true

        currentVpnInterface = vpnInterface
        launchCore(service, vpnInterface)
        startNetworkMonitor(service)
    }

    @Throws(Exception::class)
    private fun launchCore(service: Service, vpnInterface: ParcelFileDescriptor?, isReload: Boolean = false) {
        val guid = MmkvManager.getSelectServer() ?: error("No server selected")
        val config = MmkvManager.decodeServerConfig(guid) ?: error("Failed to decode server config")

        LogUtil.i(AppConfig.TAG, "StartCore-Manager: Starting core loop for ${config.remarks}")
        val result = CoreConfigManager.getV2rayConfig(service, guid)
        if (!result.status) {
            error(result.errorMessage.ifBlank { "Failed to get V2Ray config" })
        }

        activeGuid = guid
        currentConfig = config
        var tunFd = vpnInterface?.fd ?: 0
        val dialerMode = BrowserDialerMode.from(config.browserDialerMode)
        val dialerAddr = if (dialerMode != null) {
            "127.0.0.1:${Utils.findRandomFreePort()}"
        } else {
            ""
        }
        if (SettingsManager.isUsingHevTun()) {
            tunFd = 0
        }

        NotificationManager.showNotification(currentConfig)
        if (dialerAddr.isNotNullEmpty()) {
            CoreNativeManager.reconcileBrowserDialer(dialerAddr)
        }
        check(!gate.stopping) { "Start cancelled during teardown" }
        coreController.startLoop(result.content, tunFd)

        if (!isRunning()) {
            error("Core failed to start")
        }

        if (browserDialer != null) {
            browserDialer!!.stop()
            browserDialer = null
        }
        when (dialerMode) {
            BrowserDialerMode.OKHTTP -> {
                browserDialer = DialerNativeService()
                browserDialer!!.start(service, dialerAddr)
            }

            BrowserDialerMode.WEBVIEW -> {
                browserDialer = DialerWebviewService {
                    if (service === getService() && !gate.stopping) {
                        MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_START_FAILURE, "vpn_setup")
                        serviceControl?.get()?.stopService()
                    }
                }
                browserDialer!!.start(service, dialerAddr)
            }

            else -> {}
        }

        if (!isReload && service !is com.v2ray.ang.service.CoreRootService) reportReady(service)
        TrafficMonitor.start(service)
        NotificationManager.startSpeedNotification()
        LogUtil.i(AppConfig.TAG, "StartCore-Manager: Core started successfully")
    }

    /** Keep ownership until the native stop returns. A restart is a continuation, not a timer. */
    fun stopCoreLoop(
        owner: ServiceControl,
        beforeStop: suspend () -> Unit = {},
        afterStop: () -> Unit = {}
    ) {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                stopCoreLoop(owner, beforeStop, afterStop)
            }
            return
        }
        if (serviceControl?.get() !== owner || !gate.begin()) return
        connected = false
        recovering = false
        val service = owner.getService()
        val mode = service.javaClass.simpleName
        connectionTestScope.coroutineContext.cancelChildren()
        val oldMonitor = networkMonitor
        networkMonitor = null
        oldMonitor?.unregister()
        currentVpnInterface = null
        val shutdown = SupervisorJob()
        shutdownJob = shutdown
        CoroutineScope(shutdown + Dispatchers.IO).launch {
            var stopped = false
            try {
                runCatching { beforeStop() }.onFailure {
                    LogUtil.e(AppConfig.TAG, "$mode teardown: routing cleanup failed", it)
                }
                for (attempt in 0..2) {
                    if (attempt > 0) kotlinx.coroutines.delay(250L * attempt)
                    stopped = runCatching {
                        synchronized(nativeLock) {
                            if (isRunning()) coreController.stopLoop()
                            !isRunning()
                        }
                    }.getOrDefault(false)
                    if (stopped) break
                }
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "$mode teardown: native stop failed", e)
            } finally {
                if (!stopped) stopped = runCatching { !isRunning() }.getOrDefault(false)
                if (stopped) runCatching { afterStop() }.onFailure {
                    LogUtil.e(AppConfig.TAG, "$mode teardown: resource release failed", it)
                }
                withContext(Dispatchers.Main.immediate) {
                    if (!stopped) {
                        // Keep the receiver and service alive so a failed native stop can be retried.
                        gate.finish(false)
                        shutdownJob = null
                        LogUtil.e(AppConfig.TAG, "$mode teardown: native stop unconfirmed, restart suppressed")
                        TrafficMonitor.stop()
                        MessageHelper.sendMsg2UI(service, AppConfig.MSG_STOP_UNCONFIRMED, "")
                        shutdown.complete()
                        return@withContext
                    }
                    runCatching { CoreNativeManager.reconcileBrowserDialer("") }
                    runCatching { browserDialer?.stop() }.onFailure {
                        LogUtil.e(AppConfig.TAG, "$mode teardown: dialer stop failed", it)
                    }
                    browserDialer = null
                    activeGuid = null
                    currentConfig = null
                    TrafficMonitor.stop()
                    NotificationManager.cancelNotification()
                    if (receiverRegistered) {
                        runCatching { service.unregisterReceiver(mMsgReceive) }
                        receiverRegistered = false
                    }
                    val restart = gate.finish(stopped)
                    serviceControl = null
                    shutdownJob = null
                    service.stopSelf()
                    MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_STOP_SUCCESS, "")
                    if (restart) LauncherManager.startService(service.applicationContext)
                }
                shutdown.complete()
            }
        }
    }


    /**
     * Subscribes to upstream network changes for whichever run mode is active.
     * All three services share this manager, so the tunnel recovers from a handover in proxy only
     * and root mode as well, not just behind the VPN interface.
     */
    private fun startNetworkMonitor(service: Service) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        if (networkMonitor != null) return

        val connectivity = service.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        lateinit var monitor: NetworkMonitor
        monitor = NetworkMonitor(
            connectivity = connectivity,
            onUnderlyingNetworksChanged = { networks ->
                if (monitor === networkMonitor && !gate.stopping) serviceControl?.get()?.setUnderlyingNetworks(networks)
            },
            onHandover = {
                synchronized(nativeLock) {
                    if (com.v2ray.ang.service.mayRecover(gate.stopping, monitor === networkMonitor,
                            isRunning(), recovering)) reloadCore(monitor) else true
                }
            }
        )
        networkMonitor = monitor
        monitor.register()
    }

    /**
     * Restarts the core in place after the upstream network changed: the service, the notification
     * and the VPN interface all stay up, so nothing of this is visible.
     *
     * The config is rebuilt on purpose, outbound server domains are resolved while building it and
     * an address resolved on a network that is gone can be unusable on the new one.
     *
     * @return True if the core is running again.
     */
    private fun reloadCore(monitor: NetworkMonitor): Boolean {
        val service = getService() ?: return true
        if (gate.stopping || monitor !== networkMonitor) return true
        return try {
            isReloading = true
            connectionTestScope.coroutineContext.cancelChildren()
            val healthy = !recovering && isRunning() && runCatching {
                coreController.measureDelay(SettingsManager.getDelayTestUrl()) > 0L
            }.getOrDefault(false)
            if (gate.stopping || monitor !== networkMonitor) return true
            if (!healthy || !isRunning()) {
                if (isRunning()) coreController.stopLoop()
                if (gate.stopping || monitor !== networkMonitor) return true
                check(!isRunning()) { "Stop unconfirmed" }
                launchCore(service, currentVpnInterface, isReload = true)
            }
            if (!gate.stopping && monitor === networkMonitor) {
                recovering = false
                MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_RUNNING, "")
            }
            true
        } catch (failure: Exception) {
            if (gate.stopping || monitor !== networkMonitor) return true
            LogUtil.e(AppConfig.TAG, "${service.javaClass.simpleName} handover $activeGuid reload failed", failure)
            if (!recovering) MessageHelper.sendMsg2UI(service, AppConfig.MSG_RECOVERING, "")
            recovering = true
            false
        } finally {
            isReloading = false
        }
    }

    /**
     * Queries and resets all outbound traffic counters in one core call.
     * Go side format: tag,direction,value;tag,direction,value;
     */
    fun queryAllOutboundTrafficStats(): List<OutboundTrafficStat> {
        // The stats manager is gone once the core stops, querying it then reaches into freed state.
        val payload = synchronized(nativeLock) {
            if (gate.stopping || isReloading || !isRunning()) return emptyList()
            coreController.queryAllOutboundTrafficStats()
        }

        val result = ArrayList<OutboundTrafficStat>()

        payload.split(';').forEach { entry ->
            if (entry.isBlank()) return@forEach

            val parts = entry.split(',', limit = 3)
            if (parts.size != 3) return@forEach

            val value = parts[2].toLongOrNull() ?: return@forEach

            result.add(
                OutboundTrafficStat(
                    tag = parts[0],
                    direction = parts[1],
                    value = value,
                )
            )
        }
//        LogUtil.d(AppConfig.TAG, "Queried outbound traffic stats: $result")
        return result
    }

    /**
     * Measures the connection delay for the current V2Ray configuration.
     * Tests with primary URL first, then falls back to alternative URL if needed.
     * Also fetches remote IP information if the delay test was successful.
     */
    private fun measureV2rayDelay(requestId: String) {
        val service = getService() ?: return
        if (!isRunning() || isReloading) {
            MessageHelper.sendMsg2UI(service, AppConfig.MSG_MEASURE_DELAY_CANCEL, "", requestId)
            return
        }

        connectionTestScope.coroutineContext.cancelChildren()
        connectionTestScope.launch {
            var time = -1L
            var errorStr = ""

            try {
                time = coreController.measureDelay(SettingsManager.getDelayTestUrl())
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to measure delay", e)
                errorStr = e.message?.substringAfter("\":").orEmpty()
            }
            if (time == -1L) {
                ensureActive()
                try {
                    time = coreController.measureDelay(SettingsManager.getDelayTestUrl(true))
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to measure delay", e)
                    errorStr = e.message?.substringAfter("\":").orEmpty()
                }
            }

            ensureActive()
            val endpoint = if (time > 0) SpeedtestManager.getRemoteIPInfo() else null
            val result = ConnectionTestResult(
                delayMillis = time,
                errorMessage = errorStr,
                country = endpoint?.country,
                ipAddress = endpoint?.ipAddress,
            )
            withContext(Dispatchers.Main.immediate) {
                if (isRunning()) {
                    MessageHelper.sendMsg2UI(service, AppConfig.MSG_MEASURE_DELAY_RESULT, result, requestId)
                } else {
                    MessageHelper.sendMsg2UI(service, AppConfig.MSG_MEASURE_DELAY_CANCEL, "", requestId)
                }
            }
        }.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                MessageHelper.sendMsg2UI(service, AppConfig.MSG_MEASURE_DELAY_CANCEL, "", requestId)
            }
        }
    }

    /**
     * Gets the current service instance.
     * @return The current service instance, or null if not available.
     */
    private fun getService(): Service? {
        return serviceControl?.get()?.getService()
    }

    /**
     * Core callback handler implementation for handling V2Ray core events.
     * Handles startup, shutdown, socket protection, and status emission.
     */
    private class CoreCallback : CoreCallbackHandler {
        /**
         * Called when V2Ray core starts up.
         * @return 0 for success, any other value for failure.
         */
        override fun startup(): Long {
            LogUtil.i(AppConfig.TAG, "StartCore-Manager: CoreCallback startup")
            return 0
        }

        /**
         * Called when V2Ray core shuts down.
         * @return 0 for success, any other value for failure.
         */
        override fun shutdown(): Long {
            LogUtil.i(AppConfig.TAG, "StartCore-Manager: CoreCallback shutdown")
            return 0
        }

        /**
         * Called when V2Ray core emits status information.
         * @param l Status code.
         * @param s Status message.
         * @return Always returns 0.
         */
        override fun onEmitStatus(l: Long, s: String?): Long {
            LogUtil.i(AppConfig.TAG, "StartCore-Manager: CoreCallback onEmitStatus $s")
            return 0
        }
    }

    /**
     * Process finder implementation for Xray core.
     * Uses ConnectivityManager to find the owning UID of a connection based on network parameters.
     */
    private class XrayProcessFinder(context: Context) : ProcessFinder {
        private val cm: ConnectivityManager? = context.getSystemService(ConnectivityManager::class.java)

        override fun findProcessByConnection(network: String, srcIP: String, srcPort: Long, destIP: String, destPort: Long): Long {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return -1L
            if (cm == null) return -1L
            val proto = when (network) {
                "tcp" -> OsConstants.IPPROTO_TCP
                "udp" -> OsConstants.IPPROTO_UDP
                else -> return -1L
            }

            if (destIP.isBlank() || destPort == 0L) {
                LogUtil.d(AppConfig.TAG, "ProcessFinder: Find $network connection from $srcIP:$srcPort to :$destPort, (no dest)")
                return -1L
            }

            return try {
                val uid = cm.getConnectionOwnerUid(
                    proto,
                    InetSocketAddress(srcIP, srcPort.toInt()),
                    InetSocketAddress(destIP, destPort.toInt())
                ).toLong()
                LogUtil.d(AppConfig.TAG, "ProcessFinder: Find $network connection from $srcIP:$srcPort to $destIP:$destPort, uid=$uid")
                //LogUtil.d(AppConfig.TAG, "ProcessFinder: Find $network connection from $srcIP:$srcPort to $destIP:$destPort, uid=$uid,${PackageUidResolver.uidToPackageName(uid.toString())}")

                uid
            } catch (_: Exception) {
                -1L
            }
        }
    }

    /**
     * Broadcast receiver for handling messages sent to the service.
     * Handles registration, service control, and screen events.
     */
    private class ReceiveMessageHandler : BroadcastReceiver() {
        /**
         * Handles received broadcast messages.
         * Processes service control messages and screen state changes.
         * @param ctx The context in which the receiver is running.
         * @param intent The intent being received.
         */
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val serviceControl = serviceControl?.get() ?: return
            when (intent?.getIntExtra("key", 0)) {
                AppConfig.MSG_QUERY_PROFILE -> {
                    if (isOrderedBroadcast && connected && !gate.stopping && (isReloading || isRunning()) &&
                        activeGuid != null && activeGuid == intent.getStringExtra("content")) {
                        resultCode = Activity.RESULT_OK
                    }
                }
                AppConfig.MSG_REGISTER_CLIENT -> {
                    if (gate.stopUnconfirmed) {
                        MessageHelper.sendMsg2UI(serviceControl.getService(), AppConfig.MSG_STOP_UNCONFIRMED, "")
                    } else if (recovering && !gate.stopping) {
                        MessageHelper.sendMsg2UI(serviceControl.getService(), AppConfig.MSG_RECOVERING, "")
                    } else if (connected && !gate.stopping && (isReloading || isRunning())) {
                        MessageHelper.sendMsg2UI(serviceControl.getService(), AppConfig.MSG_STATE_RUNNING, "")
                    } else {
                        MessageHelper.sendMsg2UI(serviceControl.getService(), AppConfig.MSG_STATE_NOT_RUNNING, "")
                    }
                }

                AppConfig.MSG_UNREGISTER_CLIENT -> {
                    // nothing to do
                }

                AppConfig.MSG_TRAFFIC_SUBSCRIBE -> TrafficMonitor.setUiSubscribed(true)

                AppConfig.MSG_TRAFFIC_UNSUBSCRIBE -> TrafficMonitor.setUiSubscribed(false)

                AppConfig.MSG_STATE_START -> {
                    // nothing to do
                }

                AppConfig.MSG_STATE_STOP -> {
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Stop service")
                    gate.requestRestart(false)
                    serviceControl.stopService()
                }

                AppConfig.MSG_STATE_RESTART -> {
                    val edited = intent.getStringExtra("content").orEmpty()
                    if (edited.isNotBlank() && edited != activeGuid) return
                    if (!gate.acceptsSettingsRestart()) {
                        if (isOrderedBroadcast) resultCode = Activity.RESULT_OK
                        return
                    }
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Restart service")
                    // The UI and daemon run in separate processes, so acknowledge the active
                    // daemon before stopping it instead of relying on possibly stale UI state.
                    if (isOrderedBroadcast) resultCode = Activity.RESULT_OK

                    gate.requestRestart(true)
                    serviceControl.stopService()
                }

                AppConfig.MSG_MEASURE_DELAY -> {
                    if (isOrderedBroadcast) resultCode = Activity.RESULT_OK
                    measureV2rayDelay(intent.getStringExtra("content").orEmpty())
                }
            }

            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Screen off")
                    NotificationManager.stopSpeedNotification()
                }

                Intent.ACTION_SCREEN_ON -> {
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Screen on")
                    NotificationManager.startSpeedNotification()
                }
            }
        }
    }
}
