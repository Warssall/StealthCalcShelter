/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package es.arena.stealthcalc.core.engine

/**
 * Typed evaluation errors surfaced by [Evaluator].  The presentation layer maps each value onto a
 * fully localised message; the engine itself is therefore free of Android resource references.
 */
enum class EvaluationError {
    /** User or system cancelled the computation. */
    CANCELLED,

    /** Computation exceeded the (short or long) timeout budget. */
    TIMEOUT,

    /** Expression could not be parsed. */
    SYNTAX,

    /** Division by zero (or an equivalent non-terminating domain error). */
    DIVIDE_BY_ZERO,

    /** Result is not representable within the engine's numeric domain. */
    NOT_A_NUMBER,

    /** Result magnitude overflowed the representable range. */
    OVERFLOW,

    /** The computation was aborted by the user. */
    ABORTED,
}
