package com.sealbook.app.data

import com.sealbook.app.data.api.ApiError
import com.sealbook.app.data.api.CertificateChangedException
import com.sealbook.app.data.model.DeviceState
import java.io.IOException

/**
 * How an unlock decides between this device's vault copy and the server.
 *
 * A password that matches the check from the last sign-in opens the copy at
 * once and signs in behind it; anything else waits for the server's answer.
 */
object UnlockRules {

    /** Binds a password check to one account and device, so another's record never matches. */
    fun checkContext(device: DeviceState): String = "${device.accountId}\n${device.deviceId}"

    /**
     * Whether a sign-in failed without an answer from the server. A changed or
     * rejected certificate is an answer: the server was reached and has to be
     * confirmed, not papered over with the vault copy.
     */
    fun unreachable(error: Throwable): Boolean {
        if (error is CertificateChangedException) return false
        if (error is ApiError) return error.status == 0 && !error.isCertificateProblem
        return error is IOException
    }

    /**
     * Whether a sign-in behind an open vault copy failed only for now, so the
     * copy stays open and the sign-in is tried again. A refusal locks instead:
     * a changed password or a revoked device must not leave the vault open.
     */
    fun retryLater(error: Throwable): Boolean =
        unreachable(error) || (error is ApiError && (error.status == 429 || error.status >= 500))

    private const val FIRST_RETRY_MS = 15_000L
    private const val LAST_RETRY_MS = 300_000L

    /**
     * How long an offline session waits before its [attempt]th sign-in retry,
     * counted from 0. Covers a server that comes back on the same network,
     * which no network callback reports.
     */
    fun reconnectDelayMs(attempt: Int): Long {
        val doublings = attempt.coerceIn(0, 5)
        return (FIRST_RETRY_MS shl doublings).coerceAtMost(LAST_RETRY_MS)
    }
}
