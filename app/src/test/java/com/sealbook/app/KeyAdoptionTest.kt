package com.sealbook.app

import com.sealbook.app.data.api.ManifestException
import com.sealbook.app.data.api.SealbookApi
import com.sealbook.app.data.api.VaultClient
import com.sealbook.app.data.api.adoptKey
import com.sealbook.app.data.api.rosterSeq
import com.sealbook.app.data.api.syncRoster
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.NOTE_CONTENT_TYPE
import com.sealbook.app.data.model.Session
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.sealbook_android.HttpClient
import uniffi.sealbook_android.HttpResponse
import uniffi.sealbook_android.NoHandle
import uniffi.sealbook_android.newCollectionKey
import uniffi.sealbook_android.rosterSealDevice
import uniffi.sealbook_android.wrapCkForDevice
import uniffi.sealbook_core.CoreExportObject
import uniffi.sealbook_core.ManifestContext
import uniffi.sealbook_core.ManifestPlan
import uniffi.sealbook_core.manifestBucketsFromWhole
import uniffi.sealbook_core.manifestSign
import uniffi.sealbook_core.newDevice
import java.util.UUID

/**
 * A collection key served to this device is adopted only if the verified roster
 * commits to it. A wrap does not show who sealed it, and the server holds every
 * device's public key, so without this the server could hand a device a key of
 * its own and read everything written under it.
 */
class KeyAdoptionTest {

    private val device = newDevice()
    private val phrase = newDevice()
    private val collectionId = UUID.randomUUID().toString()
    private val genesisKey = newCollectionKey()

    private fun roster(seq: ULong, keyEpoch: ULong, key: String): String = rosterSealDevice(
        collectionId = collectionId,
        rosterSeq = seq,
        keyEpoch = keyEpoch,
        devicesJson = JSONArray().put(
            JSONObject()
                .put("device_id", device.device.deviceId)
                .put("mldsa_pk", device.device.mldsaPk)
                .put("ed25519_pk", device.device.ed25519Pk)
                .put("xwing_hpke_pk", device.device.xwingHpkePk)
        ).toString(),
        phraseMldsaPkB64 = phrase.device.mldsaPk,
        phraseEd25519PkB64 = phrase.device.ed25519Pk,
        signerDeviceId = device.device.deviceId,
        mldsaSeedB64 = device.mldsaSeed,
        ed25519SkB64 = device.ed25519Sk,
        ckB64 = key,
    )

    /** Serves the roster history from the requested pin on, and one key wrap. */
    private inner class Server : HttpClient(NoHandle) {
        val rosters = mutableListOf(JSONObject(roster(1uL, 1uL, genesisKey)))
        var wrapped: Pair<String, ULong>? = null
        var manifestEpoch = 1uL
        val asked = mutableListOf<String>()

        private fun ok(body: JSONObject) = HttpResponse(200u, body.toString())

        private fun keys(): JSONObject {
            val (key, epoch) = wrapped!!
            val wrap = wrapCkForDevice(key, device.device.xwingHpkePk, collectionId, epoch)
            return JSONObject()
                .put("key_epoch", epoch.toLong())
                .put(
                    "key_wraps",
                    JSONArray().put(
                        JSONObject()
                            .put("recipient_kind", "device")
                            .put("recipient_id", device.device.deviceId)
                            .put("hpke_enc", wrap.enc)
                            .put("wrapped_ck", wrap.wrappedCk)
                            .put("ciphersuite", wrap.ciphersuite)
                    ),
                )
        }

        private fun buckets(path: String): JSONObject {
            val plan = ManifestPlan(1uL, manifestEpoch, 0uL)
            val manifest = manifestSign(
                device.mldsaSeed,
                device.ed25519Sk,
                ManifestContext(collectionId, device.device.deviceId, 1uL),
                plan,
                emptyList(),
            ).manifestJson
            return JSONObject()
                .put("manifest", JSONObject(manifest))
                .put("buckets", manifestBucketsFromWhole(plan, emptyList()).buckets)
                .put("object_count", 0)
                .put("served", JSONArray(served(path)))
                .put("entries", JSONArray())
        }

        /** A bucket is the id's first byte, asked for as hex pairs. */
        private fun served(path: String): List<Int> =
            (Regex("buckets=([0-9a-f]*)").find(path)?.groupValues?.get(1).orEmpty())
                .chunked(2).map { it.toInt(16) }.distinct().sorted()

        override fun request(method: String, url: String, body: String?, bearer: String?): HttpResponse {
            val path = url.substringAfter("://").substringAfter("/").let { "/$it" }
            val route = path.substringBefore("?")
            asked.add("$method $route")
            return when {
                route.endsWith("/roster") -> {
                    val from = Regex("from=(\\d+)").find(path)?.groupValues?.get(1)?.toLong() ?: 0L
                    ok(JSONObject().put("rosters", JSONArray(rosters.filter { it.getLong("roster_seq") >= from })))
                }
                route.endsWith("/keys") -> ok(keys())
                route.endsWith("/manifest/buckets") -> ok(buckets(path))
                method == "PUT" -> HttpResponse(200u, JSONObject().put("revision", 1).toString())
                else -> error("no route for $method $path")
            }
        }
    }

