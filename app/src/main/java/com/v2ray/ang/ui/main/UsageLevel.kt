package com.v2ray.ang.ui.main

internal enum class UsageLevel {
    Unknown, Available, Low, Finished;

    companion object {
        fun volume(bytes: Long?) = classify(bytes, 2L * 1024 * 1024 * 1024)
        fun time(seconds: Long) = classify(seconds, 5L * 24 * 60 * 60)

        private fun classify(value: Long?, limit: Long) = when {
            value == null -> Unknown
            value <= 0 -> Finished
            value < limit -> Low
            else -> Available
        }
    }
}
