package com.sealbook.app.data.api

import com.sealbook.app.data.model.DeviceState
import uniffi.sealbook_core.CoreDeviceState
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.authMessage
import java.util.Base64

/**
 * The state conversions and the wording the auth flows need.
 *
 * This app holds a device's secrets as base64, core as bytes, so the two shapes
 * meet here rather than at every call site. Nothing stored changes: both are
 * views of the same fields.
 */
class AccountException(message: String) : Exception(message)

/** An auth decision core refused, in the sentence core words for it. */
internal fun accountFailure(error: CoreException): Exception = when (error) {
    is CoreException.Auth -> AccountException(authMessage(error.refusal))
    else -> coreFailure(error)
}

/**
 * As [accountFailure], for OPAQUE's last step. The server only runs OPAQUE
 * after this device has signed for the username, so a credential response that
 * will not open means the password is not the account's.
 */
internal fun loginFinishFailure(error: CoreException): Exception =
    if (error is CoreException.Crypto && error.detail.contains("validating credentials")) {
        AccountException("Wrong password.")
    } else {
        accountFailure(error)
    }

internal inline fun <T> account(call: () -> T): T = try {
    call()
} catch (error: CoreException) {
    throw accountFailure(error)
}

/** This device's state in the shape core takes it. */
fun DeviceState.core(): CoreDeviceState = CoreDeviceState(
    server = server,
    username = username,
    accountId = accountId,
    collectionId = collectionId,
    deviceId = deviceId,
    sessionToken = sessionToken,
    kdfSalt = unb64(kdfSalt),
    hpkeSk = unb64(hpkeSk),
    mldsaSeed = unb64(mldsaSeed),
    ed25519Sk = unb64(ed25519Sk),
    manifestSeq = manifestSeq,
    rosterSeq = rosterSeq,
    rosterTranscript = unb64(rosterTranscript),
)

/** Back from core's shape, in the form this app stores. */
fun CoreDeviceState.app(): DeviceState = DeviceState(
    server = server,
    username = username,
    accountId = accountId,
    collectionId = collectionId,
    deviceId = deviceId,
    sessionToken = sessionToken,
    kdfSalt = b64(kdfSalt),
    hpkeSk = b64(hpkeSk),
    mldsaSeed = b64(mldsaSeed),
    ed25519Sk = b64(ed25519Sk),
    rosterSeq = rosterSeq,
    rosterTranscript = b64(rosterTranscript),
    manifestSeq = manifestSeq,
)

/**
 * Every base64 field in the protocol is URL-safe and unpadded, including the
 * ones already stored, so this has to agree with core.
 */
internal fun b64(bytes: ByteArray): String =
    Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

internal fun unb64(text: String): ByteArray =
    if (text.isEmpty()) ByteArray(0) else Base64.getUrlDecoder().decode(text)
