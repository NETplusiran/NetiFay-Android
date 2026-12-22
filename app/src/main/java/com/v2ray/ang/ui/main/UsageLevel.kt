package com.v2ray.ang.ui.main

internal enum class UsageLevel {
    Unknown, Available, Low, Finished;

    companion object {
        fun volume(bytes: Long?) = classify(bytes, 2L * 1024 * 1024 * 1024)
        fun nextChangeSeconds(remaining: Long): Long {
            val threshold = 5L * 86400
            val untilWarning = if (remaining >= threshold) remaining - threshold + 1 else remaining
            val untilLabel = if (remaining >= 3600) remaining % 60 + 1 else (remaining - 1) % 60 + 1
            return minOf(untilWarning, untilLabel).coerceIn(1, 60)
        }
        fun time(seconds: Long) = classify(seconds, 5L * 24 * 60 * 60)

        private fun classify(value: Long?, limit: Long) = when {
            value == null -> Unknown
            value <= 0 -> Finished
            value < limit -> Low
            else -> Available
        }
    }
}
