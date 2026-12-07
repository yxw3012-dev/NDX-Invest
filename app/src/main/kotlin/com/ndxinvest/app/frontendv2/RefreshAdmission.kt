package com.ndxinvest.app.frontendv2

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** A manual request arriving first also satisfies this process's startup request. */
internal class RefreshAdmission {
    private var started = false
    private var running = false

    @Synchronized fun begin(startup: Boolean): Boolean {
        if (running || (startup && started)) return false
        started = true
        running = true
        return true
    }

    /** Called under the shared holdings gate. Finish the admitted cache update before a
     * replacement host restores it, then respect cancellation before any later boot work.
     */
    suspend fun completeStartupRead(read: suspend () -> Unit) {
        currentCoroutineContext().ensureActive()
        if (!begin(startup = true)) return
        try {
            withContext(NonCancellable) { read() }
        } finally {
            finish()
        }
        currentCoroutineContext().ensureActive()
    }

    @Synchronized fun finish() { running = false }
}
