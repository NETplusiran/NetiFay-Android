package com.v2ray.ang.handler

import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.dto.entities.SubscriptionUsage
import org.junit.Assert.*
import org.junit.Test

class SubscriptionUsageTest {
    @Test fun readsHeader() {
        assertEquals(SubscriptionUsage(100, 65, 2000000000L),
            SubscriptionUsage.parse("Upload=10; download = 25; total=100; expire=2000000000"))
    }

    @Test fun noGuessForMissingValues() {
        assertNull(SubscriptionUsage.parse(null))
        assertNull(SubscriptionUsage.parse("total=0; expire=0"))
        assertEquals(SubscriptionUsage(null, null, 123L), SubscriptionUsage.parse("expire=123"))
        assertEquals(SubscriptionUsage(50, null, null), SubscriptionUsage.parse("total=50; upload=bad"))
    }

    @Test fun overQuota() {
        assertEquals(0L, SubscriptionUsage.parse("upload=9223372036854775807;download=20;total=10")?.remaining)
    }

    @Test fun editPreservesOnlySameSubscription() {
        val original = SubscriptionItem(url = "a")
        val current = original.copy(usage = SubscriptionUsage(100, 10, null))
        assertEquals(current.usage, mergeSubscriptionEdit(original, current, original)?.usage)
        assertNull(mergeSubscriptionEdit(original, current, original.copy(url = "b"))!!.usage)
    }
}
