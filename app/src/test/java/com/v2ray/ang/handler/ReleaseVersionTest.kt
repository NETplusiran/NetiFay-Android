package com.v2ray.ang.handler

import org.junit.Assert.*
import org.junit.Test

class ReleaseVersionTest {
    @Test fun comparesNumbers() {
        assertTrue(compareReleaseVersions("1.10.0", "1.9.9") > 0)
        assertEquals(0, compareReleaseVersions("1.0", "1.0.0"))
        assertTrue(compareReleaseVersions("1.9.9", "2.0") < 0)
    }

    @Test fun stableFollowsPreview() {
        assertTrue(compareReleaseVersions("2.0.0", "2.0.0-rc.2") > 0)
        assertTrue(compareReleaseVersions("2.0.0-rc.10", "2.0.0-rc.2") > 0)
        assertTrue(compareReleaseVersions("2.0.0-beta", "2.0.0") < 0)
    }
}
