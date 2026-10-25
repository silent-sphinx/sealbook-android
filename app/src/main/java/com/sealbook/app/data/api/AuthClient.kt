package com.sealbook.app.data.api

import com.sealbook.app.data.model.DevicePublic
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.Session
import org.json.JSONArray
import org.json.JSONObject
import uniffi.sealbook_android.AccountOpPayload
import uniffi.sealbook_android.accountOpSign
import uniffi.sealbook_android.createDevice
import uniffi.sealbook_android.createEnrollment
import uniffi.sealbook_android.loginStartProof
import uniffi.sealbook_android.newUuid
import uniffi.sealbook_android.opaqueLoginFinish
import uniffi.sealbook_android.opaqueLoginStart
import uniffi.sealbook_android.opaqueRegisterFinish
import uniffi.sealbook_android.opaqueRegisterStart
import uniffi.sealbook_android.phraseLookupIdB64
import uniffi.sealbook_android.phraseRecoveryMaterial
import uniffi.sealbook_android.phraseRecoveryProof
import uniffi.sealbook_android.rosterSealDevice
import uniffi.sealbook_android.rosterSealPhrase
import uniffi.sealbook_android.unwrapCk
import uniffi.sealbook_android.unwrapPhraseCk
import uniffi.sealbook_android.wrapCkForDevice
import uniffi.sealbook_android.wrapCkForPassword
import uniffi.sealbook_core.ManifestContext
import uniffi.sealbook_core.ManifestPlan
import uniffi.sealbook_core.manifestSign
import uniffi.sealbook_core.RosterContext
import uniffi.sealbook_core.rosterAcceptSealed

/**
 * Registration, sign-in and recovery, protocol `sealbook-v1`.
 *
 * Kept out of the view model so that the parts with a protocol to get right can be
 * driven by a test on a real device, against a real server, rather than only by a
 * person tapping through the app.
 */
class AuthClient(private val api: SealbookApi = SealbookApi()) {

    data class Registered(val session: Session, val phrase: String)

    /** A completed recovery, with the replacement phrase the rotation issued. */
    data class Recovered(val session: Session, val phrase: String)

