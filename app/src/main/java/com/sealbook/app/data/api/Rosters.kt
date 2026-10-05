package com.sealbook.app.data.api

import com.sealbook.app.data.model.DevicePublic
import com.sealbook.app.data.model.Session
import org.json.JSONArray
import org.json.JSONObject
import uniffi.sealbook_android.rosterVerify

/**
 * Raised when this device's pin is older than the roster history the server keeps.
 *
 * Deliberately not a [ManifestException]: nothing was forged, the chain back to
 * the pin simply no longer exists. Re-anchoring on whatever is served would give
 * up the rollback protection the pin is for, so the device has to be paired
 * again.
 */
class RosterTooOldException(message: String) : Exception(message)

/** The devices a roster lists, which are the only ones this account has. */
fun rosterDevices(rosterJson: String): List<DevicePublic> {
    val devices = JSONObject(rosterJson).optJSONArray("devices") ?: JSONArray()
    return (0 until devices.length()).map { index ->
        val device = devices.getJSONObject(index)
        DevicePublic(
            deviceId = device.getString("device_id"),
            mldsaPk = device.getString("mldsa_pk"),
            ed25519Pk = device.getString("ed25519_pk"),
            xwingHpkePk = device.getString("xwing_hpke_pk"),
        )
    }
}

fun rosterSeq(rosterJson: String): ULong = JSONObject(rosterJson).getLong("roster_seq").toULong()

fun rosterKeyEpoch(rosterJson: String): ULong =
    JSONObject(rosterJson).getLong("key_epoch").toULong()

/**
 * The phrase recovery keys a roster carries forward.
 *
 * A roster step that is not a rotation keeps them: they change only when a new
 * phrase is issued, and the roster is what says which phrase may sign for the
 * account.
 */
fun rosterPhraseKeys(rosterJson: String): Pair<String, String> {
    val roster = JSONObject(rosterJson)
    return roster.getString("phrase_mldsa_pk") to roster.getString("phrase_ed25519_pk")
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
suspend fun verifiedRosterChain(
    api: SealbookApi,
    session: Session,
): uniffi.sealbook_android.VerifiedRoster {
    val state = session.state
    val response = api.collectionRoster(
        server = state.server,
        collectionId = state.collectionId,
        token = session.token,
        from = state.rosterSeq,
    )
    val floor = response.optLong("floor", 0L).toULong()
    if (state.rosterSeq > 0uL && floor > state.rosterSeq) {
        throw RosterTooOldException(
            "This device is further behind than the server's device-list history reaches, so " +
                "the chain from the roster it pinned cannot be checked. Pair this device again " +
                "to anchor it on the current list."
        )
    }
    val rosters = response.optJSONArray("rosters") ?: JSONArray()
    return try {
        rosterVerify(
            collectionId = state.collectionId,
            pinSeq = state.rosterSeq,
            pinTranscriptB64 = state.rosterTranscript,
            rostersJson = rosters.toString(),
            ckB64 = session.collectionKey,
            keyEpoch = session.keyEpoch,
            selfDeviceId = state.deviceId,
        )
    } catch (t: Throwable) {
        // Not transient: it means the server served a device list no member of the
        // roster this device pinned ever signed for.
        throw ManifestException(t.message ?: "The account's device list does not verify.")
    }
}

/** Verifies the current roster, pins it, and caches it on the session. */
suspend fun syncRoster(api: SealbookApi, session: Session): String {
    val verified = verifiedRosterChain(api, session)
    pinRoster(session, verified.pinSeq, verified.pinTranscript)
    session.roster = verified.rosterJson
    return verified.rosterJson
}

/**
 * Pins a roster this device sealed itself, once the server has accepted it.
 *
 * Run back through [rosterVerify] rather than trusted directly, because that is
 * what computes the pin, and it is the same check the server applies: a step this
 * device could not verify is one it should not have sent. Only for a roster this
 * device just signed, where the session's key and epoch are the ones it was MAC'd
 * under by construction.
 */
fun pinSealedRoster(session: Session, rosterJson: String) {
    val verified = rosterVerify(
        collectionId = session.state.collectionId,
        pinSeq = 0uL,
        pinTranscriptB64 = "",
        rostersJson = JSONArray().put(JSONObject(rosterJson)).toString(),
        ckB64 = session.collectionKey,
        keyEpoch = rosterKeyEpoch(rosterJson),
        selfDeviceId = session.state.deviceId,
    )
    pinRoster(session, verified.pinSeq, verified.pinTranscript)
    session.roster = rosterJson
}

/**
 * Records the roster this device has accepted, through to storage.
 *
 * A pin never moves backwards: every roster this device will accept from now on
 * has to be reachable from this one along device-signed steps.
 */
fun pinRoster(session: Session, seq: ULong, transcript: String) {
    if (seq < session.state.rosterSeq) {
        throw ManifestException("Refusing to pin an older device roster.")
    }
    session.updateState(session.state.copy(rosterSeq = seq, rosterTranscript = transcript))
}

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
