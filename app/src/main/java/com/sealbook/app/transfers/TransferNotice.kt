package com.sealbook.app.transfers

import com.sealbook.app.data.drive.DriveTransfer
import com.sealbook.app.data.drive.TransferState

/**
 * What the notification says about the transfers under way. It shows on the lock
 * screen, so it never names a file.
 */
data class TransferNotice(
    val title: String,
    /** Percent, when there is one figure to give. */
    val percent: Int?,
    /** Whether bytes are moving, rather than waiting for the server. */
    val moving: Boolean,
) {
    companion object {
        /** What is said once a lock has stopped [uploads]. */
        fun locked(uploads: Int): String =
            if (uploads == 1) "An upload is paused" else "$uploads uploads are paused"

        /** Null when nothing is waiting or running. */
        fun of(transfers: List<DriveTransfer>): TransferNotice? {
            val active = transfers.filter { it.active }
            if (active.isEmpty()) return null
            val verb = when {
                active.all { it.upload } -> "Uploading"
                active.none { it.upload } -> "Downloading"
                else -> "Transferring"
            }
            val only = active.singleOrNull()
            val running = active.filter { it.state == TransferState.RUNNING }
            return TransferNotice(
                title = "$verb ${if (only != null) "a file" else "${active.size} files"}",
                percent = only?.takeIf { it.total > 1 }?.let { it.done * 100 / it.total },
                moving = running.isEmpty() || running.any { !it.stalled },
            )
        }
    }
}
