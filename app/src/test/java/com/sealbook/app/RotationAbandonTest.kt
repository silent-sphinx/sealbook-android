package com.sealbook.app

import com.sealbook.app.data.RotationAbandoned
import com.sealbook.app.data.api.SealbookApi
import com.sealbook.app.data.api.VaultClient
import com.sealbook.app.data.api.syncRoster
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.Session
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import uniffi.sealbook_android.HttpClient
import uniffi.sealbook_android.HttpResponse
import uniffi.sealbook_android.NoHandle
import uniffi.sealbook_android.newCollectionKey
import uniffi.sealbook_android.rosterSealDevice
import uniffi.sealbook_core.ManifestContext
import uniffi.sealbook_core.ManifestPlan
import uniffi.sealbook_core.manifestSign
import uniffi.sealbook_core.newDevice
import java.util.UUID

/**
 * A rotation replaces every phrase, so the new one is held by the user before the
 * server commits to it. Abandoning at that point leaves the account exactly as it
 * was: nothing is posted and the session is not moved onto the new key.
 */
class RotationAbandonTest {

    private val device = newDevice()
    private val phrase = newDevice()
    private val collectionId = UUID.randomUUID().toString()
    private val key = newCollectionKey()

    private val genesis: String = rosterSealDevice(
        collectionId = collectionId,
        rosterSeq = 1uL,
        keyEpoch = 1uL,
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

    /** An empty vault at one manifest, and a record of every request. */
    private inner class Server : HttpClient(NoHandle) {
        val asked = mutableListOf<String>()

        private val manifest: String = manifestSign(
            device.mldsaSeed,
            device.ed25519Sk,
            ManifestContext(collectionId, device.device.deviceId, 1uL),
            ManifestPlan(1uL, 1uL, 0uL),
            emptyList(),
        ).manifestJson

        override fun request(method: String, url: String, body: String?, bearer: String?): HttpResponse {
            val path = url.substringAfter("://").substringAfter("/").let { "/$it" }
            val route = path.substringBefore("?")
            asked.add("$method $route")
            val answer = when {
                route.endsWith("/roster") -> JSONObject().put("rosters", JSONArray().put(JSONObject(genesis)))
                route.endsWith("/manifest") -> JSONObject()
                    .put("manifest", JSONObject(manifest))
                    .put("entries", JSONArray())
                    .put("latest_revision", 0)
                route.endsWith("/changes") -> JSONObject()
                    .put("latest_revision", 0)
                    .put("key_epoch", 1)
                    .put("objects", JSONArray())
                    .put("has_more", false)
                    .put("manifest", JSONObject(manifest))
                    .put("resync", false)
                    .put("tombstone_floor", 0)
                else -> error("no route for $method $path")
            }
            return HttpResponse(200u, answer.toString())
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
        collectionKey = key,
        token = "t",
        keyEpoch = 1uL,
    )

    @Test
    fun `the phrase is asked for before anything is posted, and abandoning posts nothing`() = runBlocking {
        syncRoster(api, session)
        var askedBeforeConfirm: List<String>? = null
        try {
            VaultClient(api, session).rotate(
                revokeDeviceIds = emptyList(),
                confirmPhrase = { shown ->
                    askedBeforeConfirm = server.asked.toList()
                    assertEquals(24, shown.trim().split(Regex("\\s+")).size)
                    throw RotationAbandoned()
                },
            )
            fail("the rotation was not abandoned")
        } catch (_: RotationAbandoned) {
            // The point: the phrase was shown, and the user closed it.
        }
        assertTrue("the phrase was never asked for", askedBeforeConfirm != null)
        assertFalse(server.asked.any { it.startsWith("POST") })
        assertEquals(key, session.collectionKey)
        assertEquals(1uL, session.keyEpoch)
    }
}
