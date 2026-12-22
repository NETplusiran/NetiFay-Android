package com.v2ray.ang.service

import org.junit.Assert.*
import org.junit.Test

class ServiceTransitionsTest {
    @Test fun zeroAndNegativeMeasurementsRequireAnotherProbe() {
        assertTrue(requiresConfirmation(0))
        assertTrue(requiresConfirmation(-1))
        assertFalse(requiresConfirmation(1))
    }
    @Test fun handoverStopsOnShutdownOrReplacement() {
        assertTrue(mayRecover(false, true, true, false))
        assertTrue(mayRecover(false, true, false, true))
        assertFalse(mayRecover(true, true, false, true))
        assertFalse(mayRecover(false, false, true, true))
        assertFalse(mayRecover(false, true, false, false))
        assertEquals(750L, recoveryDelay(0))
        assertEquals(60000L, recoveryDelay(100))
    }

    @Test fun delayedSettingsCannotReverseExplicitStop() {
        val gate = StopGate()
        assertTrue(gate.acceptsSettingsRestart())
        gate.begin()
        gate.requestRestart(false)
        assertFalse(gate.acceptsSettingsRestart())
        assertFalse(gate.finish(false))
        assertFalse(gate.acceptsSettingsRestart())
    }
    @Test fun tunnelIsNotUnhealthyJustBecauseItIsIdle() {
        val progress = TunnelProgress()
        repeat(5) { assertFalse(progress.stalled(longArrayOf(0, 0, 0, 0))) }
        for (i in 1L..2L) assertFalse(progress.stalled(longArrayOf(i, 100*i, 0, 0)))
        assertTrue(progress.stalled(longArrayOf(3, 300, 0, 0)))
        assertFalse(progress.stalled(longArrayOf(4, 400, 1, 200)))
    }
    @Test fun cleanupRequiresAWorkingControlAndConfirmedFailure() {
        assertTrue(confirmedFailures(mapOf("a" to -1L, "b" to 0L)).isEmpty())
        assertEquals(listOf("b"), confirmedFailures(mapOf("a" to 38L, "b" to -1L, "c" to 0L)))
    }

    @Test fun failedTeardownMustBeRetriedBeforeNextStart() {
        val gate = StopGate()
        assertTrue(gate.begin())
        assertFalse(gate.finish(false))
        assertTrue(gate.stopUnconfirmed)
        gate.requestRestart(true)
        assertTrue(gate.begin())
        assertTrue(gate.finish(true))
        assertFalse(gate.stopUnconfirmed)
    }
    @Test fun delayedLossCannotClearReplacement() {
        val state = Upstream<String>()
        assertFalse(state.available("cell"))
        assertTrue(state.available("wifi"))
        assertFalse(state.lost("cell"))
        assertTrue(state.matches("wifi"))
        assertFalse(state.available("wifi"))
    }

    @Test fun reconnectAfterLossRequiresReload() {
        val state = Upstream<Int>()
        state.available(1)
        assertTrue(state.lost(1))
        assertFalse(state.matches(1))
        assertTrue(state.available(2))
    }

    @Test fun restartOnlyOnceAfterConfirmedStop() {
        val gate = StopGate()
        gate.requestRestart(true)
        assertTrue(gate.begin())
        assertFalse(gate.begin())
        assertTrue(gate.finish(true))
        assertFalse(gate.finish(true))
        assertFalse(gate.stopping)
    }

    @Test fun failedStopSuppressesRestart() {
        val gate = StopGate()
        gate.requestRestart(true)
        gate.begin()
        assertFalse(gate.finish(false))
        assertTrue(gate.begin())
        assertFalse(gate.finish(true))
    }

    @Test fun explicitStopCancelsPendingRestart() {
        val gate = StopGate()
        gate.requestRestart(true)
        gate.begin()
        gate.requestRestart(false)
        assertFalse(gate.finish(true))
    }
}
