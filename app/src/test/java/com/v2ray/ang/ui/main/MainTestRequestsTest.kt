package com.v2ray.ang.ui.main

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MainTestRequestsTest {
    @Test fun modeDefaultsToManualAndRestoresExplicitSelections() {
        assertEquals(ConnectionMode.MANUAL, ConnectionMode.restore(null, false))
        assertEquals(ConnectionMode.QUICK, ConnectionMode.restore(null, true))
        assertEquals(ConnectionMode.MANUAL, ConnectionMode.restore("unknown", true))
        ConnectionMode.entries.forEach { assertEquals(it, ConnectionMode.restore(it.key, true)) }
    }

    @Test fun optimalWaitsForTheLastResponseEvenAfterAnExcellentPing() {
        val scan = MainTestRequests().beginBulk("all", autoConnect = true, optimal = true)
        scan.expected = setOf("first", "failed", "last")
        scan.record(com.v2ray.ang.dto.RealPingResult("first", 75))
        assertFalse(scan.readyForQuickConnect)
        scan.record(com.v2ray.ang.dto.RealPingResult("failed", -1))
        assertFalse(scan.complete)
        scan.record(com.v2ray.ang.dto.RealPingResult("last", 21))
        assertTrue(scan.complete)
        assertEquals("last", scan.fastest?.guid)
        assertEquals("first", scan.runnerUp?.guid)
    }

    @Test fun quickConnectKeepsTheNextBestDistinctServerAndIgnoresOtherGroups() {
        val scan = MainTestRequests().beginBulk("all", autoConnect = true)
        scan.expected = setOf("a", "b", "c", "d")
        fun ping(id: String, ms: Long) = scan.record(com.v2ray.ang.dto.RealPingResult(id, ms))
        ping("other", 1)
        ping("a", -1)
        ping("b", 240)
        ping("c", 200)
        ping("c", 30)
        assertFalse(scan.readyForQuickConnect)
        assertEquals(3, scan.resultsReceived)
        ping("d", 199)
        assertTrue(scan.readyForQuickConnect)
        assertEquals("d", scan.fastest?.guid)
        assertEquals("c", scan.runnerUp?.guid)
        assertTrue(scan.complete)
    }

    @Test fun manualSortingNeverShortCircuits() {
        val scan = MainTestRequests().beginBulk("a", sortAfter = true)
        scan.record(com.v2ray.ang.dto.RealPingResult("a", 20))
        assertFalse(scan.readyForQuickConnect)
    }

    @Test fun sortingUsesOnlyTheCompletedRequestAndItsOriginalGroup() {
        val requests = MainTestRequests()
        val stale = requests.beginBulk("old", sortAfter = true)
        requests.cancelBulk()
        val scan = requests.beginBulk("selected", sortAfter = true)
        scan.expected = setOf("a", "b")
        scan.record(com.v2ray.ang.dto.RealPingResult("b", 42))
        assertFalse(scan.complete)
        assertNull(requests.completeBulk(stale.id))
        scan.record(com.v2ray.ang.dto.RealPingResult("a", -1))
        val done = requireNotNull(requests.completeBulk(scan.id))
        assertTrue(done.complete && done.sortAfter && !done.autoConnect)
        assertEquals("selected", done.groupId)
        assertNull(requests.completeBulk(scan.id))
        assertFalse(requests.beginBulk("next").sortAfter)
    }

    @Test fun notificationCancellationDiscardsFallbackAndIgnoresLateResults() {
        val requests = MainTestRequests()
        val second = requests.beginBulk("all", true)
        second.fallback = com.v2ray.ang.dto.RealPingResult("old", 55)
        assertFalse(requests.cancelIfCurrent("stale"))
        assertTrue(requests.cancelIfCurrent(second.id))
        assertNull(requests.completeBulk(second.id))
        assertFalse(requests.isTesting)
    }
    @Test fun missingOrRepeatedResultsCannotCompleteAScan() {
        val scan = MainTestRequests().beginBulk("all", true)
        scan.expected = setOf("a", "b")
        assertFalse(scan.complete)
        repeat(2) { scan.record(com.v2ray.ang.dto.RealPingResult("a", 20)) }
        assertFalse(scan.complete)
        scan.record(com.v2ray.ang.dto.RealPingResult("b", -1))
        assertTrue(scan.complete)
    }
    @Test
    fun automaticSelectionUsesOnlyValidResultsFromThisRun() {
        val requests = MainTestRequests()
        val run = requests.beginBulk("all", autoConnect = true)
        fun ping(id: String, ms: Long) = run.record(com.v2ray.ang.dto.RealPingResult(id, ms))
        ping("failed", -1)
        ping("unknown", 0)
        assertNull(run.fastest)
        assertEquals(2, run.resultsReceived)
        ping("slow", 250)
        ping("fast", 32)
        ping("other", 80)
        assertEquals("fast", requests.completeBulk(run.id)?.fastest?.guid)
        assertNull(requests.beginBulk("all", autoConnect = true).fastest)
        assertFalse(requests.beginBulk("all").autoConnect)
    }

    @Test
    fun onlyTheLatestCurrentRequestCanFinishOnce() {
        val requests = MainTestRequests()
        assertFalse(requests.isTesting)
        assertFalse(requests.completeCurrent(""))
        val first = requests.beginCurrent()
        val second = requests.beginCurrent()
        assertNotEquals(first, second)
        assertFalse(requests.completeCurrent(first))
        assertTrue(requests.isTesting)
        assertTrue(requests.completeCurrent(second))
        assertFalse(requests.completeCurrent(second))
        assertFalse(requests.isTesting)
    }

    @Test
    fun stopAndRestartInvalidateThePreviousConnectionRequest() {
        val requests = MainTestRequests()
        val stopped = requests.beginCurrent()
        requests.invalidateCurrent()
        assertFalse(requests.completeCurrent(stopped))
        val restarted = requests.beginCurrent()
        assertFalse(requests.completeCurrent(stopped))
        assertTrue(requests.completeCurrent(restarted))
    }

    @Test
    fun bulkCancellationAndReplacementRejectLateCompletionEvenInTheSameGroup() {
        val requests = MainTestRequests()
        val cancelled = requests.beginBulk("group")
        requests.cancelBulk()
        assertNull(requests.completeBulk(cancelled.id))
        val replaced = requests.beginBulk("group")
        val current = requests.beginBulk("group")
        assertNull(requests.completeBulk(replaced.id))
        assertEquals(current, requests.bulk)
        assertEquals(current, requests.completeBulk(current.id))
        assertNull(requests.completeBulk(current.id))
        assertFalse(requests.isTesting)
    }

    @Test
    fun currentResultDoesNotFinishAnIndependentBulkTest() {
        val requests = MainTestRequests()
        val bulk = requests.beginBulk("") // All servers is a valid group ID.
        val current = requests.beginCurrent()
        assertTrue(requests.completeCurrent(current))
        assertTrue(requests.isTesting)
        assertEquals(bulk, requests.completeBulk(bulk.id))
        assertFalse(requests.isTesting)
    }
}
