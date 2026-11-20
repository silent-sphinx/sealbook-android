package com.sealbook.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.CoreRosterPin
import uniffi.sealbook_core.RosterContext
import uniffi.sealbook_core.pinRoster
import uniffi.sealbook_core.rosterAccept
import uniffi.sealbook_core.rosterAnswersFor
import uniffi.sealbook_core.rosterRequest
import uniffi.sealbook_core.readRoster

/**
 * The shared roster chain, through the same core the CLI and the web client run.
 *
 * Alpha registers, pairs beta, then revokes it, so this covers the case nothing
 * else does: a device that was in the account and is no longer. Held to the same
 * bytes as `sealbook-core/tests/roster.rs` and
 * `sealbook-web/src/lib/rosterParity.test.ts`, so a verdict that differs here
 * differs from the other two clients rather than from a copy of their output.
 */
class RosterChainTest {

    private val fixture = JSONObject(SharedFixtures.read("rosters/chain-with-revoke.json"))
    private val collectionId: String = fixture.getString("collection_id")
    private val collectionKey: String = fixture.getString("collection_key")
    private val keyEpoch: ULong = fixture.getLong("key_epoch").toULong()
    private val alpha: String = fixture.getString("alpha_device_id")
    private val beta: String = fixture.getString("beta_device_id")
    private val rosters: JSONArray = fixture.getJSONArray("rosters")

    private fun rosterAt(seq: Long): JSONObject =
        (0 until rosters.length())
            .map { rosters.getJSONObject(it) }
            .first { it.getLong("roster_seq") == seq }

    /** Alpha pinned at [seq], or unpinned when 0. */
    private fun context(seq: Long): RosterContext {
        val transcript = if (seq == 0L) {
            ""
        } else {
            // The transcript is core's own, so the fixture does not have to carry it.
            pinnedTranscript(seq)
        }
        return RosterContext(
            collectionId = collectionId,
            deviceId = alpha,
            rosterSeq = seq.toULong(),
            rosterTranscript = transcript,
        )
    }

    private fun pinnedTranscript(seq: Long): String {
        val single = JSONObject().apply {
            put("rosters", JSONArray().put(rosterAt(seq)))
            put("floor", seq)
        }
        return rosterAccept(context(0), collectionKey, keyEpoch, single.toString()).pin.transcript
    }

    private fun served(from: Long, floor: Long): String {
        val history = JSONArray()
        for (index in 0 until rosters.length()) {
            val roster = rosters.getJSONObject(index)
            if (roster.getLong("roster_seq") >= from) history.put(roster)
        }
        return JSONObject().apply {
            put("rosters", history)
            put("floor", floor)
        }.toString()
    }

    @Test
    fun theRequestAsksFromThePinSoTheChainCanBeChecked() {
        assertEquals("/v2/collections/$collectionId/roster", rosterRequest(context(0)).path)
        assertEquals("/v2/collections/$collectionId/roster?from=2", rosterRequest(context(2)).path)
    }

    @Test
    fun aChainFromThePinEndsOnTheRosterWithTheRevokedDeviceGone() {
        val verified = rosterAccept(context(1), collectionKey, keyEpoch, served(1, 1))
        assertEquals(3uL, verified.pin.rosterSeq)
        val roster = verified.roster
        assertEquals(1, roster.devices.size)
        assertEquals(alpha, roster.devices[0].deviceId)
        assertEquals(roster, readRoster(verified.rosterJson))
    }

    @Test
    fun aHistoryThatNoLongerReachesThePinIsRosterTooOld() {
        try {
            rosterAccept(context(1), collectionKey, keyEpoch, served(2, 2))
            error("accepted a history that does not reach this device's pin")
        } catch (error: CoreException.RosterTooOld) {
            // The condition this device cannot verify its way out of.
        }
    }

    @Test
    fun theRevokedDeviceIsRefusedItsOwnAccount() {
        val asBeta = context(1).copy(deviceId = beta)
        try {
            rosterAccept(asBeta, collectionKey, keyEpoch, served(1, 1))
            error("accepted a roster that does not list this device")
        } catch (error: CoreException.Roster) {
            // Beta is in roster 2 and gone by 3, so the chain verifies and then
            // rejects the device reading it.
        }
    }

    @Test
    fun thePinMovesForwardAndNeverBack() {
        val start = context(1)
        val verified = rosterAccept(start, collectionKey, keyEpoch, served(1, 1))
        val next = pinRoster(start, verified.pin)
        assertEquals(3uL, next.rosterSeq)

        try {
            pinRoster(
                next,
                CoreRosterPin(rosterSeq = 2uL, transcript = verified.pin.transcript, manifestSeq = 0uL),
            )
            error("pinned a roster older than the one already pinned")
        } catch (error: CoreException.Roster) {
            // A pin never moves backwards.
        }
    }

    @Test
    fun aCachedRosterAnswersOnlyForASignerOfItsOwnEpoch() {
        val roster = rosterAccept(context(1), collectionKey, keyEpoch, served(1, 1)).roster
        assertTrue(rosterAnswersFor(roster, roster.keyEpoch, alpha))
        assertFalse(rosterAnswersFor(roster, roster.keyEpoch + 1uL, alpha))
        assertFalse(rosterAnswersFor(roster, roster.keyEpoch, beta))
        // A constraint left out is not checked.
        assertTrue(rosterAnswersFor(roster, null, null))
    }
}
