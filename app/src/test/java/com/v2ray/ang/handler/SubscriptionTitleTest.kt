package com.v2ray.ang.handler

import org.junit.Assert.*
import org.junit.Test

class SubscriptionTitleTest {
    @Test fun panelNameTakesPriority() {
        assertEquals("NetiFay", subscriptionTitle("NetiFay", "#profile-title: other", "filename=test.txt"))
    }

    @Test fun encodedPersianTitle() {
        val name = "اشتراک تست"
        val encoded = java.util.Base64.getEncoder().encodeToString(name.toByteArray())
        assertEquals(name, subscriptionTitle("base64:$encoded", "", null))
    }

    @Test fun fallbackMetadata() {
        assertEquals("Plan", subscriptionTitle("base64:???", "#profile-title: Plan\n", null))
        assertEquals("My Plan", subscriptionTitle(null, "", "attachment; filename=\"My Plan.txt\""))
    }

    @Test fun noProfileNameInBody() {
        assertNull(subscriptionTitle(null, "vless://example#Berlin", null))
        assertNull(subscriptionTitle("base64:??", "", null))
        assertEquals("One Two", cleanSubscriptionTitle(" One\nTwo "))
    }
}
