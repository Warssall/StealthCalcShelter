/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package es.arena.stealthcalc.core.engine

/**
 * Build flags for the engine module. The Gradle build overrides [DEBUG] through a source set
 * (`app/src/debug`) while the offline build script substitutes the value, so the mathematical core
 * never has to depend on the generated application `BuildConfig`.
 */
object EngineBuildConfig {
    /** Enables extra internal consistency checks. Must be false in release builds. */
    @JvmField
    var DEBUG: Boolean = true
}
