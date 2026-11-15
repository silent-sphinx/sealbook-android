package com.sealbook.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import uniffi.sealbook_core.AttachmentRefusal
import uniffi.sealbook_core.AuthRefusal
import uniffi.sealbook_core.PairRefusal
import uniffi.sealbook_core.RotationRefusal
import uniffi.sealbook_core.UnreadableReason
import uniffi.sealbook_core.attachmentMessage
import uniffi.sealbook_core.authMessage
import uniffi.sealbook_core.collectionBusyMessage
import uniffi.sealbook_core.pairMessage
import uniffi.sealbook_core.recoveryPendingMessage
import uniffi.sealbook_core.rosterTooOldMessage
import uniffi.sealbook_core.rotationMessage
import uniffi.sealbook_core.wrongCollectionKeyMessage

/**
 * The shared error-sentence fixture, through the same core the web client runs.
 * Held to the same document as `sealbook-core/tests/messages.rs` and
 * `sealbook-web/src/lib/messageParity.test.ts`.
 */
class MessagePayloadTest {

    private fun sentence(error: JSONObject): String? {
        val refusal = error.optJSONObject("refusal")
        return when (error.getString("kind")) {
            "Rotation" -> rotationMessage(rotation(refusal!!))
            "Pair" -> pairMessage(pair(refusal!!))
            "Auth" -> authMessage(auth(refusal!!))
            "Attachment" -> attachmentMessage(attachment(refusal!!))
            "RosterTooOld" -> rosterTooOldMessage()
            "CollectionBusy" -> collectionBusyMessage()
            "RecoveryRotationPending" -> recoveryPendingMessage()
            "WrongCollectionKey" -> wrongCollectionKeyMessage()
            else -> null
        }
    }

    private fun rotation(refusal: JSONObject): RotationRefusal = when (refusal.getString("refusal")) {
        "RevokingSelf" -> RotationRefusal.RevokingSelf
        "NotInRoster" -> RotationRefusal.NotInRoster
        "LastDevice" -> RotationRefusal.LastDevice
        "NotEnrolled" -> RotationRefusal.NotEnrolled
        else -> RotationRefusal.Unreadable(refusal.getString("object"), UnreadableReason.KEY)
    }

    private fun pair(refusal: JSONObject): PairRefusal = when (refusal.getString("refusal")) {
        "NoAnchor" -> PairRefusal.NoAnchor
        "ServerCode" -> PairRefusal.ServerCode
        "Expired" -> PairRefusal.Expired
        "KeyRotated" -> PairRefusal.KeyRotated(refusal.getLong("held").toULong(), refusal.getLong("roster").toULong())
        "AlreadyEnrolled" -> PairRefusal.AlreadyEnrolled(refusal.getString("device"))
        "RosterMoved" -> PairRefusal.RosterMoved(refusal.getLong("joined_at").toULong(), refusal.getLong("now").toULong())
        else -> PairRefusal.TypedCode
    }

    private fun auth(refusal: JSONObject): AuthRefusal = when (refusal.getString("refusal")) {
        "Username" -> AuthRefusal.Username
        "Phrase" -> AuthRefusal.Phrase
        "PhraseMismatch" -> AuthRefusal.PhraseMismatch
        "NoRoster" -> AuthRefusal.NoRoster
        "Challenge" -> AuthRefusal.Challenge
        "CollectionMoved" -> AuthRefusal.CollectionMoved(refusal.getString("chose"), refusal.getString("served"))
        else -> AuthRefusal.NoKeyWrap
    }

    private fun attachment(refusal: JSONObject): AttachmentRefusal = when (refusal.getString("refusal")) {
        "Empty" -> AttachmentRefusal.Empty
        "TooLarge" -> AttachmentRefusal.TooLarge(refusal.getLong("size").toULong(), refusal.getLong("max").toULong())
        else -> AttachmentRefusal.MissingNonce
    }

    @Test
    fun sentencesMatchTheFixture() {
        val cases = JSONObject(SharedFixtures.read("payloads/messages.json")).getJSONArray("cases")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val want = if (case.isNull("message")) null else case.getString("message")
            assertEquals(case.getString("name"), want, sentence(case.getJSONObject("error")))
        }
    }
}
