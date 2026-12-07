package com.ndxinvest.app.frontendv2

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

    @Test fun recreatedHostRestoresTheResultOfTheInterruptedHostsRead() = runBlocking {
        val admission = RefreshAdmission()
        val gate = Mutex()
        val started = CompletableDeferred<Unit>()
        val network = CompletableDeferred<String>()
        var cached = "old"
        var requests = 0
        var continuedOldBoot = false
        val oldHost = launch {
            gate.withLock {
                admission.completeStartupRead {
                    requests++
                    started.complete(Unit)
                    cached = network.await()
                }
                continuedOldBoot = true
            }
        }
        started.await()
        oldHost.cancel()
        val replacement = launch {
            gate.withLock {
                assertEquals("fresh", cached)
                admission.completeStartupRead { requests++ }
            }
        }
        network.complete("fresh")
        oldHost.join()
        replacement.join()
        assertEquals(1, requests)
        assertFalse(continuedOldBoot)
        assertTrue(admission.begin(startup = false))
    }

    @Test fun manualRefreshCanWinTheRaceWithBoot() {
        val process = RefreshAdmission()
        assertTrue(process.begin(startup = false))
        process.finish()
        assertFalse(process.begin(startup = true))
        assertTrue(process.begin(startup = false))
    }
}
