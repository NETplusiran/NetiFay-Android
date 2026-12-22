package com.v2ray.ang.ui.checkupdate

import org.junit.Assert.*
import org.junit.Test

class DownloadProgressTest {
    @Test fun pruningRetainsOnlyThePendingDownload() {
        assertTrue(keepTransferFile("a.apk.partial.apk", "a.apk", true))
        assertTrue(keepTransferFile("a.apk", "a.apk", true))
        assertTrue(keepTransferFile("old.apk.partial.apk", null, true))
        assertFalse(keepTransferFile("other.apk.partial.apk", "a.apk", true))
        assertFalse(keepTransferFile("old.apk.partial.apk", null, false))
    }
    @Test fun onlyAppendContiguousRanges() {
        assertEquals(120L, resumeTotal("bytes 50-119/120", 50))
        assertNull(resumeTotal("bytes 51-119/120", 50))
        assertNull(resumeTotal("bytes 50-118/120", 50))
        assertNull(resumeTotal("bytes 50-119/*", 50))
        assertNull(resumeTotal(null, 50))
        assertNull(resumeTotal("bytes 0-119/120", 0))
    }
}
