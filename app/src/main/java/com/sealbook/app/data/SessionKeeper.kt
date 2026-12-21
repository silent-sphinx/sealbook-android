package com.sealbook.app.data

import com.sealbook.app.data.model.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Holds the session of an app that was closed, so that its transfers can finish,
 * and closes it once they have or once the idle lock is due. No screen can get at
 * it: opening the app again shows the lock screen, and an unlock replaces it.
 */
class SessionKeeper(
    private val scope: CoroutineScope,
    /** Milliseconds that keep counting while the device sleeps. */
    private val now: () -> Long,
    private val busy: Flow<Boolean>,
    private val close: (Session) -> Unit,
) {
    private var kept: Session? = null
    private var watch: Job? = null

    /** [lockAt] is when the idle lock is due, or null when it never is. */
    @Synchronized
    fun keep(session: Session, lockAt: Long?) {
        end()
        kept = session
        watch = scope.launch {
            // A wait does not count time asleep, so the clock has the last word.
            while (lockAt == null || now() < lockAt) {
                val left = if (lockAt == null) Long.MAX_VALUE else lockAt - now()
                if (withTimeoutOrNull(left.coerceAtMost(CHECK_MS)) { busy.first { !it } } != null) break
            }
            endIf(session)
        }
    }

    @Synchronized
    private fun endIf(session: Session) { if (kept === session) end() }

    /** Closes the session held, if there is one. */
    @Synchronized
    fun end() {
        val session = kept ?: return
        kept = null
        watch?.cancel()
        watch = null
        close(session)
    }

    private companion object {
        const val CHECK_MS = 60_000L
    }
}
