package com.v2ray.ang.service

import android.content.Context
import android.os.ParcelFileDescriptor
import com.v2ray.ang.AppConfig
import com.v2ray.ang.contracts.Tun2SocksControl
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.util.LogUtil
import java.io.File
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * Manages the tun2socks process that handles VPN traffic
 */
class TProxyService(
    private val context: Context,
    private val vpnInterface: ParcelFileDescriptor,
    private val isRunningProvider: () -> Boolean,
    private val onTunnelLost: (TProxyService) -> Unit
) : Tun2SocksControl {
    private val lifetime = kotlinx.coroutines.SupervisorJob()
    private val scope = kotlinx.coroutines.CoroutineScope(lifetime + kotlinx.coroutines.Dispatchers.IO)

    companion object {
        @JvmStatic
        @Suppress("FunctionName")
        private external fun TProxyStartService(configPath: String, fd: Int): Boolean

        @JvmStatic
        @Suppress("FunctionName")
        private external fun TProxyStopService(): Boolean

        @JvmStatic
        @Suppress("FunctionName")
        private external fun TProxyIsRunning(): Boolean

        @JvmStatic
        @Suppress("FunctionName")
        private external fun TProxyGetStats(): LongArray?

        init {
            System.loadLibrary("hev-socks5-tunnel")
        }
    }

    /**
     * Starts the tun2socks process with the appropriate parameters.
     */
    override fun startTun2Socks() {
//        LogUtil.i(AppConfig.TAG, "Starting HevSocks5Tunnel via JNI")

        val configContent = buildConfig()
        val configFile = File(context.filesDir, "hev-socks5-tunnel.yaml").apply {
            writeText(configContent)
        }
//        LogUtil.i(AppConfig.TAG, "Config file created: ${configFile.absolutePath}")

        try {
//            LogUtil.i(AppConfig.TAG, "TProxyStartService...")
            check(TProxyStartService(configFile.absolutePath, vpnInterface.fd)) { "HEV startup failed" }
            scope.launch {
                var misses = 0
                val progress = TunnelProgress()
                var warned = false
                while (isActive && isRunningProvider()) {
                    kotlinx.coroutines.delay(10000L)
                    val alive = try {
                        synchronized(this@TProxyService) {
                            if (!isActive || !isRunningProvider()) return@launch
                            val running = TProxyIsRunning()
                            if (running) {
                                val stalled = runCatching { TProxyGetStats()?.let(progress::stalled) }.getOrNull() == true
                                if (stalled && !warned) {
                                    com.v2ray.ang.helper.MessageHelper.sendMsg2UI(context, AppConfig.MSG_TUNNEL_STALLED, "")
                                }
                                warned = stalled
                            }
                            running
                        }
                    } catch (e: UnsatisfiedLinkError) {
                        LogUtil.e(AppConfig.TAG, "VPN HEV health check unavailable", e)
                        false
                    } catch (e: Exception) {
                        LogUtil.e(AppConfig.TAG, "VPN HEV health check failed", e)
                        false
                    }
                    misses = if (alive) 0 else misses + 1
                    if (misses >= 2) {
                        withContext(kotlinx.coroutines.Dispatchers.Main) { onTunnelLost(this@TProxyService) }
                        return@launch
                    }
                }
            }
        } catch (e: LinkageError) {
            throw IllegalStateException("HEV start unavailable", e)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "VPN HEV setup failed", e)
            throw e
        }
    }

    private fun buildConfig(): String {
        val socksPort = SettingsManager.getSocksPort()
        val socksUsername = SettingsManager.getSocksUsername()
        val socksPassword = SettingsManager.getSocksPassword()
        val vpnConfig = SettingsManager.getCurrentVpnInterfaceAddressConfig()
        val escapedSocksUsername = socksUsername?.replace("'", "''")
        val escapedSocksPassword = socksPassword?.replace("'", "''")
        return buildString {
            appendLine("tunnel:")
            appendLine("  mtu: ${SettingsManager.getVpnMtu()}")
            appendLine("  ipv4: ${vpnConfig.ipv4Client}")

            if (MmkvManager.decodeSettingsBool(AppConfig.PREF_IPV6_ENABLED)) {
                appendLine("  ipv6: '${vpnConfig.ipv6Client}'")
            }

            appendLine("socks5:")
            appendLine("  port: ${socksPort}")
            appendLine("  address: ${AppConfig.LOOPBACK}")
            appendLine("  udp: 'udp'")
            if (escapedSocksUsername != null && escapedSocksPassword != null) {
                appendLine("  username: '${escapedSocksUsername}'")
                appendLine("  password: '${escapedSocksPassword}'")
            }

            // Read-write timeout settings
            val timeoutSetting = MmkvManager.decodeSettingsString(AppConfig.PREF_HEV_TUNNEL_RW_TIMEOUT) ?: AppConfig.HEVTUN_RW_TIMEOUT
            val parts = timeoutSetting.split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            val tcpTimeout = parts.getOrNull(0)?.toIntOrNull() ?: 300
            val udpTimeout = parts.getOrNull(1)?.toIntOrNull() ?: 60

            appendLine("misc:")
            appendLine("  tcp-read-write-timeout: ${tcpTimeout * 1000}")
            appendLine("  udp-read-write-timeout: ${udpTimeout * 1000}")
            appendLine("  log-level: ${MmkvManager.decodeSettingsString(AppConfig.PREF_HEV_TUNNEL_LOGLEVEL, AppConfig.DEFAULT_HEV_TUNNEL_LOGLEVEL)}")
        }
    }

    /**
     * Stops the tun2socks process
     */
    @Synchronized
    override fun stopTun2Socks() {
        lifetime.cancel()
        try {
            LogUtil.i(AppConfig.TAG, "TProxyStopService...")
            TProxyStopService()
        } catch (e: LinkageError) {
            LogUtil.e(AppConfig.TAG, "VPN HEV stop unavailable", e)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to stop hev-socks5-tunnel", e)
        }
    }
}
