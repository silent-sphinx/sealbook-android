package com.sealbook.app.data.api

import com.sealbook.app.data.model.DeviceState
import uniffi.sealbook_core.AuthRefusal
import uniffi.sealbook_core.CoreDeviceState
import uniffi.sealbook_core.CoreException
import java.util.Base64

/**
 * The state conversions and the wording the auth flows need.
 *
 * This app holds a device's secrets as base64, core as bytes, so the two shapes
 * meet here rather than at every call site. Nothing stored changes: both are
 * views of the same fields.
 */
class AccountException(message: String) : Exception(message)

/** This client's wording for each auth decision core refused. */
internal fun accountFailure(error: CoreException): Exception = when (error) {
    is CoreException.Auth -> AccountException(wording(error.refusal))
    else -> coreFailure(error)
}

private fun wording(refusal: AuthRefusal): String = when (refusal) {
    is AuthRefusal.Username ->
        "A name can be 3 to 64 characters of letters, digits, dot, dash or underscore, and " +
            "nothing else."
    is AuthRefusal.Phrase ->
        "That is not a 24-word recovery phrase. Check for a missing or misspelled word."
    is AuthRefusal.PhraseMismatch ->
        "That recovery phrase does not open this account. Check the account name and the words."
    is AuthRefusal.NoRoster ->
        "The server sent no device list for this account, so the devices this would restore " +
            "access alongside cannot be checked."
    is AuthRefusal.Challenge ->
        "The server's answer was not in the shape a recovery needs. Try again."
    // The genesis roster and the first manifest are signed over the collection
    // this device chose, so an account on another one has nothing it can check.
    is AuthRefusal.CollectionMoved ->
        "The server answered with a different vault than the one this device just signed for. " +
            "Nothing was saved."
    is AuthRefusal.NoKeyWrap ->
        "This device no longer has access to the vault. It may have been removed."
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
