package com.v2ray.ang.dto.entities

data class SubscriptionItem(
    var remarks: String = "",
    var url: String = "",
    var enabled: Boolean = true,
    val addedTime: Long = System.currentTimeMillis(),
    var lastUpdated: Long = -1,
    var autoUpdate: Boolean = true,
    var updateInterval: Long = 1440, // in minutes, default to 24 hours
    var prevProfile: String? = null,
    var nextProfile: String? = null,
    var filter: String? = null,
    var allowInsecureUrl: Boolean = false,
    var userAgent: String? = null,
    var requestHeaders: String? = null,
    val usage: SubscriptionUsage? = null,
    var autoTitle: Boolean = false,
)

data class SubscriptionUsage(
    val total: Long?,
    val remaining: Long?,
    val expiresAt: Long?
) {
    companion object {
        fun parse(header: String?): SubscriptionUsage? {
            val fields = header.orEmpty().split(';', ',').mapNotNull { field ->
                val value = field.substringAfter('=', "").trim().toLongOrNull() ?: return@mapNotNull null
                if (value < 0) return@mapNotNull null
                field.substringBefore('=').trim().lowercase() to value
            }.toMap()
            val total = fields["total"]?.takeIf { it > 0 }
            val upload = fields["upload"]
            val download = fields["download"]
            val left = if (total != null && upload != null && download != null)
                ((total - upload).coerceAtLeast(0L) - download).coerceAtLeast(0L) else null
            val expiry = fields["expire"]?.takeIf { it in 1L..253402300799L }
            if (total == null && expiry == null) return null
            return SubscriptionUsage(total, left, expiry)
        }
    }
}

