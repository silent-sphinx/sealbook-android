package com.sealbook.app.data.api

import com.sealbook.app.data.model.Session
import uniffi.sealbook_core.CoreDeviceSecrets
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.CorePairPreview
import uniffi.sealbook_core.CorePairResponse
import uniffi.sealbook_core.CoreRosterPin
import uniffi.sealbook_core.PairApprovePoll
import uniffi.sealbook_core.PairJoinPoll
import uniffi.sealbook_core.RosterContext
import uniffi.sealbook_core.pairApprove as corePairApprove
import uniffi.sealbook_core.pairApprovePath
import uniffi.sealbook_core.pairApprovePoll
import uniffi.sealbook_core.pairCancelPath
import uniffi.sealbook_core.pairConfirm
import uniffi.sealbook_core.pairConfirmPath
import uniffi.sealbook_core.pairFinish
import uniffi.sealbook_core.pairJoinAccept
import uniffi.sealbook_core.pairJoinPoll
import uniffi.sealbook_core.pairLookupPath
import uniffi.sealbook_core.pairMessage
import uniffi.sealbook_core.pairPath
import uniffi.sealbook_core.pairPreview as corePairPreview
import uniffi.sealbook_core.pairRespond as corePairRespond
import uniffi.sealbook_core.pairRespondPath
import uniffi.sealbook_core.pairStart

/**
 * Enrolling this device, or another one, through core.
 *
 * Pairing runs over a PAKE. The joining device shows an eight-word code, which
 * the user types or scans on a device that is already signed in. Only the first
 * three words reach the server. The other five are the password for a CPace run
 * bound to the joining device's keys, so the two devices only agree if both hold
 * the same code and the approving device is looking at the keys the joining
 * device actually has. Nothing is compared by eye. Every decision is core's;
 * this file moves bytes and words the refusals for the user. The steps are
 * documented on `sealbook_core::pairing`.
 */
class PairingException(message: String) : Exception(message)

/** A pairing core refused, in the sentence core words for it. */
internal fun pairingFailure(error: CoreException): Exception = when (error) {
    is CoreException.Pair -> PairingException(pairMessage(error.refusal))
    else -> coreFailure(error)
}

private inline fun <T> pairing(call: () -> T): T = try {
    call()
} catch (error: CoreException) {
    throw pairingFailure(error)
}

/**
 * A pairing this device has asked to join. [secret] is this device's half of
 * the CPace run and lives in memory only.
 */
data class JoinPairing(
    val pairId: String,
    /** The eight words to show. */
    val code: String,
    /** The same code, as a QR code holds it. */
    val qrText: String,
    val device: CoreDeviceSecrets,
    val secret: String,
)

sealed interface PairJoinStep {
    data class Wait(val afterMs: Long) : PairJoinStep
    /** Approved: the roster pin the approval sealed for this device. */
    data class Ready(val pin: CoreRosterPin) : PairJoinStep
    data object Expired : PairJoinStep
}

sealed interface PairPreviewStep {
    data class Wait(val afterMs: Long) : PairPreviewStep
    data class Preview(val preview: CorePairPreview) : PairPreviewStep
    data object Expired : PairPreviewStep
}

/** Asks to join `username`'s account with a freshly generated device. */
suspend fun pairJoin(
    api: SealbookApi,
    server: String,
    username: String,
    device: CoreDeviceSecrets,
): JoinPairing {
    val started = pairing {
        pairStart(username, device.device, device.mldsaSeed, device.ed25519Sk)
    }
    val served = api.pairJoin(server, started.body)
    val joined = pairing { pairJoinAccept(served) }
    return JoinPairing(joined.pairId, started.code, started.qrText, device, started.state)
}

/** The wait core decides on for a request that got no answer. */
private fun noAnswerWait(): Long = when (val wait = pairJoinPoll(null, "")) {
    is PairJoinPoll.Wait -> wait.afterMs.toLong()
    else -> 0L
}

/**
 * One poll of a pairing this device is joining, acted on. When the approving
 * device has answered, this sends the reply sealed for it, with [description]
 * saying what this device is. When approved, this opens the roster pin it carries.
 */
