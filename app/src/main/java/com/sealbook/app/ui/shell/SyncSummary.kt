package com.sealbook.app.ui.shell

import com.sealbook.app.data.repository.VaultState

/** Waiting is for a connection, a sign-in or the next sync; Problem is for refused changes and failed checks. */
enum class SyncTone { Synced, Busy, Waiting, Problem }

/** The account's sync state in one line, for the More sheet, and a tone for the avatar's dot. */
data class SyncSummary(val label: String, val tone: SyncTone)

fun syncSummary(state: VaultState): SyncSummary {
    val waiting = if (state.pending > 0) "${state.pending} waiting to sync" else null
    return when {
        state.signInNeeded -> SyncSummary("Sign in again to sync", SyncTone.Waiting)
        state.failed.isNotEmpty() -> SyncSummary("${state.failed.size} couldn't sync, tap to review", SyncTone.Problem)
        state.connecting -> SyncSummary("Syncing", SyncTone.Busy)
        state.offline -> SyncSummary(listOfNotNull("Offline", waiting).joinToString(", "), SyncTone.Waiting)
        state.isLoading -> SyncSummary("Syncing", SyncTone.Busy)
        state.error != null -> SyncSummary("Couldn't sync", SyncTone.Problem)
        state.unreachable -> SyncSummary(listOfNotNull("Couldn't reach the server", waiting).joinToString(", "), SyncTone.Waiting)
        waiting != null -> SyncSummary(waiting, SyncTone.Waiting)
        else -> SyncSummary("Synced", SyncTone.Synced)
    }
}
