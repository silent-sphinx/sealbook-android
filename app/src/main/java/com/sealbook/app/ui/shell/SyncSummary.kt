package com.sealbook.app.ui.shell

import com.sealbook.app.data.repository.VaultState

enum class SyncTone { Synced, Busy, Waiting, Problem }

/** The account's sync state in one line, for the More sheet, and a tone for the avatar's dot. */
data class SyncSummary(val label: String, val tone: SyncTone)

fun syncSummary(state: VaultState): SyncSummary {
    val waiting = if (state.pending > 0) "${state.pending} waiting to sync" else null
    return when {
        state.signInNeeded -> SyncSummary("Sign in again to sync", SyncTone.Problem)
        state.failed.isNotEmpty() -> SyncSummary("${state.failed.size} couldn't sync, tap to review", SyncTone.Problem)
        state.connecting -> SyncSummary("Syncing", SyncTone.Busy)
        state.offline -> SyncSummary(listOfNotNull("Offline", waiting).joinToString(", "), SyncTone.Problem)
        state.isLoading -> SyncSummary("Syncing", SyncTone.Busy)
        state.error != null -> SyncSummary("Couldn't reach the server", SyncTone.Problem)
        waiting != null -> SyncSummary(waiting, SyncTone.Waiting)
        else -> SyncSummary("Synced", SyncTone.Synced)
    }
}
