package com.v2ray.ang.ui.main

import com.v2ray.ang.R

// Native errors can contain private server URLs. Only show localized categories.
internal fun startErrorResource(detail: String): Int {
    val message = detail.lowercase()
    return when {
        message == "vpn_permission" -> R.string.net_vpn_permission
        message == "vpn_apps" -> R.string.net_vpn_apps
        message == "vpn_interface" -> R.string.net_vpn_interface
        message == "vpn_setup" -> R.string.net_vpn_setup
        "address already in use" in message || "eaddrinuse" in message -> R.string.net_port_busy
        "geoip" in message || "geosite" in message -> R.string.net_geo_error
        "config" in message || "no server selected" in message -> R.string.net_config_error
        else -> R.string.net_core_error
    }
}
