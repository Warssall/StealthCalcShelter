/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package es.arena.stealthcalc.core.engine

/**
 * Non-fatal notices the evaluator may raise towards the UI (cancelled computations and timeouts).
 */
enum class EvaluationNotice {
    /** The user or the system cancelled an in-flight computation. */
    CANCELLED,

    /** A computation exceeded its timeout budget. */
    TIMEOUT,

    /** A computation timed out but the user may retry with the longer timeout budget. */
    TIMEOUT_OFFER_LONGER,
}
