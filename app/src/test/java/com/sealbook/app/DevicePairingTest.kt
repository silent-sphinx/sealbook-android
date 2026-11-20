package com.sealbook.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.sealbook_core.CoreDevice
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.CorePairPreview
import uniffi.sealbook_core.CorePairResponse
import uniffi.sealbook_core.CoreRosterPin
import uniffi.sealbook_core.PairApprovePoll
import uniffi.sealbook_core.PairJoinPoll
import uniffi.sealbook_core.PairRefusal
import uniffi.sealbook_core.RosterContext
import uniffi.sealbook_core.VerifiedRoster
import uniffi.sealbook_core.pairApprove
import uniffi.sealbook_core.pairApprovePath
import uniffi.sealbook_core.pairApprovePoll
import uniffi.sealbook_core.pairCancelPath
import uniffi.sealbook_core.pairConfirm
import uniffi.sealbook_core.pairConfirmPath
import uniffi.sealbook_core.pairFinish
import uniffi.sealbook_core.pairJoinAccept
import uniffi.sealbook_core.pairJoinPoll
import uniffi.sealbook_core.pairLookupPath
import uniffi.sealbook_core.pairPath
import uniffi.sealbook_core.pairPreview
import uniffi.sealbook_core.pairRespond
import uniffi.sealbook_core.pairRespondPath
import uniffi.sealbook_core.readRoster
import uniffi.sealbook_core.rosterAcceptSealed

/**
 * The shared pairing fixture, through the same core the CLI and the web client
 * run.
 *
 * Held to the same document as `sealbook-core/tests/pairing.rs` and
 * `sealbook-web/src/lib/pairingParity.test.ts`, so a pairing that differs here
 * differs from the other clients rather than from a copy of their output. The
 * fixture's CPace shares came from a seeded generator this build does not
 * expose, so where a step is random it is checked against the other side's
 * recorded half instead.
 */
/** The sequence the fixture was generated with; core's pairing tests use the same. */
private const val APPROVER_MANIFEST_SEQ = 9uL

class DevicePairingTest {

    private val fixture = JSONObject(SharedFixtures.read("pairing/handshake.json"))
    private val collectionKey: String = fixture.getString("collection_key")
    private val keyEpoch: ULong = fixture.getLong("key_epoch").toULong()
    private val username: String = fixture.getString("username")
    private val description: String = fixture.getString("description")
    private val pairId: String = fixture.getString("pair_id")
    private val started = fixture.getJSONObject("started")
    private val state: String = started.getString("state")

    private fun deviceOf(json: JSONObject) = CoreDevice(
        deviceId = json.getString("device_id"),
        mldsaPk = json.getString("mldsa_pk"),
        ed25519Pk = json.getString("ed25519_pk"),
        xwingHpkePk = json.getString("xwing_hpke_pk"),
    )

    private fun responseOf(json: JSONObject) = CorePairResponse(
        pairId = json.getString("pair_id"),
        nameplate = json.getString("nameplate"),
        device = deviceOf(json.getJSONObject("device")),
        sid = json.getString("sid"),
        joinerShare = json.getString("joiner_share"),
        approverShare = json.getString("approver_share"),
        keys = json.getString("keys"),
    )

    private fun previewOf(json: JSONObject) = CorePairPreview(
        pairId = json.getString("pair_id"),
        device = deviceOf(json.getJSONObject("device")),
        description = json.getString("description"),
        hello = json.getString("hello"),
    )

