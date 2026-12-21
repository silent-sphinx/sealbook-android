package com.sealbook.app.data.repository

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Runs [body] one at a time. A request made while it runs is kept and run once
 * it finishes, so the last request always gets a run that started after it,
 * however many arrived meanwhile.
 */
class CoalescedRunner(private val scope: CoroutineScope, private val body: suspend () -> Unit) {

    private var job: Job? = null
    private var pending = false

    @Synchronized
    fun request() {
        if (job?.isActive == true) {
            pending = true
            return
        }
        job = scope.launch {
            try {
                body()
            } finally {
                finished()
            }
        }
    }

    @Synchronized
    private fun finished() {
        // Called from the finishing job, which still reads as active and would
        // park the pending request again with nothing left to run it.
        job = null
        if (!pending) return
        pending = false
        request()
    }
}
