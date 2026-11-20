package com.example.dexcode.ui

import com.example.dexcode.ui.HeaderStatus.State
import org.junit.Assert.*
import org.junit.Test

class HeaderStatusTest {
    private fun classify(phase: String) = HeaderStatus.classify(phase)

    @Test fun realSshPhasesMapToChipStates() {
        assertEquals(State.LOADING, classify("Starting"))
        assertEquals(State.LOADING, classify("Connecting to host:22"))
        assertEquals(State.LOADING, classify("Preparing the remote VS Code server"))
        assertEquals(State.READY, classify("Remote VS Code is ready"))
        assertEquals(State.LOADING, classify("SSH connected • loading page"))
        assertEquals(State.READY, classify("SSH connected • page loaded"))
        assertEquals(State.READY, classify("SSH connected • page loaded • fixed forward errors"))
        assertEquals(State.DISCONNECTED, classify("SSH disconnected"))
        assertEquals(State.DISCONNECTED, classify("SSH connection failed"))
        assertEquals(State.ERROR, classify("SSH connected • server preparation failed"))
    }

    @Test fun webAndTunnelPhases() {
        assertEquals(State.LOADING, classify("Loading page"))
        assertEquals(State.READY, classify("Page loaded"))
        assertEquals(State.ERROR, classify("HTTP 502"))
        assertEquals(State.ERROR, classify("TLS error (3)"))
        assertEquals(State.ERROR, classify("Page load failed (-2)"))
        assertEquals(State.LOGIN_REQUIRED, classify(HeaderStatus.LOGIN_REQUIRED_PHASE))
    }

    @Test fun reconnectsAreMarkedUntilThePageLoadsAgain() {
        assertEquals(State.RECONNECTING, classify(HeaderStatus.reconnectingPhase("Connecting to host:22")))
        assertEquals(State.RECONNECTING, classify(HeaderStatus.reconnectingPhase("Remote VS Code is ready")))
        assertEquals(State.READY, classify("SSH connected • page loaded"))
    }

    @Test fun onlyBrokenStatesOfferAnAction() {
        assertEquals(setOf(State.DISCONNECTED, State.ERROR), State.values().filter { it.needsAction }.toSet())
    }
}
