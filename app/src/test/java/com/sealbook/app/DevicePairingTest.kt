package com.sealbook.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.sealbook_core.CoreDevice
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.CorePairPreview
import uniffi.sealbook_core.CoreRoster
import uniffi.sealbook_core.CoreRosterPin
import uniffi.sealbook_core.PairRefusal
import uniffi.sealbook_core.PairStatus
import uniffi.sealbook_core.RosterContext
import uniffi.sealbook_core.VerifiedRoster
import uniffi.sealbook_core.confirmationGroups
import uniffi.sealbook_core.formatConfirmation
import uniffi.sealbook_core.normalizeConfirmation
import uniffi.sealbook_core.pairApprove
import uniffi.sealbook_core.pairApprovePath
import uniffi.sealbook_core.pairJoinAccept
import uniffi.sealbook_core.pairJoinBody
import uniffi.sealbook_core.pairPath
import uniffi.sealbook_core.pairPreview
import uniffi.sealbook_core.pairStatus
import uniffi.sealbook_core.readRoster
import uniffi.sealbook_core.rosterAcceptSealed

/**
 * The shared pairing fixture, through the same core the CLI and the web client
 * run.
 *
 * Held to the same document as `sealbook-core/tests/pairing.rs` and
 * `sealbook-web/src/lib/pairingParity.test.ts`, so a pairing that differs here
 * differs from the other two clients rather than from a copy of their output.
 */
class DevicePairingTest {

    private val fixture = JSONObject(SharedFixtures.read("pairing/handshake.json"))
    private val collectionKey: String = fixture.getString("collection_key")
    private val keyEpoch: ULong = fixture.getLong("key_epoch").toULong()
    private val confirm: String = fixture.getString("confirm")
    private val joinResponse: String = fixture.getString("join_response")
    private val previewResponse: String = fixture.getString("preview_response")

    private fun deviceOf(json: JSONObject) = CoreDevice(
        deviceId = json.getString("device_id"),
        mldsaPk = json.getString("mldsa_pk"),
        ed25519Pk = json.getString("ed25519_pk"),
        xwingHpkePk = json.getString("xwing_hpke_pk"),
    )

    private val approver = fixture.getJSONObject("approver")
    private val joining = fixture.getJSONObject("joining")
    private val joiningDevice = deviceOf(joining.getJSONObject("device"))

    private val verified: VerifiedRoster = fixture.getJSONObject("verified").let { held ->
        val pin = held.getJSONObject("pin")
        val rosterJson = held.getString("roster_json")
        VerifiedRoster(
            // Read back through core rather than rebuilt from the fixture's own
            // copy, so the record this test hands core is core's own shape.
            roster = readRoster(rosterJson),
            pin = CoreRosterPin(
                rosterSeq = pin.getLong("roster_seq").toULong(),
                transcript = pin.getString("transcript"),
            ),
            rosterJson = rosterJson,
            keyCommitted = held.getBoolean("key_committed"),
        )
    }

    private val context = RosterContext(
        collectionId = fixture.getString("collection_id"),
        deviceId = approver.getJSONObject("device").getString("device_id"),
        rosterSeq = verified.pin.rosterSeq,
        rosterTranscript = verified.pin.transcript,
    )

    private fun preview(epoch: ULong = keyEpoch, body: String = previewResponse): CorePairPreview =
        pairPreview(collectionKey, epoch, verified, body)

    private fun approve(typed: String) = pairApprove(
        mldsaSeedB64 = approver.getString("mldsa_seed"),
        ed25519SkB64 = approver.getString("ed25519_sk"),
        context = context,
        ckB64 = collectionKey,
        keyEpoch = keyEpoch,
        verified = verified,
        preview = preview(),
        typed = typed,
    )

    /** The refusal core raised, by name, or what else happened. */
    private fun refusalOf(call: () -> Unit): String = try {
        call()
        "the call did not refuse"
    } catch (error: CoreException.Pair) {
        when (error.refusal) {
            is PairRefusal.NoAnchor -> "NoAnchor"
            is PairRefusal.ServerCode -> "ServerCode"
            is PairRefusal.Expired -> "Expired"
            is PairRefusal.KeyRotated -> "KeyRotated"
            is PairRefusal.AlreadyEnrolled -> "AlreadyEnrolled"
            is PairRefusal.RosterMoved -> "RosterMoved"
            is PairRefusal.TypedCode -> "TypedCode"
        }
    }

    // The one property the whole handshake rests on: each side computes the code
    // itself, so a user comparing two codes confirms the joining device's keys
    // and the device list both sides are anchored on.
    @Test
    fun `both sides compute the same code from what each is served`() {
        val joined = pairJoinAccept(joiningDevice, joinResponse)
        assertEquals(confirm, joined.confirm)
        assertEquals(confirm, preview().confirm)
        assertEquals(fixture.getString("pair_code"), joined.pairCode)
    }

    // The anchor becomes this device's pin, so its first roster fetch is checked
    // against something the user vouched for rather than against a MAC keyed
    // from a collection key the same server supplies.
    @Test
    fun `the joining device pins the anchor the code commits to`() {
        val joined = pairJoinAccept(joiningDevice, joinResponse)
        assertEquals(verified.pin.rosterSeq, joined.pin.rosterSeq)
        assertEquals(verified.pin.transcript, joined.pin.transcript)
    }

