package es.arena.stealthcalc.util

import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Lightweight coroutine-backed AsyncTask replacement without debug logging.
 */
abstract class CoroutinesAsyncTask<Params, Progress, Result> {

    enum class Status {
        PENDING,
        RUNNING,
        FINISHED
    }

    var status: Status = Status.PENDING
    var isCancelled: Boolean = false

    abstract fun doInBackground(vararg params: Params?): Result?
    open fun onProgressUpdate(vararg progress: Progress?) {}
    open fun onPostExecute(result: Result?) {}
    open fun onPreExecute() {}
    open fun onCancelled(result: Result?) {}

    @OptIn(DelicateCoroutinesApi::class)
    fun execute(vararg params: Params) {
        when (status) {
            Status.RUNNING -> throw IllegalStateException("Cannot execute task: already running.")
            Status.FINISHED -> throw IllegalStateException("Cannot execute task: already executed.")
            Status.PENDING -> Unit
        }

        status = Status.RUNNING

        GlobalScope.launch(Dispatchers.Main) {
            onPreExecute()
        }

        GlobalScope.launch(Dispatchers.Default) {
            val result = doInBackground(*params)
            status = Status.FINISHED
            withContext(Dispatchers.Main) {
                if (!isCancelled) {
                    onPostExecute(result)
                }
            }
        }
    }

    @OptIn(DelicateCoroutinesApi::class)
    fun cancel(mayInterruptIfRunning: Boolean): Boolean {
        isCancelled = true
        status = Status.FINISHED
        GlobalScope.launch(Dispatchers.Main) {
            onPostExecute(null)
        }
        return true
    }

    @OptIn(DelicateCoroutinesApi::class)
    fun publishProgress(vararg progress: Progress) {
        GlobalScope.launch(Dispatchers.Main) {
            if (!isCancelled) {
                onProgressUpdate(*progress)
            }
        }
    }
}