    private val server = Server()
    private val api = SealbookApi(server)

    private val session = Session(
        state = DeviceState(
            server = "https://vault.example.com",
            username = "ada",
            accountId = UUID.randomUUID().toString(),
            collectionId = collectionId,
            deviceId = device.device.deviceId,
            hpkeSk = device.hpkeSk,
            mldsaSeed = device.mldsaSeed,
            ed25519Sk = device.ed25519Sk,
            manifestSeq = 1uL,
        ),
        collectionKey = genesisKey,
        token = "t",
        keyEpoch = 1uL,
    )

    /** Pinned on the genesis roster, then another device rotates onto [rotatedKey]. */
    private suspend fun rotatedElsewhere(rotatedKey: String) {
        syncRoster(api, session)
        server.rosters.add(JSONObject(roster(2uL, 2uL, rotatedKey)))
    }

    private fun assertUntouched() {
        assertEquals(genesisKey, session.collectionKey)
        assertEquals(1uL, session.keyEpoch)
        assertEquals(1uL, session.state.rosterSeq)
    }

    @Test
    fun aKeyTheVerifiedRosterDoesNotCommitToIsRefused() = runBlocking {
        rotatedElsewhere(newCollectionKey())
        val substituted = newCollectionKey()
        val refused = runCatching { adoptKey(api, session, substituted, 2uL, false) }.exceptionOrNull()
        assertTrue("expected a refusal, got $refused", refused is ManifestException)
        assertUntouched()
    }

    @Test
    fun aKeyForAnEpochNoVerifiedRosterHasReachedIsRefused() = runBlocking {
        syncRoster(api, session)
        val refused = runCatching { adoptKey(api, session, newCollectionKey(), 2uL, false) }.exceptionOrNull()
        assertTrue("expected a refusal, got $refused", refused is ManifestException)
        assertUntouched()
    }

    @Test
    fun theRotatedKeyIsAdoptedAndItsRosterPinned() = runBlocking {
        val rotatedKey = newCollectionKey()
        rotatedElsewhere(rotatedKey)
        val adopted = adoptKey(api, session, rotatedKey, 2uL, false)
        assertEquals(2uL, rosterSeq(adopted))
        assertEquals(rotatedKey, session.collectionKey)
        assertEquals(2uL, session.keyEpoch)
        assertEquals(2uL, session.state.rosterSeq)
        // A rotation seals the migrated marker, so the account is on the current protocol.
        assertTrue(session.rosterMigrated)
    }

    /** A roster sealed before the migration still verifies, and leaves the session owing the rotation. */
    @Test
    fun aRosterThatPredatesTheMigrationIsReported() = runBlocking {
        val legacy = JSONObject(SharedFixtures.read("rosters/legacy.json"))
        val pin = legacy.getJSONObject("pin")
        val rosters = legacy.getJSONArray("rosters")
        server.rosters.clear()
        for (index in 0 until rosters.length()) server.rosters.add(rosters.getJSONObject(index))
        val enrolledBefore = Session(
            state = session.state.copy(
                collectionId = legacy.getString("collection_id"),
                deviceId = legacy.getString("device_id"),
                rosterSeq = pin.getLong("roster_seq").toULong(),
                rosterTranscript = pin.getString("transcript"),
            ),
            collectionKey = legacy.getString("collection_key"),
            token = "t",
            keyEpoch = legacy.getLong("key_epoch").toULong(),
        )

        syncRoster(api, enrolledBefore)

        assertFalse(enrolledBefore.rosterMigrated)
    }

    @Test
    fun aWriteAcrossARotationRefusesASubstitutedWrapAndSendsNothing() = runBlocking {
        rotatedElsewhere(newCollectionKey())
        server.manifestEpoch = 2uL
        server.wrapped = newCollectionKey() to 2uL
        val note = CoreExportObject(UUID.randomUUID().toString(), NOTE_CONTENT_TYPE, "{}")
        val refused = runCatching { VaultClient(api, session).putAll(listOf(note)) }.exceptionOrNull()
        assertTrue("expected a refusal, got $refused", refused is ManifestException)
        // The pin may move: the manifest's signer is checked against the rotated
        // roster first, which is signed and needs no key.
        assertEquals(genesisKey, session.collectionKey)
        assertEquals(1uL, session.keyEpoch)
        assertTrue(server.asked.any { it.endsWith("/keys") })
        assertTrue(server.asked.none { it.startsWith("PUT") })
    }
}
