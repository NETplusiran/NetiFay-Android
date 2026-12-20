package com.v2ray.ang.service

import org.junit.Assert.*
import org.junit.Test

class VpnAppScopeTest {
    @Test fun noSelectionDoesNotAllowEverything() {
        assertFalse(configureAppScope(emptySet(), "self", false) { _, _ -> error("unexpected") })
    }

    @Test fun missingAppsAndSelfAloneCannotStart() {
        assertFalse(configureAppScope(setOf("self", "removed"), "self", false) { name, bypass ->
            assertFalse(bypass)
            assertEquals("removed", name)
            false
        })
    }

    @Test fun remainingInstalledPackageIsAllowed() {
        val installed = mutableListOf<String>()
        assertTrue(configureAppScope(setOf("self", "gone", "active"), "self", false) { name, bypass ->
            assertFalse(bypass)
            name == "active" && installed.add(name)
        })
        assertEquals(listOf("active"), installed)
    }

    @Test fun bypassExcludesSelfOnceAndToleratesMissingPackages() {
        val exclusions = mutableListOf<String>()
        assertTrue(configureAppScope(setOf("self", "gone"), "self", true) { name, bypass ->
            assertTrue(bypass)
            exclusions.add(name)
            name == "self"
        })
        assertEquals(listOf("self", "gone"), exclusions)
    }

    @Test fun cannotExcludeSelf() {
        assertFalse(configureAppScope(emptySet(), "self", true) { _, _ -> false })
    }
}
