package com.v2ray.ang.ui.main

import org.junit.Assert.assertEquals
import org.junit.Test

class UsageLevelTest {
    @Test fun labelsWakeAtWarningAndExpiry() {
        assertEquals(1L, UsageLevel.nextChangeSeconds(5L * 86400))
        assertEquals(1L, UsageLevel.nextChangeSeconds(61))
        assertEquals(4L, UsageLevel.nextChangeSeconds(4))
        assertEquals(60L, UsageLevel.nextChangeSeconds(120))
    }
    @Test fun volumeLimits() {
        val limit = 2L shl 30
        assertEquals(UsageLevel.Unknown, UsageLevel.volume(null))
        assertEquals(UsageLevel.Finished, UsageLevel.volume(0))
        assertEquals(UsageLevel.Low, UsageLevel.volume(limit - 1))
        assertEquals(UsageLevel.Available, UsageLevel.volume(limit))
    }

    @Test fun timeLimits() {
        assertEquals(UsageLevel.Finished, UsageLevel.time(-1))
        assertEquals(UsageLevel.Finished, UsageLevel.time(0))
        assertEquals(UsageLevel.Low, UsageLevel.time(431999))
        assertEquals(UsageLevel.Available, UsageLevel.time(432000))
    }
}