    suspend fun register(server: String, username: String, password: String): Registered {
        val start = opaqueRegisterStart(password)
        val started = api.registerStart(server, username, start.request)
        val upload = opaqueRegisterFinish(start.state, password, started.getString("response"))

        val enrollment = createEnrollment(password)
        // Chosen here rather than by the server, so the collection's first manifest
        // can be signed over it before the account exists.
        val collectionId = newUuid()

        val keyWraps = JSONArray().apply {
            put(JSONObject().apply {
                put("recipient_kind", "device")
                put("recipient_id", enrollment.deviceId)
                put("hpke_enc", enrollment.deviceEnc)
                put("wrapped_ck", enrollment.deviceWrappedCk)
                put("ciphersuite", enrollment.xwingCiphersuite)
            })
            put(JSONObject().apply {
                put("recipient_kind", "recovery")
                put("recipient_id", username)
                put("hpke_enc", enrollment.recoveryNonce)
                put("wrapped_ck", enrollment.recoveryWrappedCk)
                put("ciphersuite", enrollment.recoveryCiphersuite)
            })
            put(JSONObject().apply {
                put("recipient_kind", "phrase")
                put("recipient_id", username)
                put("hpke_enc", enrollment.phraseNonce)
                put("wrapped_ck", enrollment.phraseWrappedCk)
                put("ciphersuite", enrollment.phraseCiphersuite)
            })
        }

        val genesis = rosterSealDevice(
            collectionId = collectionId,
            rosterSeq = 1uL,
            keyEpoch = 1uL,
            devicesJson = devicesJson(
                listOf(
                    DevicePublic(
                        deviceId = enrollment.deviceId,
                        mldsaPk = enrollment.mldsaPk,
                        ed25519Pk = enrollment.ed25519Pk,
                        xwingHpkePk = enrollment.hpkePk,
                    )
                )
            ),
            phraseMldsaPkB64 = enrollment.phraseMldsaPk,
            phraseEd25519PkB64 = enrollment.phraseEd25519Pk,
            signerDeviceId = enrollment.deviceId,
            mldsaSeedB64 = enrollment.mldsaSeed,
            ed25519SkB64 = enrollment.ed25519Sk,
            ckB64 = enrollment.collectionKey,
        )

        val finished = api.registerFinish(server, JSONObject().apply {
            put("username", username)
            put("upload", upload)
            put("kdf_salt", enrollment.kdfSalt)
            put("device", JSONObject().apply {
                put("device_id", enrollment.deviceId)
                put("mldsa_pk", enrollment.mldsaPk)
                put("ed25519_pk", enrollment.ed25519Pk)
                put("xwing_hpke_pk", enrollment.hpkePk)
            })
            put("enrollment_signature", JSONObject().apply {
                put("mldsa", enrollment.enrollmentMldsa)
                put("ed25519", enrollment.enrollmentEd25519)
            })
            put("key_wraps", keyWraps)
            // Hybrid recovery material, plus the opaque handle the server keys
            // recovery on so the verification keys are never disclosed up front.
            put("phrase_recovery", JSONObject().apply {
                put("mldsa_pk", enrollment.phraseMldsaPk)
                put("ed25519_pk", enrollment.phraseEd25519Pk)
                put("lookup_id", enrollment.phraseLookupId)
                put("scheme", enrollment.phraseScheme)
            })
            put("collection_id", collectionId)
            // The roster the account starts life with: this device alone, signed by
            // itself and MAC'd under the collection key. Every later roster is a
            // signed step from it, so the account has a device history the server
            // cannot add to from the moment it exists.
            put("roster", JSONObject(genesis))
            // The account carries a signed manifest from the moment it exists, so a
            // client is never asked to accept an unsigned "your vault is empty".
            put("manifest", JSONObject(
                manifestSign(
                    mldsaSeedB64 = enrollment.mldsaSeed,
                    ed25519SkB64 = enrollment.ed25519Sk,
                    context = ManifestContext(
                        collectionId = collectionId,
                        deviceId = enrollment.deviceId,
                        manifestSeq = 0uL,
                    ),
                    plan = ManifestPlan(manifestSeq = 1uL, keyEpoch = 1uL, latestRevision = 0uL),
                    entries = emptyList(),
                ).manifestJson
            ))
        })

        val state = DeviceState(
            server = server,
            username = username,
            accountId = finished.getString("account_id"),
            collectionId = collectionId,
            deviceId = enrollment.deviceId,
            kdfSalt = enrollment.kdfSalt,
            hpkeSk = enrollment.hpkeSk,
            mldsaSeed = enrollment.mldsaSeed,
            ed25519Sk = enrollment.ed25519Sk,
        )
        val session = login(state, password)
        // Pinned from the roster this device just signed, so the first roster it is
        // served has to be a signed step from one it has already checked.
        pinSealedRoster(session, genesis)
        return Registered(session = session, phrase = enrollment.phrase)
    }

