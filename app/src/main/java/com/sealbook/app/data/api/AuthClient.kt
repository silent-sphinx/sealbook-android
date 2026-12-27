package com.sealbook.app.data.api

import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.PinnedPosture
import com.sealbook.app.data.model.Session
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.json.JSONObject
import uniffi.sealbook_android.SafetySeverity
import uniffi.sealbook_android.ServerCertificate
import uniffi.sealbook_android.serverSafetyCheck
import uniffi.sealbook_core.CoreRotationOwed
import uniffi.sealbook_core.PasswordChange
import uniffi.sealbook_core.accountChallengeRequest
import uniffi.sealbook_core.changePasswordRequest
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.changeUsernameRequest
import uniffi.sealbook_core.deleteAccountRequest
import uniffi.sealbook_core.loginAccept
import uniffi.sealbook_core.loginChallengeRequest
import uniffi.sealbook_core.loginFinishRequest
import uniffi.sealbook_core.loginStartRequest
import uniffi.sealbook_core.newDevice
import uniffi.sealbook_core.newRegistration
import uniffi.sealbook_core.normalizeUsername
import uniffi.sealbook_core.opaqueLoginStart
import uniffi.sealbook_core.opaqueRegisterStart
import uniffi.sealbook_core.opaqueRegisterUpload
import uniffi.sealbook_core.passwordChangeStartAccept
import uniffi.sealbook_core.passwordChangeStartRequest
import uniffi.sealbook_core.recoverAccept
import uniffi.sealbook_core.recoverFinishRequest
import uniffi.sealbook_core.recoverStartAccept
import uniffi.sealbook_core.recoverStartRequest
import uniffi.sealbook_core.registerAccept
import uniffi.sealbook_core.registerFinishRequest
import uniffi.sealbook_core.registerStartAccept
import uniffi.sealbook_core.registerStartRequest

/**
 * A server presented a certificate other than the one this device trusts for
 * it. Nothing identifying was sent; the person decides whether to go on.
 */
data class CertificateChange(val server: String, val fingerprint: String, val kind: Kind) {
    enum class Kind {
        /** A certificate the user chose was replaced by a publicly trusted one. */
        CHOSEN_NOW_PUBLIC,
        /** A pinned certificate was replaced by a publicly trusted one. */
        PINNED_NOW_PUBLIC,
        /** A pinned certificate was replaced by one only a non-public root vouches for. */
        PINNED_CHANGED,
    }

    /** Whether the new certificate is vouched for by a public authority. */
    val nowPublic: Boolean get() = kind != Kind.PINNED_CHANGED
}

class CertificateChangedException(val change: CertificateChange) : Exception(
    "The certificate for ${change.server} changed since this device last connected " +
        "(now ${change.fingerprint}); nothing was sent.",
)

/**
 * Registration, sign-in, recovery and account changes, all through core.
 *
 * Every decision is core's: what each round sends, which key wrap a login
 * opens, whether the collection the server names is the one the genesis roster
 * was signed over, and what this device persists afterwards. This file moves
 * bytes and stores what comes back.
 *
 * Kept out of the view model so that the parts with a protocol to get right can
 * be driven by a test on a real device, against a real server, rather than only
 * by a person tapping through the app.
 */
