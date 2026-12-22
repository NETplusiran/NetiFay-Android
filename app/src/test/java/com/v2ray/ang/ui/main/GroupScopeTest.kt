package com.v2ray.ang.ui.main

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.LocateTarget
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.ServersCache
import com.v2ray.ang.enums.EConfigType
import org.junit.Assert.*
import org.junit.Test

class GroupScopeTest {
    @Test fun optOutKeepsCachedServersWithoutContactingProvider() = kotlinx.coroutines.runBlocking {
        val disabled = sub("b").apply { subscription.autoUpdate = false }
        val targets = autoPingTargets(listOf(disabled), { error("unexpected refresh") }, { listOf("cached") })
        assertEquals(AutoPingTargets(listOf("cached")), targets)
    }

    private fun sub(id: String) = com.v2ray.ang.dto.entities.SubscriptionCache(
        id, com.v2ray.ang.dto.entities.SubscriptionItem(url = "https://example.invalid/$id")
    )

    @Test fun firstPassIncludesManualAndEverySubscriptionWithoutRefresh() = kotlinx.coroutines.runBlocking {
        val ids = listOf("manual", "a1", "b1")
        val targets = autoPingTargets(listOf(sub("a"), sub("b")), { error("early refresh") },
            { assertEquals(ALL_GROUP, it); ids })
        assertEquals(AutoPingTargets(ids, canRefresh = true), targets)
    }

    @Test fun refreshOnlyOnceWhenNoReplyOrBestAbove500() {
        val requests = MainTestRequests()
        val first = requests.beginBulk("sub", autoConnect = true)
        first.canRefresh = true
        assertTrue(first.needsRefresh)
        first.record(com.v2ray.ang.dto.RealPingResult("slow", 501))
        assertTrue(first.needsRefresh)
        first.record(com.v2ray.ang.dto.RealPingResult("ok", 500))
        assertFalse(first.needsRefresh)
        val retry = requests.beginBulk("sub", autoConnect = true)
        assertFalse(retry.needsRefresh)
        assertNull(retry.fastest)
    }

    @Test fun retryUpdatesAllSubscriptionsAndKeepsManualAndCachedServers() = kotlinx.coroutines.runBlocking {
        val updated = mutableListOf<String>()
        val targets = autoPingTargets(listOf(sub("a"), sub("b"), sub(ALL_GROUP)),
            { updated.add(it.guid); it.guid == "a" },
            { assertEquals(ALL_GROUP, it); assertEquals(listOf("a", "b"), updated)
                listOf("manual", "fresh-a", "saved-b") }, retry = true)
        assertEquals(AutoPingTargets(listOf("manual", "fresh-a", "saved-b"), true), targets)
    }

    @Test fun manualOnlyDoesNotRefreshAndFailedUpdatesRetainSavedProfiles() = kotlinx.coroutines.runBlocking {
        val manual = autoPingTargets(emptyList(), { error("refresh") }, { listOf("manual") })
        assertFalse(manual.canRefresh)
        val failed = autoPingTargets(listOf(sub("a")), { false }, { listOf("saved") }, retry = true)
        assertEquals(AutoPingTargets(listOf("saved"), false), failed)
    }

    @Test fun deletionUsesTypedQueryEvenBeforeRowsRefresh() {
        val oldRows = listOf(server("eu1"), server("eu2"), server("us1"), server("us2"))
        val matches = filterProfiles(oldRows, "^eu")
        assertEquals(listOf("eu1", "eu2"), matches.map { it.guid })
        assertEquals(listOf("eu2"), duplicateGuids(matches, null))
        assertTrue(filterProfiles(oldRows, "missing").isEmpty())
        assertTrue(filterProfiles(oldRows, "[").isEmpty())
        assertSame(oldRows, filterProfiles(oldRows, "  "))
    }

    @Test fun matchingUsesAddressAndProtocol() {
        val row = server("entry")
        row.profile.server = "example.invalid"
        assertEquals(listOf(row), filterProfiles(listOf(row), "EXAMPLE"))
        assertEquals(listOf(row), filterProfiles(listOf(row), "vless"))
    }

    @Test fun cacheHitSkipsStorageIncludingEmptyResults() = kotlinx.coroutines.runBlocking {
        val empty = emptyList<String>()
        assertSame(empty, cachedGroup(false, { empty }) { error("unexpected load") })
        assertEquals("new", cachedGroup(true, { error("unexpected cache read") }) { "new" })
        assertEquals("loaded", cachedGroup(false, { null }) { "loaded" })
    }

    @Test fun pingUsesStorageIndexAndReservesEmptyForAll() {
        assertEquals(AppConfig.DEFAULT_SUBSCRIPTION_ID, testIndex(""))
        assertEquals("", testIndex(ALL_GROUP))
        assertEquals("a", testIndex("a"))
    }

    private fun server(id: String, group: String = "") = ServersCache(id,
        ProfileItem(configType = EConfigType.VLESS, subscriptionId = group, remarks = id))

    @Test fun nonSubscriptionKeysAreDistinct() {
        assertNotEquals("", ALL_GROUP)
        assertFalse(ALL_GROUP.isSubscriptionGroup())
        assertFalse("".isSubscriptionGroup())
        assertFalse(AppConfig.DEFAULT_SUBSCRIPTION_ID.isSubscriptionGroup())
        assertTrue("a".isSubscriptionGroup())
    }

    @Test fun sortingUsesOnlyIntendedIndexes() {
        val ids = listOf(AppConfig.DEFAULT_SUBSCRIPTION_ID, "a", "b")
        assertEquals(listOf(""), sortTargets("", ids))
        assertEquals(listOf("b"), sortTargets("b", ids))
        assertEquals(listOf("", "a", "b"), sortTargets(ALL_GROUP, ids))
    }

    @Test fun sameEndpointInDifferentSubscriptionsIsNotADuplicate() {
        assertTrue(duplicateGuids(listOf(server("1"), server("2", "a"), server("3", "b")), null).isEmpty())
    }

    @Test fun selectedCopyAlwaysWins() {
        val list = listOf(server("first"), server("active"), server("third"))
        assertEquals(listOf("first", "third"), duplicateGuids(list, "active"))
        assertEquals(listOf("active", "third"), duplicateGuids(list, null))
        assertTrue(duplicateGuids(emptyList(), null).isEmpty())
    }

    @Test fun invalidPatternFallsBackToLiteralSearch() {
        assertTrue(searchPattern("[eu").containsMatchIn("[EU]"))
        assertFalse(searchPattern("[eu").containsMatchIn("US"))
        assertTrue(searchPattern("^eu[0-9]").containsMatchIn("EU1"))
    }

    @Test fun locateUsesVisibleRowsAndGuidAfterReorder() {
        val groups = listOf("", "a")
        val rows = mapOf("" to listOf(server("1")), "a" to listOf(server("3","a"),server("2","a")))
        val target = LocateTarget("a","2")
        assertEquals(2, locateIndex(groups, groups, rows, LocateTarget("a", "")))
        assertEquals(1, locateIndex(groups, listOf("a"), rows, LocateTarget("a", "")))
        assertEquals(0, locateIndex(listOf("a"), listOf("a"), emptyMap(), LocateTarget("a", "")))
        assertNull(locateIndex(groups, emptyList(), rows, target))
        assertNull(locateIndex(groups, groups, rows, LocateTarget("a", "missing")))
        assertEquals(3, locateIndex(groups, listOf("a"), rows, target))
        assertEquals(4, locateIndex(groups, groups, rows, target))
    }
}
