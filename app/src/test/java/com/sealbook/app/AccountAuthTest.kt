package com.sealbook.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.sealbook_core.AuthRequest
import uniffi.sealbook_core.CoreDevice
import uniffi.sealbook_core.CoreDeviceSecrets
import uniffi.sealbook_core.CoreDeviceState
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.PasswordChangeStarted
import uniffi.sealbook_core.RegisterIdentity
import uniffi.sealbook_core.accountChallengeRequest
import uniffi.sealbook_core.changePasswordRequest
import uniffi.sealbook_core.changeUsernameRequest
import uniffi.sealbook_core.deleteAccountRequest
import uniffi.sealbook_core.loginAccept
import uniffi.sealbook_core.loginChallengeRequest
import uniffi.sealbook_core.newDevice
import uniffi.sealbook_core.newRegistration
import uniffi.sealbook_core.normalizePhrase
import uniffi.sealbook_core.normalizeUsername
import uniffi.sealbook_core.passwordChangeStartRequest
import uniffi.sealbook_core.recoverFinishRequest
import uniffi.sealbook_core.recoverStartAccept
import uniffi.sealbook_core.recoverStartRequest
import uniffi.sealbook_core.registerAccept
import uniffi.sealbook_core.registerFinishRequest
import uniffi.sealbook_core.registerStartRequest
import java.util.Base64

/**
 * The shared authentication fixture, through the same core the CLI and the web
 * client run.
 *
 * Held to the same document as `sealbook-core/tests/auth.rs` and
 * `sealbook-web/src/lib/authParity.test.ts`, so a sign-in, a recovery or an
 * account change that differs here differs from the other two clients rather
 * than from a copy of their output.
 */
class AccountAuthTest {

    private val fixture = JSONObject(SharedFixtures.read("auth/account.json"))
    private val accountId: String = fixture.getString("account_id")
    private val collectionId: String = fixture.getString("collection_id")
    private val collectionKey: String = fixture.getString("collection_key")
    private val password: String = fixture.getString("password")
    private val phrase: String = fixture.getString("phrase")
    private val recoverStart: String = fixture.getString("recover_start")

    private fun b64(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    private fun unb64(text: String): ByteArray =
        if (text.isEmpty()) ByteArray(0) else Base64.getUrlDecoder().decode(text)

    private val device: CoreDeviceSecrets = fixture.getJSONObject("device").let { held ->
        val keys = held.getJSONObject("device")
        CoreDeviceSecrets(
            device = CoreDevice(
                deviceId = keys.getString("device_id"),
                mldsaPk = keys.getString("mldsa_pk"),
                ed25519Pk = keys.getString("ed25519_pk"),
                xwingHpkePk = keys.getString("xwing_hpke_pk"),
            ),
            hpkeSk = held.getString("hpke_sk"),
            mldsaSeed = held.getString("mldsa_seed"),
            ed25519Sk = held.getString("ed25519_sk"),
        )
    }

    private val state: CoreDeviceState = fixture.getJSONObject("state").let { held ->
        CoreDeviceState(
            server = held.getString("server"),
            username = held.getString("username"),
            accountId = held.getString("account_id"),
            collectionId = held.getString("collection_id"),
            deviceId = held.getString("device_id"),
            sessionToken = null,
            kdfSalt = bytesOf(held, "kdf_salt"),
            hpkeSk = bytesOf(held, "hpke_sk"),
            mldsaSeed = bytesOf(held, "mldsa_seed"),
            ed25519Sk = bytesOf(held, "ed25519_sk"),
            manifestSeq = held.getLong("manifest_seq").toULong(),
            rosterSeq = held.getLong("roster_seq").toULong(),
            rosterTranscript = bytesOf(held, "roster_transcript"),
        )
    }

    /** The fixture carries a device's secrets as byte arrays, as core does. */
    private fun bytesOf(held: JSONObject, name: String): ByteArray {
        val array = held.getJSONArray(name)
        return ByteArray(array.length()) { index -> array.getInt(index).toByte() }
    }

    private fun identity() = RegisterIdentity(
        device = device,
        collectionId = collectionId,
        collectionKey = collectionKey,
        kdfSalt = b64(state.kdfSalt),
        phrase = phrase,
    )

    private val challenge = JSONObject().apply {
        put("challenge_id", CHALLENGE_ID)
        put("challenge", b64(ByteArray(32) { 5 }))
    }.toString()

    private val passwordStart = PasswordChangeStarted(
        passwordChangeId = CHALLENGE_ID,
        challenge = b64(ByteArray(32) { 6 }),
        opaqueResponse = b64(byteArrayOf(1, 2, 3)),
    )

    /** The refusal core raised, by name, so a case reads as the fixture names it. */
    private fun refusalOf(call: () -> Unit): String = try {
        call()
        throw AssertionError("expected a refusal")
    } catch (error: CoreException.Auth) {
        error.refusal.javaClass.simpleName
    }

    private fun pathFor(what: String): String {
        val paths = fixture.getJSONArray("paths")
        for (index in 0 until paths.length()) {
            val entry = paths.getJSONObject(index)
            if (entry.getString("what") == what) return entry.getString("path")
        }
        throw AssertionError("no path for $what")
    }

    // -- What the user typed --

    /**
     * The server rejects a username with a space in it, so a trailing one used
     * to be "invalid username" on the CLI and the web and nothing at all here,
     * because this client trimmed it on the way past.
     */
    @Test
    fun `a username is sent as the fixture names it`() {
        val cases = fixture.getJSONArray("usernames")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val typed = case.getString("typed")
            val normalized = case.getString("normalized")
            assertEquals(typed, normalized, normalizeUsername(typed))
            val sent = try {
                JSONObject(registerStartRequest(typed, b64(byteArrayOf(1, 2))).body)
                    .getString("username")
            } catch (error: CoreException.Auth) {
                error.refusal.javaClass.simpleName
            }
            assertEquals(typed, if (case.getBoolean("refused")) "Username" else normalized, sent)
        }
    }