    private val approver = fixture.getJSONObject("approver")
    private val joiningDevice = deviceOf(fixture.getJSONObject("joining").getJSONObject("device"))
    private val response = responseOf(fixture.getJSONObject("responded").getJSONObject("response"))
    private val recordedPreview = previewOf(fixture.getJSONObject("preview"))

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
                manifestSeq = 0uL,
            ),
            rosterJson = rosterJson,
            keyCommitted = held.getBoolean("key_committed"),
            migrated = held.getBoolean("migrated"),
        )
    }

    private val context = RosterContext(
        collectionId = fixture.getString("collection_id"),
        deviceId = approver.getJSONObject("device").getString("device_id"),
        rosterSeq = verified.pin.rosterSeq,
        rosterTranscript = verified.pin.transcript,
    )

    private fun preview(response: CorePairResponse, body: String) =
        pairPreview(collectionKey, keyEpoch, verified, response, body)

    private fun approve(preview: CorePairPreview = recordedPreview) = pairApprove(
        mldsaSeedB64 = approver.getString("mldsa_seed"),
        ed25519SkB64 = approver.getString("ed25519_sk"),
        context = context,
        ckB64 = collectionKey,
        keyEpoch = keyEpoch,
        verified = verified,
        response = response,
        preview = preview,
        manifestSeq = APPROVER_MANIFEST_SEQ,
    )

    private fun finish(body: String) = pairFinish(state, joiningDevice, pairId, body)

    private fun withField(body: String, field: String, value: String): String =
        JSONObject(body).put(field, value).toString()

    /** The refusal core raised, by name, or what else happened. */
    private fun refusalOf(call: () -> Unit): String = try {
        call()
        "the call did not refuse"
    } catch (error: CoreException.Pair) {
        when (error.refusal) {
            is PairRefusal.Code -> "Code"
            is PairRefusal.Expired -> "Expired"
            is PairRefusal.KeyRotated -> "KeyRotated"
            is PairRefusal.AlreadyEnrolled -> "AlreadyEnrolled"
            is PairRefusal.CodeMismatch -> "CodeMismatch"
            is PairRefusal.Unverified -> "Unverified"
        }
    }

    @Test
    fun `the join answer reads as the fixture names`() {
        assertEquals(pairId, pairJoinAccept(fixture.getString("join_response")).pairId)
    }

    @Test
    fun `the approver answers for the device the server showed`() {
        val responded = pairRespond(
            collectionKey,
            keyEpoch,
            verified,
            username,
            fixture.getString("typed"),
            fixture.getString("pending_response"),
        ).response
        assertEquals(response.pairId, responded.pairId)
        assertEquals(response.nameplate, responded.nameplate)
        assertEquals(response.device, responded.device)
        assertEquals(response.sid, responded.sid)
        assertEquals(response.joinerShare, responded.joinerShare)
    }

    // The property the whole handshake rests on, across implementations: the
    // reply this build seals for the Rust approver's recorded answer opens under
    // that approver's keys, to the description it was given.
    @Test
    fun `a reply sealed here opens on the other side`() {
        val reply = JSONObject(
            pairConfirm(state, joiningDevice, pairId, fixture.getString("responded_response"), description),
        ).getString("hello")
        val opened = preview(response, withField(fixture.getString("confirmed_response"), "hello", reply))
        assertEquals(description, opened.description)
        assertEquals(joiningDevice, opened.device)
    }

    @Test
    fun `the recorded reply opens to the preview the fixture names`() {
        assertEquals(recordedPreview, preview(response, fixture.getString("confirmed_response")))
    }

    @Test
    fun `the recorded pin opens to the roster the approval signed`() {
        val expected = fixture.getJSONObject("finished")
        val pin = finish(fixture.getString("ready_response"))
        assertEquals(expected.getLong("roster_seq").toULong(), pin.rosterSeq)
        assertEquals(expected.getString("transcript"), pin.transcript)
        // The approver vouches for the manifest sequence it holds, which the
        // joiner takes as its own.
        assertEquals(APPROVER_MANIFEST_SEQ, pin.manifestSeq)
    }

    @Test
    fun `an approval seals the pin of the roster step it signs`() {
        val approval = approve()
        val sealedPin = JSONObject(approval.body).getString("sealed_pin")
        val pin = finish(withField(fixture.getString("ready_response"), "sealed_pin", sealedPin))
        val signed = rosterAcceptSealed(context, collectionKey, approval.rosterJson)
        // The roster half is what the sealed step commits to; the manifest sequence is
        // the approver's own, sealed alongside it.
        assertEquals(signed.pin.copy(manifestSeq = APPROVER_MANIFEST_SEQ), pin)
        assertTrue(signed.roster.devices.any { it.deviceId == joiningDevice.deviceId })
    }

    @Test
    fun `an approval refuses a preview the run did not open`() {
        val forged = recordedPreview.copy(hello = "A".repeat(86))
        assertEquals("CodeMismatch", refusalOf { approve(forged) })
    }

    @Test
    fun `each answer the fixture names is refused`() {
        val cases = fixture.getJSONArray("respond_refusals")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            assertEquals(
                case.getString("what"),
                case.getJSONObject("refusal").getString("refusal"),
                refusalOf {
                    pairRespond(
                        collectionKey,
                        case.getLong("held_epoch").toULong(),
                        verified,
                        username,
                        case.getString("typed"),
                        case.getString("response"),
                    )
                },
            )
        }
    }

    // A wrong secret word and keys the server swapped in look the same from
    // here: the reply does not open. That is the whole defence, so both are pinned.
    @Test
    fun `each reply the fixture names is refused`() {
        val cases = fixture.getJSONArray("preview_refusals")
        assertTrue(cases.length() > 0)
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            assertEquals(
                case.getString("what"),
                case.getJSONObject("refusal").getString("refusal"),
                refusalOf { preview(responseOf(case.getJSONObject("response")), case.getString("body")) },
            )
        }
    }

    @Test
    fun `each pin the fixture names is refused`() {
        val cases = fixture.getJSONArray("finish_refusals")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            assertEquals(
                case.getString("what"),
                case.getJSONObject("refusal").getString("refusal"),
                refusalOf { finish(case.getString("body")) },
            )
        }
    }

    @Test
    fun `the server is sent the nameplate and none of the secret words`() {
        val words = started.getString("code").split(" ")
        assertEquals(8, words.size)
        val body = started.getString("body")
        assertEquals(words.take(3).joinToString("-"), JSONObject(body).getString("nameplate"))
        for (secret in words.drop(3)) assertFalse(secret, body.contains(secret))
    }

    @Test
    fun `each code the fixture names reads as it says`() {
        val cases = fixture.getJSONArray("codes")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val typed = case.getString("typed")
            if (case.isNull("path")) {
                assertEquals(typed, case.getJSONObject("refusal").getString("refusal"), refusalOf { pairLookupPath(typed) })
            } else {
                assertEquals(typed, case.getString("path"), pairLookupPath(typed))
            }
        }
    }

    @Test
    fun `each key resolves to the paths the fixture names`() {
        val cases = fixture.getJSONArray("paths")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val key = case.getString("key")
            assertEquals(case.getString("path"), pairPath(key))
            assertEquals(case.getString("respond"), pairRespondPath(key))
            assertEquals(case.getString("confirm"), pairConfirmPath(key))
            assertEquals(case.getString("approve"), pairApprovePath(key))
            assertEquals(case.getString("cancel"), pairCancelPath(key))
        }
    }

    // Expiry is a 404 and not a status in the body, so the status code matters
    // as well as the body.
    @Test
    fun `each poll the fixture names decides as it says`() {
        val joins = fixture.getJSONArray("join_polls")
        for (index in 0 until joins.length()) {
            val case = joins.getJSONObject(index)
            val status = if (case.isNull("status")) null else case.getInt("status").toUShort()
            val decided = when (val decision = pairJoinPoll(status, case.getString("body"))) {
                PairJoinPoll.Confirm -> "Confirm"
                PairJoinPoll.Ready -> "Ready"
                PairJoinPoll.Expired -> "Expired"
                is PairJoinPoll.Wait -> "Wait ${decision.afterMs}"
            }
            assertEquals(case.getString("what"), decisionOf(case), decided)
        }
        val approves = fixture.getJSONArray("approve_polls")
        for (index in 0 until approves.length()) {
            val case = approves.getJSONObject(index)
            val status = if (case.isNull("status")) null else case.getInt("status").toUShort()
            val decided = when (val decision = pairApprovePoll(status, case.getString("body"))) {
                PairApprovePoll.Preview -> "Preview"
                PairApprovePoll.Expired -> "Expired"
                is PairApprovePoll.Wait -> "Wait ${decision.afterMs}"
            }
            assertEquals(case.getString("what"), decisionOf(case), decided)
        }
    }

    /** The fixture's decision: a bare name, or `{"Wait":{"after_ms":n}}`. */
    private fun decisionOf(case: JSONObject): String {
        val decision = case.get("decision")
        return if (decision is JSONObject) {
            "Wait ${decision.getJSONObject("Wait").getInt("after_ms")}"
        } else {
            decision.toString()
        }
    }
}
