/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Application entry point.  Performs only cheap, process-wide initialisation: repositories import
 * legacy data lazily, so startup stays under a few milliseconds and never blocks the first frame.
 * A crash must never leave the vault key in a process that is about to die, therefore the uncaught
 * exception handler wipes the session before delegating to the previously installed handler.
 */
package es.arena.stealthcalc

import android.app.Application
import es.arena.stealthcalc.core.security.VaultSessionManager

class StealthCalcApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        // A fresh process must never inherit a session from a previous one.
        VaultSessionManager.lockAndWipe()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            VaultSessionManager.lockAndWipe()
            previous?.uncaughtException(thread, throwable)
        }
    }
}