    /**
     * Signs in over the three-message login.
     *
     * The server releases no OPAQUE credential response until this device has opened
     * an X-Wing-sealed challenge and signed it together with the request. That is
     * what stops somebody who can break Ristretto255 from harvesting an exchange for
     * any username and attacking the password offline.
     */
    suspend fun login(state: DeviceState, password: String): Session {
        val server = state.server

        // Step 1: a challenge sealed to this device's X-Wing key.
        val challenge = api.loginChallenge(server, state.username, state.deviceId)
        val challengeId = challenge.getString("challenge_id")

        // Step 2: open it and prove possession, which unlocks the OPAQUE response.
        val start = opaqueLoginStart(password)
        val startProof = loginStartProof(
            hpkeSkB64 = state.hpkeSk,
            challengeEncB64 = challenge.getString("challenge_enc"),
            challengeCtB64 = challenge.getString("challenge_ct"),
            challengeId = challengeId,
            username = state.username,
            deviceId = state.deviceId,
            requestB64 = start.request,
            mldsaSeedB64 = state.mldsaSeed,
            ed25519SkB64 = state.ed25519Sk,
        )
        val started = api.loginStart(server, JSONObject().apply {
            put("challenge_id", challengeId)
            put("username", state.username)
            put("device_id", state.deviceId)
            put("challenge", startProof.challenge)
            put("request", start.request)
            put("device_signature", JSONObject().apply {
                put("mldsa", startProof.mldsa)
                put("ed25519", startProof.ed25519)
            })
        })
        val loginId = started.getString("login_id")

        // Step 3: finish OPAQUE, binding the finalization to this device.
        val proof = opaqueLoginFinish(
            stateB64 = start.state,
            password = password,
            responseB64 = started.getString("response"),
            challengeB64 = startProof.challenge,
            loginId = loginId,
            username = state.username,
            deviceId = state.deviceId,
            mldsaSeedB64 = state.mldsaSeed,
            ed25519SkB64 = state.ed25519Sk,
        )
        val finished = api.loginFinish(server, JSONObject().apply {
            put("login_id", loginId)
            put("username", state.username)
            put("device_id", state.deviceId)
            put("finalization", proof.finalization)
            put("device_signature", JSONObject().apply {
                put("mldsa", proof.mldsa)
                put("ed25519", proof.ed25519)
            })
        })

        val kdfSalt = finished.optString("kdf_salt", state.kdfSalt)
        val sessionToken = finished.getString("session_token")
        val collectionKey = unwrapCk(
            password = password,
            kdfSaltB64 = kdfSalt,
            hpkeSkB64 = state.hpkeSk,
            deviceId = state.deviceId,
            wrapsJson = finished.getJSONArray("key_wraps").toString(),
        )

        return Session(
            state = state.copy(
                accountId = finished.getString("account_id"),
                collectionId = finished.getString("collection_id"),
                kdfSalt = kdfSalt,
                sessionToken = sessionToken,
            ),
            collectionKey = collectionKey,
            token = sessionToken,
            keyEpoch = finished.optLong("key_epoch", 1L).toULong(),
        ).apply {
            // The server refuses writes until the recovery's rotation happens. The
            // client has to know, because the thing to do about it is a rotation and
            // nothing else looks like a reason a save was refused.
            recoveryPending = finished.optBoolean("recovery_pending", false)
        }
    }

    /**
     * Changes the account password, re-wrapping the collection key under the new one.
     *
     * The signature covers the replacement recovery wrap as well as the new verifier.
     * Without it a stolen token could substitute key material the account holder never
     * produced and quietly destroy password-based recovery, which is the whole reason
     * account mutations stopped being authorised by session age alone.
     *
     * Returns the device state with its new salt; every session is dropped server-side,
     * so the caller must sign in again.
     */
    suspend fun changePassword(session: Session, newPassword: String): DeviceState {
        val start = opaqueRegisterStart(newPassword)
        val started = api.passwordChangeStart(session.state.server, session.token, start.request)
        val upload = opaqueRegisterFinish(start.state, newPassword, started.getString("response"))
        val wrap = wrapCkForPassword(session.collectionKey, newPassword)
        val changeId = started.getString("password_change_id")
        // The transaction doubles as the account-operation challenge, so a password
        // change stays two round trips rather than three.
        val challenge = started.getString("challenge")
        val signature = accountOpSign(
            mldsaSeedB64 = session.state.mldsaSeed,
            ed25519SkB64 = session.state.ed25519Sk,
            op = "password",
            challengeId = changeId,
            challengeB64 = challenge,
            accountId = session.state.accountId,
            deviceId = session.state.deviceId,
            payload = AccountOpPayload(
                newUsername = null,
                upload = upload,
                kdfSalt = wrap.kdfSalt,
                recoveryNonce = wrap.recoveryNonce,
                recoveryWrappedCk = wrap.recoveryWrappedCk,
                recoveryCiphersuite = wrap.recoveryCiphersuite,
            ),
        )
        api.passwordChange(session.state.server, session.token, JSONObject().apply {
            put("password_change_id", changeId)
            put("challenge", challenge)
            put("signature", JSONObject().apply {
                put("mldsa", signature.mldsa)
                put("ed25519", signature.ed25519)
            })
            put("upload", upload)
            put("kdf_salt", wrap.kdfSalt)
            put("recovery_nonce", wrap.recoveryNonce)
            put("recovery_wrapped_ck", wrap.recoveryWrappedCk)
            put("recovery_ciphersuite", wrap.recoveryCiphersuite)
        })
        return session.state.copy(kdfSalt = wrap.kdfSalt)
    }