class AuthClient(
    private val api: SealbookApi = SealbookApi(),
    private val loadPosture: (server: String) -> PinnedPosture? = { null },
    private val savePosture: (server: String, posture: PinnedPosture) -> Unit = { _, _ -> },
    private val loadCert: (server: String) -> String? = { null },
    private val saveCert: (server: String, fingerprint: String) -> Unit = { _, _ -> },
    private val forgetCert: (server: String) -> Unit = {},
    private val hasChosenCa: (server: String) -> Boolean = { false },
) {

    data class Registered(val session: Session, val phrase: String)

    /** A completed recovery, with the replacement phrase the rotation issued. */
    data class Recovered(val session: Session, val phrase: String)

    /**
     * Checks the server's advertised crypto posture before anything identifying
     * is sent, against the posture pinned for it on a previous sign-in. A
     * blocking finding aborts the flow; softer findings are left for the caller
     * to surface. The profile reveals nothing about the account, so it is safe to
     * fetch first. Returns the posture to pin once the sign-in this guards has
     * succeeded.
     */
    private suspend fun preflight(server: String): PinnedPosture {
        val profileJson = try {
            api.cryptoProfile(server)
        } catch (error: ApiError) {
            throw movedToPublic(server, error) ?: error
        }
        val pinned = loadPosture(server)
        val verdict = serverSafetyCheck(profileJson, pinned?.pqRequired, pinned?.deviceProof)
        if (verdict.fatal) {
            val detail = verdict.findings
                .filter { it.severity == SafetySeverity.FATAL }
                .joinToString(" ") { it.message }
            throw ApiError(detail, 0)
        }
        // The profile fetch completed the handshake, so the certificate is
        // captured and checked before any credential is sent.
        api.serverCertificate()?.let { certificateChange(server, it) }?.let {
            throw CertificateChangedException(it)
        }
        return acceptedPosture(profileJson)
    }

    /**
     * A chosen CA is the only thing trusted for its server, so one that moved to
     * a public certificate is refused like any other. Tells the two apart, so
     * the person is asked about the move rather than left with a refusal.
     */
    private suspend fun movedToPublic(server: String, error: ApiError): CertificateChangedException? {
        if (!error.isCertificateProblem || !hasChosenCa(server)) return null
        val seen = api.publicCertificate(server) ?: return null
        return CertificateChangedException(
            CertificateChange(server, seen.fingerprint, CertificateChange.Kind.CHOSEN_NOW_PUBLIC),
        )
    }

    /**
     * What, if anything, the person has to confirm about [seen] before this
     * device talks to [server].
     *
     * A server the person vouched for, by choosing its certificate or by a pin,
     * that now presents a publicly trusted one is asked about rather than
     * followed: the public roots are a weaker promise than the person's own
     * choice, and a certificate mis-issued for the name would otherwise be
     * enough to step around it.
     */
    internal fun certificateChange(server: String, seen: ServerCertificate): CertificateChange? {
        if (hasChosenCa(server) && seen.publiclyTrusted) {
            return CertificateChange(server, seen.fingerprint, CertificateChange.Kind.CHOSEN_NOW_PUBLIC)
        }
        val pinned = loadCert(server) ?: return null
        if (pinned == seen.fingerprint) return null
        val kind = if (seen.publiclyTrusted) {
            CertificateChange.Kind.PINNED_NOW_PUBLIC
        } else {
            CertificateChange.Kind.PINNED_CHANGED
        }
        return CertificateChange(server, seen.fingerprint, kind)
    }

    /**
     * Pins the certificate the sign-in that just succeeded used, if it needs
     * one. A publicly trusted certificate is left to the CA system: its leaf is
     * replaced at every renewal, so a pin on it would refuse the server each
     * time. A pin left from before that rule is dropped, since the preflight
     * just saw it still matching.
     */
    internal fun pinAfterSignIn(server: String) {
        val seen = api.serverCertificate() ?: return
        when {
            seen.publiclyTrusted -> if (loadCert(server) != null) forgetCert(server)
            loadCert(server) == null -> saveCert(server, seen.fingerprint)
        }
    }

    /**
     * The posture to pin once the sign-in succeeds, read straight from the
     * profile that just cleared [preflight]. Absent flags read as not required,
     * matching the shared evaluator, so what is pinned is only ever equal to or
     * stronger than any posture already pinned.
     */
    private fun acceptedPosture(profileJson: String): PinnedPosture = try {
        val j = JSONObject(profileJson)
        PinnedPosture(
            pqRequired = j.optBoolean("tls_kx_pq_required", false),
            deviceProof = j.optBoolean("opaque_requires_device_proof", false),
        )
    } catch (_: Exception) {
        PinnedPosture(pqRequired = false, deviceProof = false)
    }

    /**
     * Registers an account and signs in.
     *
     * The phrase in the result must be shown to the user once: nothing can
     * re-derive it.
     */
    suspend fun register(server: String, username: String, password: String): Registered {
        preflight(server)
        // The device, the collection, the collection key and the phrase all
        // come from core, so this app is not the one deciding what a
        // new account is.
        val identity = account { newRegistration() }
        val opaque = account { opaqueRegisterStart(password) }
        val started = account {
            registerStartAccept(api.authPost(server, registerStartRequest(username, opaque.request)))
        }
        val upload = account { opaqueRegisterUpload(opaque.state, password, started) }
        val registering = account {
            registerFinishRequest(username, upload, identity)
        }
        val finished = api.authPost(server, registering.request)
        // Pinned on the roster this device sealed, not on one fetched back: the
        // first roster a device accepts is the only one it can anchor on
        // without either a pin or a user confirming a pairing code.
        val state = account {
            registerAccept(server, username, identity, registering.pin, finished).app()
        }
        return Registered(session = login(state, password), phrase = identity.phrase)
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
        val posture = preflight(server)
        val core = state.core()
        val opaque = account { opaqueLoginStart(password) }

        // Step 1: a challenge sealed to this device's X-Wing key.
        val challenged = api.authPost(
            server,
            account { loginChallengeRequest(core.username, core.deviceId) },
        )

        // Step 2: open it and prove possession, which unlocks the OPAQUE response.
        val starting = account { loginStartRequest(core, opaque.request, challenged) }
        val startedBody = api.authPost(server, starting.request)

        // Step 3: finish OPAQUE, binding the finalization to this device.
        val finishing = try {
            loginFinishRequest(core, opaque.state, password, starting.challenge, startedBody)
        } catch (error: CoreException) {
            throw loginFinishFailure(error)
        }
        val finished = api.authPost(server, finishing)
        val logged = account { loginAccept(core, finished) }
        // No key until the roster has vouched for it, below.
        val session = Session(
            state = logged.state.app(),
            collectionKey = "",
            token = logged.state.sessionToken.orEmpty(),
            keyEpoch = 0uL,
        )
        // Before anything reads or writes the vault: the device list is what
        // every later device-set decision is made from, and a device no longer
        // in it has been revoked and should learn so here rather than fail
        // confusingly later. It is also what proves the key login opened is the
        // account's: the server can seal a wrap of its own key to this device.
        adoptKey(api, session, logged.collectionKey, logged.keyEpoch, logged.legacyWrap)
        // The server refuses writes until the rotation happens, and the client has to
        // know, because the thing to do about it is a rotation and nothing else looks
        // like a reason a save was refused. An unmigrated roster owes it whatever the
        // server reports, so a server that left the hint off cannot keep the account
        // on the old protocol.
        session.rotationOwed = logged.rotationOwed
            ?: if (session.rosterMigrated) null else CoreRotationOwed.UPGRADE
        // Pin the accepted posture now the sign-in has succeeded, so a later
        // visit catches a server that has weakened itself. This is the single
        // funnel register and recover also reach, mirroring the native client.
        savePosture(server, posture)
        pinAfterSignIn(server)
        return session
    }

    /**
     * Checks [password] with a sign-in, and ends the session it opened, which
     * nothing else would. Returns the state to store, for the pins it moved.
     */
    suspend fun checkPassword(state: DeviceState, password: String): DeviceState {
        val session = login(state, password)
        withContext(NonCancellable) {
            try {
                api.revokeSession(state.server, session.token)
            } catch (_: Exception) {
                // The password was right all the same, and the server expires an unused token on its own.
            }
        }
        return session.state.copy(sessionToken = null)
    }

    /**
     * Asks to join [username]'s account with a freshly generated device. The
     * posture is not pinned here: the [login] that finishes the pairing does that.
     */
    suspend fun startPairing(server: String, username: String): JoinPairing {
        preflight(server)
        // One generator for every new device, whether it arrives by registering,
        // recovering or pairing, so the three cannot drift apart again.
        return pairJoin(api, server, username, account { newDevice() })
    }

    /**
     * Changes the account password. The password wraps nothing, so nothing is
     * re-wrapped: the request is the new verifier, signed so a stolen token cannot
     * substitute one.
     *
     * Signing in with the current password first is what proves the caller holds
     * it rather than only a live session token.
     *
     * Every session is dropped server-side, so the caller must sign in again.
     */
    suspend fun changePassword(
        session: Session,
        currentPassword: String,
        newPassword: String,
    ): DeviceState {
        val fresh = login(session.state, currentPassword)
        val opaque = account { opaqueRegisterStart(newPassword) }
        val started = account {
            passwordChangeStartAccept(
                api.authPost(
                    fresh.state.server,
                    passwordChangeStartRequest(opaque.request),
                    fresh.token,
                ),
            )
        }
        val upload = account {
            opaqueRegisterUpload(opaque.state, newPassword, started.opaqueResponse)
        }
        val changed: PasswordChange = account {
            changePasswordRequest(
                state = fresh.state.core(),
                uploadB64 = upload,
                started = started,
            )
        }
        api.authPost(fresh.state.server, changed.request, fresh.token)
        return fresh.state.copy(sessionToken = null)
    }

    /**
     * Renames the account, re-registering the password under the new username.
     *
     * The OPAQUE record is bound to the username, so the verifier has to be
     * registered again under the new one or the next sign-in would fail.
     * Signing in first proves the caller holds the password, and gives the
     * recent session the server requires for an account change.
     *
     * Returns the state to sign in with, since the server drops every session.
     */
    suspend fun changeUsername(
        session: Session,
        newUsername: String,
        password: String,
    ): DeviceState {
        val fresh = login(session.state, password)
        val server = fresh.state.server
        val opaque = account { opaqueRegisterStart(password) }
        val started = account {
            registerStartAccept(
                api.authPost(server, registerStartRequest(newUsername, opaque.request)),
            )
        }
        val upload = account { opaqueRegisterUpload(opaque.state, password, started) }
        val challenge = api.authPost(server, accountChallengeRequest(), fresh.token)
        api.authPost(
            server,
            account {
                changeUsernameRequest(fresh.state.core(), newUsername, upload, challenge)
            },
            fresh.token,
        )
        return fresh.state.copy(
            username = normalizeUsername(newUsername),
            sessionToken = null,
        )
    }

    /**
     * Replaces the vault key, re-encrypting everything under it, and moves
     * [session] onto the new key.
     *
     * Signs in with [password] first, since the server wants a recent session
     * for a rotation, and again once the phrase is confirmed. [revokeDeviceIds]
     * are left out of the new key wraps; empty only replaces the recovery phrase.
     *
     * [confirmPhrase] is shown the new phrase before anything is sent and throws to
     * abandon the rotation, which posts nothing. The phrase replaces the old one,
     * which stops working, so it must be held before the server commits to it.
     */
    suspend fun rotateVault(
        session: Session,
        revokeDeviceIds: List<String>,
        password: String,
        confirmPhrase: suspend (String) -> Unit,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): RotationResult {
        require(session.state.deviceId !in revokeDeviceIds) {
            "You cannot revoke the device you are signed in on."
        }
        val fresh = login(session.state, password)
        fresh.persistState = session.persistState
        // Strictly ascending, which the signature covers in order.
        val rotation = VaultClient(api, fresh)
            .rotate(revokeDeviceIds.distinct().sorted(), confirmThenSignIn(fresh, password, confirmPhrase), onProgress)
        session.adopt(fresh)
        return rotation
    }

    /**
     * [confirmPhrase], then a new token for [session]: writing the phrase down
     * can outlast the recent login the server wants for the rotation.
     *
     * Only the token is taken. The rotation is already signed over what
     * [session] holds, so anything newer is for the server to refuse.
     */
    private fun confirmThenSignIn(
        session: Session,
        password: String,
        confirmPhrase: suspend (String) -> Unit,
    ): suspend (String) -> Unit = { phrase ->
        confirmPhrase(phrase)
        try {
            val token = login(session.state, password).token
            session.token = token
            session.state = session.state.copy(sessionToken = token)
        } catch (error: ApiError) {
            // Too many sign-ins in the last minute, so the token held may still
            // be recent enough. The server decides.
            if (error.status != 429) throw error
        }
    }

    /**
     * Deletes the account and everything in it.
     *
     * Signs in with [password] first, so a session token alone cannot do it.
     */
    suspend fun deleteAccount(session: Session, password: String) {
        val fresh = login(session.state, password)
        val server = fresh.state.server
        val challenge = api.authPost(server, accountChallengeRequest(), fresh.token)
        api.authDelete(
            server,
            account { deleteAccountRequest(fresh.state.core(), challenge) },
            fresh.token,
        )
    }

    /**
     * Recovers an account onto a fresh device, then rotates the vault key.
     *
     * Enrolling a device does not change the key a phrase unwraps, so the phrase just
     * used, and any copy of it somebody else kept, would otherwise keep working for
     * ever. The rotation mints a new key and issues a new phrase, which the caller
     * must show to the user.
     */
    suspend fun recover(
        server: String,
        username: String,
        phrase: String,
        password: String,
        confirmPhrase: suspend (String) -> Unit,
    ): Recovered {
        preflight(server)
        // The replacement password's OPAQUE registration starts here, so the
        // server can answer with the evaluation this needs in the same round trip.
        val opaque = account { opaqueRegisterStart(password) }
        val started = account {
            recoverStartAccept(
                phrase,
                api.authPost(server, recoverStartRequest(username, phrase, opaque.request)),
            )
        }
        val upload = account {
            opaqueRegisterUpload(opaque.state, password, started.opaqueResponse)
        }
        val device = account { newDevice() }
        val recovering = account {
            recoverFinishRequest(username, phrase, started, device, upload)
        }
        val finished = api.authPost(server, recovering.request)
        // Pinned from the roster this device signed with the phrase, so its first
        // fetch from the server has to be a step from a roster it has checked.
        val state = account {
            recoverAccept(server, username, started, device, recovering, finished).app()
        }
        val session = login(state, password)
        // The phrase just used would otherwise keep working, and so would any copy
        // of it somebody else kept. The rotation mints a fresh key and a fresh
        // phrase, and the server refuses writes until it lands.
        val rotation = VaultClient(api, session)
            .rotate(emptyList(), confirmThenSignIn(session, password, confirmPhrase))
        return Recovered(session = session, phrase = rotation.phrase)
    }
}
