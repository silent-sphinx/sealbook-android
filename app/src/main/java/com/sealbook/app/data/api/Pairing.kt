package com.sealbook.app.data.api

import com.sealbook.app.data.model.Session
import uniffi.sealbook_android.DeviceResult
import uniffi.sealbook_core.CoreDevice
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.CorePairPreview
import uniffi.sealbook_core.PairJoined
import uniffi.sealbook_core.PairRefusal
import uniffi.sealbook_core.PairStatus
import uniffi.sealbook_core.RosterContext
import uniffi.sealbook_core.pairApprove as corePairApprove
import uniffi.sealbook_core.pairApprovePath
import uniffi.sealbook_core.pairJoinAccept
import uniffi.sealbook_core.pairJoinBody
import uniffi.sealbook_core.pairPath
import uniffi.sealbook_core.pairPreview as corePairPreview
import uniffi.sealbook_core.pairStatus as corePairStatus

/**
 * Enrolling this device, or another one, through core.
 *
 * Every decision is core's: which confirmation code to show, whether the
 * server's copy of it agrees, whether the device list has moved under the
 * pairing, and what an approval signs. This file moves bytes and words the
 * refusals for the user.
 *
 * The code is the whole point of the handshake. It commits to the joining
 * device's keys *and* to the device list both sides are anchored on, so a user
 * comparing two codes confirms both. That only holds while each side computes
 * the code itself: showing the server's copy would prove only that a code
 * reached the server unmodified, and a server that substituted the keys could
 * show the real code and keep the ones it swapped in.
 */
class PairingException(message: String) : Exception(message)

/** This client's wording for each pairing core refused. */
internal fun pairingFailure(error: CoreException): Exception = when (error) {
    is CoreException.Pair -> PairingException(wording(error.refusal))
    else -> coreFailure(error)
}

private fun wording(refusal: PairRefusal): String = when (refusal) {
    is PairRefusal.NoAnchor ->
        "The server sent no device list for this account to anchor on, so there is nothing " +
            "to pair against."
    // Either the device list moved under the pairing or the keys on offer are
    // not the ones the other device is holding; neither is safe to approve.
    is PairRefusal.ServerCode ->
        "This device and the new one do not agree on the account's devices. Start the " +
            "pairing again."
    is PairRefusal.Expired -> "That pairing code has expired. Start the pairing again."
    is PairRefusal.KeyRotated ->
        "The vault key has been rotated since this device fetched it. Sign in again and " +
            "approve the new device after that."
    is PairRefusal.AlreadyEnrolled -> "That device is already enrolled."
    is PairRefusal.RosterMoved ->
        "The new device started pairing against device list ${refusal.joinedAt} but this " +
            "account is now on ${refusal.now}. Start the pairing again."
    is PairRefusal.TypedCode -> "That code does not match the one for this pairing."
}

private inline fun <T> pairing(call: () -> T): T = try {
    call()
} catch (error: CoreException) {
    throw pairingFailure(error)
}

/** A freshly generated device in the shape core's pairing decisions take. */
fun DeviceResult.coreDevice(): CoreDevice = CoreDevice(
    deviceId = deviceId,
    mldsaPk = mldsaPk,
    ed25519Pk = ed25519Pk,
    xwingHpkePk = hpkePk,
)

/**
 * Joins an account from this device: sends the enrollment and checks what comes
 * back.
 *
 * The anchor in the result is pinned before the first roster fetch, so that
 * fetch is checked against a device list the user vouched for by comparing
 * codes rather than against a MAC keyed from a collection key the same server
 * supplies.
 */
suspend fun pairJoin(
    api: SealbookApi,
    server: String,
    username: String,
    device: DeviceResult,
): PairJoined {
    val keys = device.coreDevice()
    val body = pairing {
        pairJoinBody(username, keys, device.mldsaSeed, device.ed25519Sk)
    }
    val served = api.pairJoin(server, body)
    return pairing { pairJoinAccept(keys, served) }
}

/** Where the pairing has got to, for the joining device's poll. */
suspend fun pairStatus(api: SealbookApi, server: String, pairKey: String): PairStatus {
    val (status, body) = api.pairStatusCode(server, pairPath(pairKey))
    return pairing { corePairStatus(status.toUShort(), body) }
}

/**
 * Reads a pairing request and checks everything about it that does not need the
 * typed code, so a request that cannot lead to a valid approval fails before
 * the user is asked to compare anything.
 *
 * The anchor is a device list this device verified from its own pin, never the
 * server's: the code in the result is computed over that.
 */
suspend fun pairPreview(
    api: SealbookApi,
    session: Session,
    pairKey: String,
): CorePairPreview {
    val served = api.pairStatus(session.state.server, pairPath(pairKey), session.token)
    val verified = verifiedRosterChain(api, session)
    val preview = pairing {
        corePairPreview(
            ckB64 = session.collectionKey.ifEmpty { null },
            keyEpoch = session.keyEpoch,
            verified = verified,
            body = served,
        )
    }
    session.roster = verified.rosterJson
    return preview
}

/**
 * Approves a joining device: wraps the collection key for it, signs the grant,
 * and signs the device-list step that adds it.
 *
 * The list is verified again here rather than reused from the preview, because
 * the user has been looking at a screen in between and a rotation or another
 * pairing may have landed. The typed code is compared against the code
 * recomputed from that list, never against anything the server supplied.
 */
suspend fun pairApprove(
    api: SealbookApi,
    session: Session,
    pairKey: String,
    preview: CorePairPreview,
    typed: String,
) {
    val verified = verifiedRosterChain(api, session)
    val approval = pairing {
        corePairApprove(
            mldsaSeedB64 = session.state.mldsaSeed,
            ed25519SkB64 = session.state.ed25519Sk,
            context = RosterContext(
                collectionId = session.state.collectionId,
                deviceId = session.state.deviceId,
                rosterSeq = session.state.rosterSeq,
                rosterTranscript = session.state.rosterTranscript,
            ),
            ckB64 = session.collectionKey.ifEmpty { null },
            keyEpoch = session.keyEpoch,
            verified = verified,
            preview = preview,
            typed = typed,
        )
    }
    api.pairApprove(session.state.server, pairApprovePath(pairKey), session.token, approval.body)
    // The account is on the list this device just signed, so move the pin onto
    // it rather than waiting to be served it back.
    pinSealedRoster(session, approval.rosterJson)
}
