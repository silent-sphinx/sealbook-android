package com.sealbook.app.data.note

/** Where the open note stands against the vault, as the editor footer shows it. */
sealed interface NoteSaveState {
    data object Clean : NoteSaveState
    data object Pending : NoteSaveState
    data object Saving : NoteSaveState
    data class Failed(val reason: String) : NoteSaveState
}

object NoteAutosave {
    /** Quiet time after the last keystroke before a write. */
    const val IDLE_MS = 600L

    /** The longest a run of continuous typing goes unsaved. */
    const val MAX_MS = 3000L

    /**
     * How long to wait from [now] for an edit made while the note has been dirty
     * since [dirtySince], so steady typing still saves every [MAX_MS].
     */
    fun delayMs(dirtySince: Long, now: Long): Long =
        minOf(IDLE_MS, (MAX_MS - (now - dirtySince)).coerceAtLeast(0L))
}

/**
 * The footer's save label.
 *
 * A clean note can still be unsent: [refusal] is the server's reason for a write
 * it turned down, and [queuedLocally] means the write is waiting for a connection.
 */
fun noteSaveLabel(state: NoteSaveState, queuedLocally: Boolean, refusal: String?): String = when (state) {
    is NoteSaveState.Failed -> "Not saved"
    NoteSaveState.Pending, NoteSaveState.Saving -> "Saving..."
    NoteSaveState.Clean -> when {
        refusal != null -> "Not saved: $refusal"
        queuedLocally -> "Saved on this device"
        else -> "Saved"
    }
}