    /**
     * Recovers an account onto a fresh device, then rotates the vault key.
     *
     * Enrolling a device does not change the key a phrase unwraps, so the phrase just
     * used — and any copy of it somebody else kept — would otherwise keep working for
     * ever. The rotation mints a new key and issues a new phrase, which the caller
     * must show to the user.
     */
    suspend fun recover(
        server: String,
        username: String,
        phrase: String,
        password: String,
    ): Recovered {
        val words = phrase.trim().lowercase().split(Regex("\\s+")).joinToString(" ")

        // The lookup id is derived from the phrase and reveals nothing on its own, so
        // the server can answer before any proof is supplied.
        val opaqueStart = opaqueRegisterStart(password)
        val started = api.recoverStart(
            server,
            username,
            phraseLookupIdB64(words),
            opaqueStart.request,
        )
        val wrap = started.getJSONObject("wrap")
        val recoveryId = started.getString("recovery_id")
        val challenge = started.getString("challenge")

        val collectionKey = unwrapPhraseCk(
            words,
            wrap.getString("hpke_enc"),
            wrap.getString("wrapped_ck"),
        )
        val device = createDevice()
        val deviceWrap = wrapCkForDevice(collectionKey, device.hpkePk)

        // The roster the account is on, checked with the key the phrase just opened.
        // A lookup that matched nothing is answered with a decoy, so this failing on
        // a mistyped phrase is the phrase being wrong rather than evidence about
        // whether the account exists.
        val collectionId = started.optString("collection_id", "")
        val servedRoster = started.optJSONObject("roster")
            ?: throw ManifestException(
                "The server sent no device roster for this account, so the devices it would " +
                    "restore access alongside cannot be checked."
            )
        if (collectionId.isBlank()) {
            throw ManifestException("The server sent no collection for this account.")
        }
        // The server serves this roster with the phrase keys stripped, because
        // handing out the phrase verification keys before a proof would help someone
        // guessing phrases. They are filled in from the phrase and then checked: the
        // MAC is keyed from the collection key the phrase wrap just opened, so a
        // roster the server made up cannot pass.
        val phraseKeys = phraseRecoveryMaterial(words)
        val filled = JSONObject(servedRoster.toString()).apply {
            put("phrase_mldsa_pk", phraseKeys.mldsaPk)
            put("phrase_ed25519_pk", phraseKeys.ed25519Pk)
        }
        val current = try {
            // The membership check core makes is "is this device listed", and a
            // recovering device is not listed yet by definition, so an existing member
            // stands in for it. What matters here is the signature and the MAC.
            rosterAcceptSealed(
                context = RosterContext(
                    collectionId = collectionId,
                    deviceId = rosterDevices(filled.toString()).firstOrNull()?.deviceId ?: "",
                    rosterSeq = 0uL,
                    rosterTranscript = "",
                ),
                ckB64 = collectionKey,
                rosterJson = filled.toString(),
            )
        } catch (t: Throwable) {
            throw ManifestException(t.message ?: "The account's device list does not verify.")
        }

        // The replacement password, and the collection-key wrap re-made under it from
        // the key the phrase just opened. The phrase proof covers both, so the server
        // cannot be handed key material the phrase holder did not produce.
        val upload = opaqueRegisterFinish(
            opaqueStart.state,
            password,
            started.getString("opaque_response"),
        )
        val passwordWrap = wrapCkForPassword(collectionKey, password)

        // The roster step that adds the recovering device, signed by the phrase: this
        // device has no enrolled signing key yet, so the phrase is the only member of
        // the current roster available to sign for it.
        val nextRoster = rosterSealPhrase(
            collectionId = collectionId,
            rosterSeq = rosterSeq(current.rosterJson) + 1uL,
            keyEpoch = rosterKeyEpoch(current.rosterJson),
            devicesJson = devicesJson(
                rosterDevices(current.rosterJson) + DevicePublic(
                    deviceId = device.deviceId,
                    mldsaPk = device.mldsaPk,
                    ed25519Pk = device.ed25519Pk,
                    xwingHpkePk = device.hpkePk,
                )
            ),
            phrase = words,
            ckB64 = collectionKey,
        )

        val finished = api.recoverFinish(server, JSONObject().apply {
            put("username", username)
            put("recovery_id", recoveryId)
            put("challenge", challenge)
            put("device", JSONObject().apply {
                put("device_id", device.deviceId)
                put("mldsa_pk", device.mldsaPk)
                put("ed25519_pk", device.ed25519Pk)
                put("xwing_hpke_pk", device.hpkePk)
            })
            put("enrollment_signature", JSONObject().apply {
                put("mldsa", device.enrollmentMldsa)
                put("ed25519", device.enrollmentEd25519)
            })
            // Hybrid proof: breaking the classical half is not enough to recover
            // somebody else's account.
            put("phrase_proof", phraseRecoveryProof(
                phrase = words,
                username = username,
                recoveryId = recoveryId,
                challengeB64 = challenge,
                deviceId = device.deviceId,
                mldsaPkB64 = device.mldsaPk,
                ed25519PkB64 = device.ed25519Pk,
                hpkePkB64 = device.hpkePk,
                uploadB64 = upload,
                kdfSaltB64 = passwordWrap.kdfSalt,
                recoveryNonceB64 = passwordWrap.recoveryNonce,
                recoveryWrappedCkB64 = passwordWrap.recoveryWrappedCk,
                recoveryCiphersuite = passwordWrap.recoveryCiphersuite,
            ).let { proof ->
                JSONObject().apply {
                    put("mldsa", proof.mldsa)
                    put("ed25519", proof.ed25519)
                }
            })
            put("wrap", JSONObject().apply {
                put("recipient_kind", "device")
                put("recipient_id", device.deviceId)
                put("hpke_enc", deviceWrap.enc)
                put("wrapped_ck", deviceWrap.wrappedCk)
                put("ciphersuite", deviceWrap.ciphersuite)
            })
            put("roster", JSONObject(nextRoster))
            put("upload", upload)
            put("kdf_salt", passwordWrap.kdfSalt)
            put("recovery_nonce", passwordWrap.recoveryNonce)
            put("recovery_wrapped_ck", passwordWrap.recoveryWrappedCk)
            put("recovery_ciphersuite", passwordWrap.recoveryCiphersuite)
        })

        val state = DeviceState(
            server = server,
            username = username,
            accountId = finished.getString("account_id"),
            collectionId = finished.getString("collection_id"),
            deviceId = device.deviceId,
            kdfSalt = passwordWrap.kdfSalt,
            hpkeSk = device.hpkeSk,
            mldsaSeed = device.mldsaSeed,
            ed25519Sk = device.ed25519Sk,
        )
        // Pinned from the roster this device signed with the phrase, so its first
        // fetch from the server has to be a step from a roster it has checked.
        val pin = rosterAcceptSealed(
            context = RosterContext(
                collectionId = state.collectionId,
                deviceId = device.deviceId,
                rosterSeq = 0uL,
                rosterTranscript = "",
            ),
            ckB64 = collectionKey,
            rosterJson = nextRoster,
        ).pin
        val session = login(
            state.copy(rosterSeq = pin.rosterSeq, rosterTranscript = pin.transcript),
            password,
        )
        // The phrase just used would otherwise keep working, and so would any copy
        // of it somebody else kept: enrolling a device does not change the key the
        // phrase unwraps. The rotation mints a fresh key and a fresh phrase, and the
        // server refuses writes until it lands.
        val rotation = VaultClient(api, session).rotate(revokeDeviceId = null, password = password)
        session.updateState(session.state.copy(kdfSalt = rotation.kdfSalt))
        return Recovered(session = session, phrase = rotation.phrase)
    }
}
