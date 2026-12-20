package com.v2ray.ang.handler

import kotlin.io.encoding.Base64

internal fun cleanSubscriptionTitle(value: String?): String? = value
    ?.replace(Regex("[\\p{Cc}\\u202A-\\u202E\\u2066-\\u2069]+"), " ")
    ?.trim()?.take(100)?.trimEnd { it.isHighSurrogate() }
    ?.takeIf { it.isNotBlank() && '\uFFFD' !in it }

private fun decodeTitle(value: String?): String? {
    val title = value?.trim()?.takeIf { it.length <= 2048 } ?: return null
    if (!title.startsWith("base64:", ignoreCase = true)) return cleanSubscriptionTitle(title)
    val encoded = title.substringAfter(':').trim().replace('-', '+').replace('_', '/')
    return try {
        cleanSubscriptionTitle(Base64.decode(encoded).decodeToString())
    } catch (_: IllegalArgumentException) {
        null
    }
}

internal fun subscriptionTitle(header: String?, body: String, disposition: String?): String? {
    decodeTitle(header)?.let { return it }
    body.take(4096).lineSequence().take(12).forEach { line ->
        val text = line.trim().removePrefix("\uFEFF")
        if (text.startsWith("#profile-title:", ignoreCase = true))
            decodeTitle(text.substringAfter(':'))?.let { return it }
    }
    val name = disposition?.let {
        Regex("(?i)(?:^|;)\\s*filename\\s*=\\s*\"?([^\";]+)").find(it)?.groupValues?.get(1)
    } ?: return null
    return cleanSubscriptionTitle(name.substringAfterLast('/').substringAfterLast('\\')
        .replace(Regex("(?i)\\.(txt|conf|yaml|yml|json)$"), ""))
}
