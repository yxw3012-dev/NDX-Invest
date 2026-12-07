package com.ndxinvest.app.frontendv2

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

    @Synchronized fun finish() { running = false }
}
