package com.v2ray.ang.ui

import org.junit.Assert.*
import org.junit.Test

class AppSelectionTest {
    @Test fun failedOrInterruptedImportRestoresOriginalValues() {
        for (throws in listOf(false, true)) {
            var stored = "before"
            val result = com.v2ray.ang.handler.applyVerifiedScope("before", "after", { value ->
                stored = value
                if (throws && value == "after") error("failed write")
                value == "before"
            }) { fail("unexpected rollback failure") }
            assertFalse(result)
            assertEquals("before", stored)
        }
    }

    @Test fun importSuccessAndRollbackFailureAreDistinct() {
        var warning = false
        assertTrue(com.v2ray.ang.handler.applyVerifiedScope(1, 2, { true }) { warning = true })
        assertFalse(warning)
        assertFalse(com.v2ray.ang.handler.applyVerifiedScope(1, 2, { false }) { warning = true })
        assertTrue(warning)
    }
    private val apps = setOf("com.example.app", "com.example.app.pro")

    @Test fun roundTripsBothModesWithoutPrefixMatches() {
        for (mode in listOf(true, false)) {
            assertEquals(mode to setOf("com.example.app.pro"),
                AppSelection.imported("$mode\r\ncom.example.app.pro", apps))
        }
        assertEquals(setOf("com.example.app.pro"),
            AppSelection.fromProxyList(apps, "com.example.app.pro", false, false))
    }

    @Test fun plainListsKeepTheirOriginalMeaning() {
        assertEquals(false to setOf("com.example.app"), AppSelection.imported("com.example.app", apps))
        assertEquals(true to setOf("com.example.app.pro"), AppSelection.imported("com.example.app", apps, true))
        assertNull(AppSelection.imported("com.example.other", apps, true))
    }

    @Test fun invalidInputNeverBecomesAnEmptyAllowList() {
        for (input in listOf("", "garbage", "true\ncom.example.app\nmissing.app", "false", "true\nunknown.app", "false\ncom.example.app\nbad value")) {
            assertNull(AppSelection.imported(input, apps))
        }
        assertEquals(true to emptySet<String>(), AppSelection.imported("true", apps))
    }
}