    @Test
    fun `each join response the fixture names is refused`() {
        val cases = fixture.getJSONArray("join_refusals")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            assertEquals(
                case.getString("what"),
                case.getJSONObject("refusal").getString("refusal"),
                refusalOf { pairJoinAccept(joiningDevice, case.getString("response")) },
            )
        }
    }

    @Test
    fun `each pairing request the fixture names is refused`() {
        val cases = fixture.getJSONArray("approve_refusals")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            assertEquals(
                case.getString("what"),
                case.getJSONObject("refusal").getString("refusal"),
                refusalOf {
                    preview(
                        epoch = case.getLong("held_epoch").toULong(),
                        body = case.getString("response"),
                    )
                },
            )
        }
    }

    // The typed code is compared against the one recomputed at approval time,
    // not against anything the server supplied.
    @Test
    fun `a code that is not this pairing's refuses the approval`() {
        assertEquals("TypedCode", refusalOf { approve("AAAA BBBB CCCC DDDD EEEE FFFF GG") })
    }

    @Test
    fun `the code is accepted in every form it is displayed in`() {
        for (typed in listOf(
            confirm,
            formatConfirmation(confirm),
            formatConfirmation(confirm).lowercase(),
            confirmationGroups(confirm).joinToString("-"),
        )) {
            assertEquals(typed, confirm, approve(typed).confirm)
        }
    }

    // The device-list step is what lets the joining device, and every other
    // device, accept the new one without trusting the server's list. It has to
    // verify from this device's own pin: a step it could not check is one it
    // should not have sent.
    @Test
    fun `an approval signs the list step that adds the device`() {
        val approval = approve(confirm)
        val next: CoreRoster = readRoster(approval.rosterJson)
        assertEquals(verified.roster.rosterSeq + 1uL, next.rosterSeq)
        assertEquals(verified.roster.keyEpoch, next.keyEpoch)
        assertEquals(
            verified.roster.devices.map { it.deviceId } + joiningDevice.deviceId,
            next.devices.map { it.deviceId },
        )
        assertEquals(
            next.rosterSeq,
            rosterAcceptSealed(context, collectionKey, approval.rosterJson).pin.rosterSeq,
        )
    }

    @Test
    fun `an approval sends the canonical code and a wrap for the joining device`() {
        val approval = approve(formatConfirmation(confirm))
        assertEquals(confirm, approval.confirm)
        val body = JSONObject(approval.body)
        assertEquals(confirm, body.getString("confirmation"))
        val wrap = body.getJSONObject("wrap")
        assertEquals("device", wrap.getString("recipient_kind"))
        assertEquals(joiningDevice.deviceId, wrap.getString("recipient_id"))
        assertTrue(wrap.getString("wrapped_ck").isNotEmpty())
    }

    @Test
    fun `the join request carries an enrollment signature over the new keys`() {
        val body = JSONObject(
            pairJoinBody(
                "alice",
                joiningDevice,
                joining.getString("mldsa_seed"),
                joining.getString("ed25519_sk"),
            )
        )
        assertEquals("alice", body.getString("username"))
        assertEquals(joiningDevice.deviceId, body.getJSONObject("device").getString("device_id"))
        val signature = body.getJSONObject("enrollment_signature")
        assertTrue(signature.getString("mldsa").isNotEmpty())
        assertTrue(signature.getString("ed25519").isNotEmpty())
    }

    @Test
    fun `each code the fixture names normalizes and groups the same way`() {
        val cases = fixture.getJSONArray("codes")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val typed = case.getString("typed")
            assertEquals(case.getString("normalized"), normalizeConfirmation(typed))
            assertEquals(case.getString("formatted"), formatConfirmation(typed))
            assertEquals(stringsOf(case.getJSONArray("groups")), confirmationGroups(typed))
        }
    }

    // The server matches a code on its whitespace-normalized form, so a code
    // typed with a stray double space has to resolve to the same path rather
    // than to a 404 this client reports as "expired".
    @Test
    fun `each lookup key resolves to the path the fixture names`() {
        val cases = fixture.getJSONArray("paths")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            assertEquals(case.getString("path"), pairPath(case.getString("key")))
            assertEquals(case.getString("approve_path"), pairApprovePath(case.getString("key")))
        }
    }

    // Expiry is a 404 and not a status in the body: polling on the body alone
    // waited on a pairing that was already gone.
    @Test
    fun `each poll answer the fixture names reports the same state`() {
        val cases = fixture.getJSONArray("polls")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val expected = when (case.getString("state")) {
                "Pending" -> PairStatus.PENDING
                "Ready" -> PairStatus.READY
                else -> PairStatus.EXPIRED
            }
            assertEquals(
                case.getString("what"),
                expected,
                pairStatus(case.getInt("status").toUShort(), case.getString("body")),
            )
        }
    }

    private fun stringsOf(array: JSONArray): List<String> =
        (0 until array.length()).map { array.getString(it) }
}
