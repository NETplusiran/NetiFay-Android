package com.v2ray.ang.ui.checkupdate

data class DownloadProgress(val bytes: Long = 0, val total: Long = -1, val verifying: Boolean = false) {
    val percent: Int? get() = if (total > 0) (bytes * 100 / total).toInt().coerceIn(0, 100) else null
}

internal class InvalidUpdate : Exception("APK verification failed")
