package com.v2ray.ang.service

import org.junit.Assert.*
import org.junit.Test

class ServiceTransitionsTest {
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