suspend fun pairJoinStep(
    api: SealbookApi,
    server: String,
    joining: JoinPairing,
    description: String,
): PairJoinStep {
    val (status, body) = try {
        api.pairStatusCode(server, pairPath(joining.pairId))
    } catch (_: ApiError) {
        return PairJoinStep.Wait(noAnswerWait())
    }
    return when (val decision = pairJoinPoll(status.toUShort(), body)) {
        PairJoinPoll.Confirm -> {
            val reply = pairing {
                pairConfirm(joining.secret, joining.device.device, joining.pairId, body, description)
            }
            try {
                api.pairPost(server, pairConfirmPath(joining.pairId), null, reply)
            } catch (_: ApiError) {
                // Treated like a poll that got no answer: the next poll still says
                // Confirm, so the reply is sent again, until the pairing expires.
                return PairJoinStep.Wait(noAnswerWait())
            }
            PairJoinStep.Wait(0)
        }
        PairJoinPoll.Ready -> PairJoinStep.Ready(
            pairing { pairFinish(joining.secret, joining.device.device, joining.pairId, body) },
        )
        PairJoinPoll.Expired -> PairJoinStep.Expired
        is PairJoinPoll.Wait -> PairJoinStep.Wait(decision.afterMs.toLong())
    }
}

/**
 * Answers a code typed or scanned on this signed-in device. A string that is not
 * a pairing code is refused before anything is sent, and the checks that need no
 * reply from the joining device are made before the code is spent.
 */
suspend fun pairRespond(api: SealbookApi, session: Session, typed: String): CorePairResponse {
    val server = session.state.server
    val path = pairing { pairLookupPath(typed) }
    val served = api.pairStatus(server, path, session.token)
    // A device list this device verified from its own pin, never the server's.
    val verified = verifiedRosterChain(api, session)
    val responded = pairing {
        corePairRespond(
            ckB64 = session.collectionKey.ifEmpty { null },
            keyEpoch = session.keyEpoch,
            verified = verified,
            username = session.state.username,
            typed = typed,
            body = served,
        )
    }
    api.pairPost(server, pairRespondPath(responded.response.nameplate), session.token, responded.body)
    return responded.response
}

/**
 * One poll of a pairing this device has answered. A reply that does not open
 * means the code was mistyped or the keys were swapped; the code is then spent,
 * so the pairing is cancelled before the refusal is thrown.
 */
suspend fun pairPreviewStep(
    api: SealbookApi,
    session: Session,
    response: CorePairResponse,
): PairPreviewStep {
    val (status, body) = try {
        api.pairStatusCode(session.state.server, pairPath(response.nameplate), session.token)
    } catch (_: ApiError) {
        return PairPreviewStep.Wait(noAnswerWait())
    }
    return when (val decision = pairApprovePoll(status.toUShort(), body)) {
        PairApprovePoll.Expired -> PairPreviewStep.Expired
        is PairApprovePoll.Wait -> PairPreviewStep.Wait(decision.afterMs.toLong())
        PairApprovePoll.Preview -> {
            val verified = verifiedRosterChain(api, session)
            try {
                val preview = pairing {
                    corePairPreview(
                        ckB64 = session.collectionKey.ifEmpty { null },
                        keyEpoch = session.keyEpoch,
                        verified = verified,
                        response = response,
                        body = body,
                    )
                }
                session.roster = verified.rosterJson
                PairPreviewStep.Preview(preview)
            } catch (refused: PairingException) {
                // The refusal is what the user has to see. A cancel that fails
                // changes nothing they can act on: the code is spent either way,
                // and the server drops the pairing when it expires.
                runCatching { pairCancel(api, session, response) }
                throw refused
            }
        }
    }
}

/**
 * Approves the device a preview showed: wraps the collection key for it, signs
 * the grant and the device-list step that adds it, and seals that step's pin.
 *
 * The list is verified again here rather than reused from the preview, because
 * the user has been looking at a screen in between.
 */
suspend fun pairApprove(
    api: SealbookApi,
    session: Session,
    response: CorePairResponse,
    preview: CorePairPreview,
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
            response = response,
            preview = preview,
            manifestSeq = session.state.manifestSeq,
        )
    }
    api.pairPost(session.state.server, pairApprovePath(response.nameplate), session.token, approval.body)
    // The account is on the list this device just signed, so move the pin onto
    // it rather than waiting to be served it back.
    pinSealedRoster(session, approval.rosterJson)
}

/** Gives up on a pairing this device answered. */
suspend fun pairCancel(api: SealbookApi, session: Session, response: CorePairResponse) {
    api.pairPost(session.state.server, pairCancelPath(response.nameplate), session.token, "")
}
