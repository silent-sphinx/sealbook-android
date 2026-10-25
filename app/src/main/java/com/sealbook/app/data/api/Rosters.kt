package com.sealbook.app.data.api

import com.sealbook.app.data.model.DevicePublic
import com.sealbook.app.data.model.Session
import org.json.JSONArray
import org.json.JSONObject
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.CoreRoster
import uniffi.sealbook_core.RosterContext
import uniffi.sealbook_core.VerifiedRoster
import uniffi.sealbook_core.pinRoster as corePinRoster
import uniffi.sealbook_core.readRoster
import uniffi.sealbook_core.rosterAccept
import uniffi.sealbook_core.rosterAcceptSealed
import uniffi.sealbook_core.rosterAnswersFor
import uniffi.sealbook_core.rosterRequest

/**
 * Raised when this device's pin is older than the roster history the server keeps.
 *
 * Deliberately not a [ManifestException]: nothing was forged, the chain back to
 * the pin simply no longer exists. Re-anchoring on whatever is served would give
 * up the rollback protection the pin is for, so the device has to be paired
 * again.
 */
class RosterTooOldException(message: String) : Exception(message)

private const val ROSTER_TOO_OLD =
    "This device is further behind than the server's device-list history reaches, so " +
        "the chain from the roster it pinned cannot be checked. Pair this device again " +
        "to anchor it on the current list."

/**
 * Core's verdict as the exception the rest of the app catches.
 *
 * Core states the condition; the sentence shown to the user is this client's, so
 * all three can word it their own way without the decision differing. Shared
 * with the manifest paths in [VaultClient], which reach the roster through core
 * and so can raise either class.
 */
internal fun coreFailure(error: CoreException): Exception = when (error) {
    is CoreException.RosterTooOld -> RosterTooOldException(ROSTER_TOO_OLD)
    is CoreException.Roster -> ManifestException(error.detail)
    is CoreException.Manifest -> ManifestException(error.detail)
    else -> ManifestException(error.message ?: "The account's device list does not verify.")
}

private fun Session.rosterContext(): RosterContext = RosterContext(
    collectionId = state.collectionId,
    deviceId = state.deviceId,
    rosterSeq = state.rosterSeq,
    rosterTranscript = state.rosterTranscript,
)

/** The devices a roster lists, which are the only ones this account has. */
fun rosterDevices(rosterJson: String): List<DevicePublic> =
    coreRoster(rosterJson).devices.map { device ->
        DevicePublic(
            deviceId = device.deviceId,
            mldsaPk = device.mldsaPk,
            ed25519Pk = device.ed25519Pk,
            xwingHpkePk = device.xwingHpkePk,
        )
    }

/** The devices a roster lists, in the shape core's own checks take. */
fun rosterCoreDevices(rosterJson: String): List<uniffi.sealbook_core.CoreDevice> =
    coreRoster(rosterJson).devices

fun rosterSeq(rosterJson: String): ULong = coreRoster(rosterJson).rosterSeq

fun rosterKeyEpoch(rosterJson: String): ULong = coreRoster(rosterJson).keyEpoch

/**
 * The phrase recovery keys a roster carries forward.
 *
 * A roster step that is not a rotation keeps them: they change only when a new
 * phrase is issued, and the roster is what says which phrase may sign for the
 * account.
 */
fun rosterPhraseKeys(rosterJson: String): Pair<String, String> =
    coreRoster(rosterJson).let { it.phraseMldsaPk to it.phraseEd25519Pk }

private fun coreRoster(rosterJson: String): CoreRoster = try {
    readRoster(rosterJson)
} catch (error: CoreException) {
    throw coreFailure(error)
}

/** Devices in the wire shape `roster_seal_device` expects. */
fun devicesJson(devices: List<DevicePublic>): String {
    val array = JSONArray()
    for (device in devices) {
        array.put(JSONObject().apply {
            put("device_id", device.deviceId)
            put("mldsa_pk", device.mldsaPk)
            put("ed25519_pk", device.ed25519Pk)
            put("xwing_hpke_pk", device.xwingHpkePk)
        })
    }
    return array.toString()
}

/**
 * The account's roster history, verified from this device's pin.
 *
 * The server serves every roster from the pinned one on and each step has to be
 * signed by a member of the one before it, so a lagging pin costs a longer chain
 * to check and never any trust. Does not move the pin; [syncRoster] does.
 */
suspend fun verifiedRosterChain(api: SealbookApi, session: Session): VerifiedRoster {
    val context = session.rosterContext()
    val request = try {
        rosterRequest(context)
    } catch (error: CoreException) {
        throw coreFailure(error)
    }
    val served = api.collectionRoster(session.state.server, request.path, session.token)
    return try {
        rosterAccept(
            context = context,
            ckB64 = session.collectionKey.ifEmpty { null },
            keyEpoch = session.keyEpoch,
            body = served,
        )
    } catch (error: CoreException) {
        throw coreFailure(error)
    }
}

/** Verifies the current roster, pins it, and caches it on the session. */
suspend fun syncRoster(api: SealbookApi, session: Session): String {
    val verified = verifiedRosterChain(api, session)
    pinRoster(session, verified.pin.rosterSeq, verified.pin.transcript)
    session.roster = verified.rosterJson
    return verified.rosterJson
}

/**
 * Pins a roster this device sealed itself, once the server has accepted it.
 *
 * Run back through core rather than trusted directly, because that is what
 * computes the pin, and it is the same check the server applies: a step this
 * device could not verify is one it should not have sent. Only for a roster this
 * device just signed, where the session holds the key it was MAC'd under by
 * construction.
 */
fun pinSealedRoster(session: Session, rosterJson: String) {
    val verified = try {
        rosterAcceptSealed(
            context = session.rosterContext(),
            ckB64 = session.collectionKey.ifEmpty { null },
            rosterJson = rosterJson,
        )
    } catch (error: CoreException) {
        throw coreFailure(error)
    }
    pinRoster(session, verified.pin.rosterSeq, verified.pin.transcript)
    session.roster = rosterJson
}

/**
 * Records the roster this device has accepted, through to storage.
 *
 * A pin never moves backwards: every roster this device will accept from now on
 * has to be reachable from this one along device-signed steps.
 */
fun pinRoster(session: Session, seq: ULong, transcript: String) {
    val next = try {
        corePinRoster(
            session.rosterContext(),
            uniffi.sealbook_core.CoreRosterPin(rosterSeq = seq, transcript = transcript),
        )
    } catch (error: CoreException) {
        throw coreFailure(error)
    }
    session.updateState(
        session.state.copy(rosterSeq = next.rosterSeq, rosterTranscript = next.rosterTranscript)
    )
}

/**
 * Whether a roster in hand answers the caller, or the chain must be rewalked.
 *
 * A constraint left null is not checked, for the caller that wants whatever
 * roster this session has verified.
 */
fun rosterAnswers(cachedRosterJson: String, keyEpoch: ULong?, signer: String?): Boolean =
    rosterAnswersFor(coreRoster(cachedRosterJson), keyEpoch, signer)

/**
 * Records the highest manifest sequence this device has accepted.
 *
 * Written through to storage like the roster pin, so that closing the app and
 * reopening it cannot be used to rewind the high-water mark.
 */
fun pinManifest(session: Session, seq: ULong) {
    if (seq > session.state.manifestSeq) {
        session.updateState(session.state.copy(manifestSeq = seq))
    }
}
