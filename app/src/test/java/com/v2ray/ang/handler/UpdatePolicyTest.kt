package com.v2ray.ang.handler

import com.v2ray.ang.dto.entities.SubscriptionItem
import org.junit.Assert.*
import org.junit.Test

class UpdatePolicyTest {
    @Test fun subscriptionIdentityIgnoresLabelsButKeepsTokens() {
        assertTrue(sameSubscriptionUrl(" https://test/sub#first ", "https://test/sub#second"))
        assertTrue(sameSubscriptionUrl("https://test/sub", "https://test/sub"))
        assertFalse(sameSubscriptionUrl("https://test/sub?t=A", "https://test/sub?t=a"))
        assertFalse(sameSubscriptionUrl("https://test/a", "https://test/b"))
        assertFalse(sameSubscriptionUrl("", ""))
    }
    @Test fun sortPreservesTiesAndKeepsUnknownValuesLast() {
        val values = linkedMapOf("a" to -1L, "b" to 10L, "c" to 10L, "d" to 2L, "e" to null)
        assertEquals(listOf("d", "b", "c", "a", "e"), orderByDelay(values.keys.toList()) { values[it] })
        assertTrue(orderByDelay(emptyList()) { error("empty list") }.isEmpty())
    }

    @Test fun editingAfterRefreshKeepsLatestTimestamp() {
        val current = request.copy(lastUpdated = 90)
        val edited = request.copy(remarks = "edited")
        assertEquals(edited.copy(lastUpdated = 90), mergeSubscriptionEdit(request, current, edited))
    }

    @Test fun staleEditorDoesNotOverrideNewSettings() {
        assertNull(mergeSubscriptionEdit(request, request.copy(autoUpdate = !request.autoUpdate), request))
    }

    @Test fun changingSourceResetsLastRefresh() {
        val changed = request.copy(url = "https://other.invalid")
        assertEquals(-1L, mergeSubscriptionEdit(request, request, changed)?.lastUpdated)
    }

    private val request = SubscriptionItem(url = "https://example.invalid", lastUpdated = 42)

    @Test fun missingSubscriptionCannotBeRecreatedByAnOldResponse() {
        assertEquals(0, commitIfCurrent(null, request, { error("stale write") }) { fail() })
    }

    @Test fun changedSubscriptionCannotBeOverwrittenByAnOldResponse() {
        for (newer in listOf(request.copy(url = "changed"), request.copy(enabled = false),
            request.copy(lastUpdated = 43), request.copy(autoUpdate = !request.autoUpdate))) {
            assertEquals(0, commitIfCurrent(newer, request, { error("stale write") }) { fail() })
        }
    }

    @Test fun emptyResponseCannotAdvanceTimestamp() {
        assertEquals(0, commitIfCurrent(request, request, { 0 }) { fail() })
    }

    @Test fun storageErrorCannotAdvanceTimestamp() {
        assertThrows(IllegalStateException::class.java) {
            commitIfCurrent(request, request, { error("failed") }) { fail() }
        }
    }

    @Test fun successfulSaveUpdatesTimestampOnlyAfterProfiles() {
        var saved = false
        var updated: SubscriptionItem? = null
        assertEquals(2, commitIfCurrent(request.copy(), request, { saved = true; 2 }) {
            assertTrue(saved)
            updated = it
        })
        assertTrue(checkNotNull(updated).lastUpdated > request.lastUpdated)
        assertEquals(request, updated?.copy(lastUpdated = 42))
    }

    @Test fun bulkRemovalRespectsSelectionAndGroupMembership() {
        assertEquals(setOf("old"), removableProfiles(listOf("old","active","foreign"),
            listOf("old","active","other"), "active"))
        assertTrue(removableProfiles(emptyList(), listOf("active"), null).isEmpty())
    }
}
