/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Engine-local asynchronous task runtime.
 *
 * The original ExactCalculator engine used android.os.AsyncTask (deprecated since API 30) and an
 * early version of this project replaced it with kotlinx.coroutines.  To keep the mathematical
 * core 100% self-contained (no third-party runtime, unit-testable on a plain JVM and free of the
 * kotlinx-coroutines dependency) we use a small Thread + Handler executor with the same contract:
 *
 *  * `execute(vararg)`       – schedules onPreExecute on the main thread, then the computation on a
 *                              background thread, then onPostExecute on the main thread.
 *  * `cancel(boolean)`       – marks the task cancelled and reports cancellation on the main thread,
 *                              exactly once, and never delivers a late post-execute result.
 *  * `publishProgress(vararg)` – forwards progress to the main thread unless cancelled.
 *
 * The class is deliberately dependency-free so that the evaluation engine can be compiled against
 * a bare android.jar (or a JVM stub in unit tests).
 */
package es.arena.stealthcalc.core.engine

import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicInteger

abstract class AsyncTaskCompat<Params, Progress, Result> {

    enum class Status { PENDING, RUNNING, FINISHED }

    /** Guarded by [lock]; mirrors android.os.AsyncTask semantics. */
    private val lock = Any()
    private val state = AtomicInteger(STATE_PENDING)

    @Volatile
    var isCancelled: Boolean = false
        private set

    var status: Status
        get() = when (state.get()) {
            STATE_PENDING -> Status.PENDING
            STATE_RUNNING -> Status.RUNNING
            else -> Status.FINISHED
        }
        private set(value) {
            state.set(
                when (value) {
                    Status.PENDING -> STATE_PENDING
                    Status.RUNNING -> STATE_RUNNING
                    Status.FINISHED -> STATE_FINISHED
                }
            )
        }

    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }

    /** Runs on the background thread. */
    protected abstract fun doInBackground(vararg params: Params?): Result?

    /** Runs on the main thread, before [doInBackground]. */
    protected open fun onPreExecute() {}

    /** Runs on the main thread once the background computation completed successfully. */
    protected open fun onPostExecute(result: Result?) {}

    /** Runs on the main thread if (and only if) the task is cancelled before completion. */
    protected open fun onCancelled(result: Result?) {}

    /** Runs on the main thread for every progress publication while not cancelled. */
    protected open fun onProgressUpdate(vararg progress: Progress?) {}

    fun execute(vararg params: Params) {
        synchronized(lock) {
            check(state.get() == STATE_PENDING) {
                "Cannot execute task: task is already running or has already been executed."
            }
            state.set(STATE_RUNNING)
        }
        mainHandler.post { if (!isCancelled) onPreExecute() }
        Thread({
            val result = try {
                doInBackground(*params)
            } catch (_: Throwable) {
                // The engine's background tasks catch their own exceptions; anything escaping is a
                // programming error and must not kill the process silently.
                null
            }
            val finish = synchronized(lock) {
                val wasRunning = state.get() == STATE_RUNNING
                if (wasRunning) state.set(STATE_FINISHED)
                wasRunning
            }
            if (!finish) return@Thread
            mainHandler.post {
                if (isCancelled) onCancelled(result) else onPostExecute(result)
            }
        }, "stealthcalc-eval").start()
    }

    fun cancel(mayInterruptIfRunning: Boolean): Boolean {
        val wasRunning = synchronized(lock) {
            if (state.get() == STATE_RUNNING) {
                state.set(STATE_FINISHED)
                true
            } else {
                state.get() != STATE_FINISHED
            }
        }
        isCancelled = true
        if (wasRunning) {
            mainHandler.post { onCancelled(null) }
        }
        return wasRunning
    }

    fun publishProgress(vararg progress: Progress) {
        mainHandler.post {
            if (!isCancelled) onProgressUpdate(*progress)
        }
    }

    private companion object {
        const val STATE_PENDING = 0
        const val STATE_RUNNING = 1
        const val STATE_FINISHED = 2
    }
}