    /**
     * BIP-39 words are lowercase, so a phrase pasted with a capital first letter
     * is one the word list cannot match. Every spelling of the same phrase has
     * to reach the same lookup id, which is what the server matches on.
     */
    @Test
    fun `a phrase is derived from as the fixture names it`() {
        val canonical = JSONObject(recoverStartRequest("alice", phrase, b64(byteArrayOf(1, 2))).body)
            .getString("lookup_id")
        val cases = fixture.getJSONArray("phrases")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val typed = case.getString("typed")
            assertEquals(typed, case.getString("normalized"), normalizePhrase(typed))
            val lookup = try {
                JSONObject(recoverStartRequest("alice", typed, b64(byteArrayOf(1, 2))).body)
                    .getString("lookup_id")
            } catch (error: CoreException.Auth) {
                error.refusal.javaClass.simpleName
            }
            assertEquals(typed, if (case.getBoolean("refused")) "Phrase" else canonical, lookup)
        }
    }

    // -- The paths --

    @Test
    fun `every round posts where the fixture says`() {
        assertEquals(
            pathFor("register start"),
            registerStartRequest("alice", b64(byteArrayOf(1))).path,
        )
        assertEquals(
            pathFor("register finish"),
            registerFinishRequest("alice", password, b64(byteArrayOf(1)), identity()).request.path,
        )
        assertEquals(
            pathFor("login challenge"),
            loginChallengeRequest("alice", state.deviceId).path,
        )
        assertEquals(
            pathFor("recover start"),
            recoverStartRequest("alice", phrase, b64(byteArrayOf(1))).path,
        )
        assertEquals(pathFor("account challenge"), accountChallengeRequest().path)
        assertEquals(
            pathFor("password change start"),
            passwordChangeStartRequest(b64(byteArrayOf(1))).path,
        )
        assertEquals(
            pathFor("username change"),
            changeUsernameRequest(state, "bob", b64(byteArrayOf(1)), challenge).path,
        )
        assertEquals(pathFor("account delete"), deleteAccountRequest(state, challenge).path)
        assertEquals(
            pathFor("password change"),
            changePasswordRequest(
                state,
                collectionKey,
                "a new password",
                b64(byteArrayOf(1)),
                passwordStart,
            ).request.path,
        )
    }

    // -- Registering --

    @Test
    fun `registering pins the genesis roster it signed`() {
        val registering = registerFinishRequest(
            "alice",
            password,
            b64(byteArrayOf(1)),
            identity(),
        )
        val body = JSONObject(registering.request.body)
        val roster = body.getJSONObject("roster")
        assertEquals(1L, roster.getLong("roster_seq"))
        assertEquals(1L, roster.getLong("key_epoch"))
        assertEquals(1uL, registering.pin.rosterSeq)
        // One wrap the device opens, one the password opens and one the phrase
        // opens, so losing any single one of the three is survivable.
        val wraps = body.getJSONArray("key_wraps")
        assertEquals(3, wraps.length())
        assertEquals("device", wraps.getJSONObject(0).getString("recipient_kind"))
        assertEquals("recovery", wraps.getJSONObject(1).getString("recipient_kind"))
        assertEquals("phrase", wraps.getJSONObject(2).getString("recipient_kind"))
        assertEquals("alice", wraps.getJSONObject(1).getString("recipient_id"))
    }

    /**
     * The genesis roster and the first manifest are signed over the collection
     * this device chose, so an account built on a different id has nothing it
     * can check. This client used to ignore the server's answer entirely and the
     * other two used to take it.
     */
    @Test
    fun `registering refuses a collection the server substituted`() {
        val chosen = identity()
        val registering = registerFinishRequest(
            "alice",
            password,
            b64(byteArrayOf(1)),
            chosen,
        )
        val elsewhere = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"
        val served = JSONObject().apply {
            put("account_id", accountId)
            put("collection_id", elsewhere)
        }.toString()
        assertEquals(
            "CollectionMoved",
            refusalOf {
                registerAccept("https://vault.example", "alice", chosen, registering.pin, served)
            },
        )
    }

    // -- Signing in --

    @Test
    fun `a login opens the wrap the fixture names`() {
        val cases = fixture.getJSONArray("logins")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val what = case.getString("what")
            val logged = loginAccept(state, password, case.getString("body"))
            assertEquals(what, collectionKey, logged.collectionKey)
            assertEquals(what, case.getBoolean("recovery_pending"), logged.recoveryPending)
            val wraps = JSONObject(case.getString("body")).getJSONArray("key_wraps")
            var hasDevice = false
            for (wrap in 0 until wraps.length()) {
                if (wraps.getJSONObject(wrap).getString("recipient_kind") == "device") {
                    hasDevice = true
                }
            }
            assertEquals(what, case.getString("wrap"), if (hasDevice) "device" else "recovery")
        }
    }

    /**
     * A login replaces the account, collection, salt and token this device
     * holds, and leaves its own memory of the roster and the manifest alone.
     */
    @Test
    fun `a login persists what the server confirmed and nothing else`() {
        val case = fixture.getJSONArray("logins").getJSONObject(0)
        val logged = loginAccept(state, password, case.getString("body"))
        val served = JSONObject(case.getString("body"))
        assertEquals(served.getString("session_token"), logged.state.sessionToken)
        assertEquals(served.getLong("key_epoch").toULong(), logged.keyEpoch)
        assertEquals(state.rosterSeq, logged.state.rosterSeq)
        assertEquals(state.manifestSeq, logged.state.manifestSeq)
        assertEquals(state.deviceId, logged.state.deviceId)
    }

    @Test
    fun `a login with no wrap this device can open is a refusal`() {
        val served = JSONObject().apply {
            put("account_id", accountId)
            put("collection_id", collectionId)
            put("session_token", "a-token")
            put("kdf_salt", b64(state.kdfSalt))
            put("key_wraps", org.json.JSONArray())
            put("key_epoch", 1L)
        }.toString()
        assertEquals("NoKeyWrap", refusalOf { loginAccept(state, password, served) })
    }

    // -- Recovering --

    /**
     * The server serves the roster with the phrase keys stripped, so they are
     * filled in from the phrase and the MAC is then checked under the key the
     * phrase wrap opened. A roster the server made up cannot pass that.
     */
    @Test
    fun `a recovery verifies the roster under the key the phrase opened`() {
        val started = recoverStartAccept(phrase, recoverStart)
        assertEquals(collectionId, started.collectionId)
        assertEquals(collectionKey, started.collectionKey)
        assertEquals(2, started.roster.devices.size)
        assertTrue(started.roster.phraseMldsaPk.isNotEmpty())
    }

    @Test
    fun `a recovery accepts the phrase in every spelling of it`() {
        for (typed in listOf(phrase, phrase.uppercase(), phrase.replace(" ", "   "))) {
            assertEquals(typed, collectionKey, recoverStartAccept(typed, recoverStart).collectionKey)
        }
    }

    /**
     * A phrase that is not this account's is named as that, rather than reported
     * as a key or roster failure. A lookup that matched nothing gets the same
     * answer, which is what the decoy is for.
     */
    @Test
    fun `a recovery under the wrong phrase says so about the phrase`() {
        val other = newRegistration().phrase
        assertEquals("PhraseMismatch", refusalOf { recoverStartAccept(other, recoverStart) })
    }

    /** The recovering device has no enrolled key, so the phrase signs for it. */
    @Test
    fun `a recovery signs the roster step with the phrase and pins it`() {
        val started = recoverStartAccept(phrase, recoverStart)
        val joining = newDevice()
        val recovering = recoverFinishRequest(
            "alice",
            phrase,
            "a new password",
            started,
            joining,
            b64(byteArrayOf(1)),
        )
        val roster = JSONObject(recovering.request.body).getJSONObject("roster")
        assertEquals("phrase", roster.getJSONObject("signer").getString("kind"))
        assertEquals(started.roster.rosterSeq.toLong() + 1, roster.getLong("roster_seq"))
        assertEquals(
            started.roster.devices.size + 1,
            roster.getJSONArray("devices").length(),
        )
        assertEquals(roster.getLong("roster_seq").toULong(), recovering.pin.rosterSeq)
    }

    // -- Account operations --

    @Test
    fun `a rename sends the new name and a signature over it`() {
        val body = JSONObject(
            changeUsernameRequest(state, "  bob.smith ", b64(byteArrayOf(1, 2)), challenge).body,
        )
        assertEquals("bob.smith", body.getString("new_username"))
        assertEquals(CHALLENGE_ID, body.getString("challenge_id"))
        assertTrue(body.getJSONObject("signature").getString("mldsa").isNotEmpty())
    }

    /**
     * The signature covers the replacement recovery wrap as well as the new
     * verifier, so nobody holding only a token can swap in key material the
     * account holder never produced.
     */
    @Test
    fun `a password change sends a fresh wrap and signs over it`() {
        val changed = changePasswordRequest(
            state,
            collectionKey,
            "a new password",
            b64(byteArrayOf(1, 2)),
            passwordStart,
        )
        val body = JSONObject(changed.request.body)
        assertEquals(changed.kdfSalt, body.getString("kdf_salt"))
        assertNotEquals(b64(state.kdfSalt), body.getString("kdf_salt"))
        assertEquals(24, unb64(body.getString("recovery_nonce")).size)
        assertTrue(body.getJSONObject("signature").getString("mldsa").isNotEmpty())
    }

    /** Signed out there is no key to re-wrap, which is a refusal rather than a wrap of nothing. */
    @Test
    fun `a password change without the vault key is refused`() {
        val failed = try {
            changePasswordRequest(state, null, "a new password", b64(byteArrayOf(1)), passwordStart)
            null
        } catch (error: CoreException) {
            error
        }
        assertTrue(failed is CoreException.NoCollectionKey)
    }

    @Test
    fun `a deletion is signed over the server's challenge`() {
        val body = JSONObject(deleteAccountRequest(state, challenge).body)
        assertEquals(CHALLENGE_ID, body.getString("challenge_id"))
        assertTrue(body.getJSONObject("signature").getString("mldsa").isNotEmpty())
    }

    // -- The refusals --

    @Test
    fun `the refusals are what the fixture names`() {
        val cases = fixture.getJSONArray("refusals")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val body = case.getString("body")
            val named = case.getJSONObject("refusal").getString("refusal")
            val raised = when (case.getString("flow")) {
                "recover start accept" -> refusalOf { recoverStartAccept(phrase, body) }
                "login accept" -> refusalOf { loginAccept(state, password, body) }
                else -> throw AssertionError("unknown flow ${case.getString("flow")}")
            }
            assertEquals(case.getString("what"), named, raised)
        }
    }

    // -- Generation --

    /** What a host has to persist, and nothing it has to invent. */
    @Test
    fun `generation hands this client everything it must persist`() {
        val fresh = newDevice()
        assertEquals(32, unb64(fresh.mldsaSeed).size)
        assertEquals(32, unb64(fresh.ed25519Sk).size)
        assertTrue(fresh.hpkeSk.isNotEmpty())

        val registration = newRegistration()
        assertEquals(32, unb64(registration.collectionKey).size)
        assertEquals(24, registration.phrase.split(" ").size)
        // Two registrations share nothing, including the collection, which is
        // the id the genesis roster is signed over.
        assertNotEquals(newRegistration().collectionId, registration.collectionId)
    }

    /** Core names the path and the body, so nothing here spells an endpoint. */
    @Test
    fun `a request core built carries both its path and its body`() {
        val request: AuthRequest = accountChallengeRequest()
        assertTrue(request.path.startsWith("/v1/"))
        assertEquals("{}", request.body)
    }

    private companion object {
        const val CHALLENGE_ID = "cccccccc-cccc-cccc-cccc-cccccccccccc"
    }
}
