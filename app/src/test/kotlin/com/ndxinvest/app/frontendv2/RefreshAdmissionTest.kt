package com.ndxinvest.app.frontendv2

import org.junit.Assert.*
import org.junit.Test

class RefreshAdmissionTest {
    @Test fun coldBootAndRecreatedBridgeShareOneAttemptEvenAfterFailure() {
        val process = RefreshAdmission()
        assertTrue(process.begin(startup = true))
        assertFalse(process.begin(startup = true)) // another bridge while loading
        assertFalse(process.begin(startup = false)) // overlapping gesture
        process.finish() // completion or failure
        assertFalse(process.begin(startup = true)) // returned or rebuilt host
        assertTrue(process.begin(startup = false))
        process.finish()
        assertTrue(RefreshAdmission().begin(startup = true)) // new process
    }

    @Test fun manualRefreshCanWinTheRaceWithBoot() {
        val process = RefreshAdmission()
        assertTrue(process.begin(startup = false))
        process.finish()
        assertFalse(process.begin(startup = true))
        assertTrue(process.begin(startup = false))
    }
}
