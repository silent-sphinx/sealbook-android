package com.sealbook.app.data

import android.app.Application
import android.os.SystemClock
import android.util.Log
import com.sealbook.app.data.api.SealbookApi
import com.sealbook.app.data.drive.DriveTransfers
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.repository.VaultStore
import com.sealbook.app.data.settings.AccountSettingsStore
import com.sealbook.app.sync.SealbookContactSources
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Ends sessions, which can outlast the activity that opened them. */
object Sessions {

    private lateinit var app: Application
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The session of an app that was closed while it was still transferring. */
    val closed = SessionKeeper(
        scope,
        now = SystemClock::elapsedRealtime,
        busy = DriveTransfers.all.map { list -> list.any { it.active } },
        close = { close(it) },
    )

    fun init(application: Application) { app = application }

    /**
     * Drops what [session] holds in memory, then ends it on the server once its
     * transfers have stopped and [revokeAfter] is done with it.
     */
    fun close(session: Session?, revokeAfter: Job? = null) {
        session?.closed = true
        // The shared vault cache belongs to this session; the next one reads fresh.
        session?.let { VaultStore.release(it) }
        AccountSettingsStore.reset()
        DecryptedCache.clearAll()
        try {
            SealbookContactSources.forgetSession(app)
        } catch (error: Exception) {
            // The rest of the lock still has to happen.
            Log.e("SealbookAuth", "contact sync's keys could not be cleared", error)
        }
        // Stops transfers, keeping the uploads for the next unlock, and wipes the decrypted copies of opened files.
        val stopped = DriveTransfers.onLock(app)
        // An offline session holds no token, so there is nothing to revoke.
        if (session == null || session.offline) return
        scope.launch {
            withTimeoutOrNull(REVOKE_WAIT_MS) {
                stopped.join()
                revokeAfter?.join()
            }
            try {
                SealbookApi().revokeSession(session.state.server, session.token)
            } catch (error: Exception) {
                // The local lock already protects the vault, and the token expires on its own.
                Log.w("SealbookAuth", "the session could not be ended on the server", error)
            }
        }
    }

    /** How long a lock waits for stopped transfers before it ends the session regardless. */
    private const val REVOKE_WAIT_MS = 10_000L
}
