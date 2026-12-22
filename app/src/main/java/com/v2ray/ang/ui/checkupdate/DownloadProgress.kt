package com.v2ray.ang.ui.checkupdate

data class DownloadProgress(val bytes: Long = 0, val total: Long = -1, val verifying: Boolean = false) {
    val percent: Int? get() = if (total > 0) (bytes * 100 / total).toInt().coerceIn(0, 100) else null
}

internal fun keepTransferFile(name: String, pendingName: String?, hasPendingVersion: Boolean): Boolean {
    if (pendingName == null) return hasPendingVersion && name.endsWith(".partial.apk")
    return name == pendingName || name == "$pendingName.partial.apk"
}

internal fun resumeTotal(header: String?, offset: Long): Long? {
    val total = header?.substringAfterLast('/')?.toLongOrNull() ?: return null
    if (offset <= 0L || total <= offset) return null
    return total.takeIf { header == "bytes $offset-${total - 1}/$total" }
}

internal class InvalidUpdate : Exception("APK verification failed")
