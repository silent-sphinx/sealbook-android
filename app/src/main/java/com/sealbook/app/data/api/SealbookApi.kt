package com.sealbook.app.data.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class ApiError(message: String, val status: Int = 0) : Exception(message) {
    /** True when another device wrote first and the request should be rebuilt. */
    val isConflict: Boolean get() = status == 409
}

/**
 * The Sealbook HTTP API, protocol `sealbook-v3`.
 *
 * Three things changed shape from the version this client used to speak, and all
 * three are load-bearing:
 *
 *  * login is three messages, because the server releases no OPAQUE credential
 *    response until the device has proved possession of its keys;
 *  * every object write carries a revision and a device-signed manifest, which is
 *    what lets a client detect a withheld or rolled-back object;
 *  * account mutations are authorised by a device signature over a server-issued
 *    challenge rather than by how recently the session was created.
 */
class SealbookApi(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
) {
    private val json = "application/json; charset=utf-8".toMediaType()

    private fun fail(text: String, status: Int): Nothing {
        val message = try {
            JSONObject(text).optString("error", text)
        } catch (_: Exception) {
            text
        }
        throw ApiError(message.ifBlank { "Request failed ($status)" }, status)
    }

    private suspend fun send(request: Request): String = withContext(Dispatchers.IO) {
        val response = client.newCall(request).execute()
        val text = response.body?.string() ?: ""
        if (!response.isSuccessful) fail(text, response.code)
        text
    }

    private suspend fun post(url: String, body: JSONObject, token: String? = null): JSONObject =
        JSONObject(
            send(
                Request.Builder().url(url).post(body.toString().toRequestBody(json)).apply {
                    token?.let { addHeader("Authorization", "Bearer $it") }
                }.build()
            )
        )

    private suspend fun put(url: String, body: JSONObject, token: String): JSONObject =
        JSONObject(
            send(
                Request.Builder().url(url).put(body.toString().toRequestBody(json))
                    .addHeader("Authorization", "Bearer $token")
                    .build()
            )
        )

    private suspend fun get(url: String, token: String? = null): JSONObject =
        JSONObject(getRaw(url, token))

    private suspend fun getRaw(url: String, token: String? = null): String =
        send(
            Request.Builder().url(url).get().apply {
                token?.let { addHeader("Authorization", "Bearer $it") }
            }.build()
        )

    private suspend fun delete(url: String, token: String, body: JSONObject): JSONObject =
        JSONObject(
            send(
                Request.Builder().url(url).delete(body.toString().toRequestBody(json))
                    .addHeader("Authorization", "Bearer $token")
                    .build()
            )
        )

    suspend fun checkHealth(server: String): Boolean =
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url("$server/health").get().build()
            val resp = client.newCall(req).execute()
            val text = resp.body?.string()?.trim() ?: ""
            if (!resp.isSuccessful || text != "ok") {
                throw ApiError("Health check failed (${resp.code})", resp.code)
            }
            true
        }

    // -- Registration --

    suspend fun registerStart(server: String, username: String, request: String): JSONObject =
        post("$server/v1/opaque/register/start", JSONObject().apply {
            put("username", username)
            put("request", request)
        })

    suspend fun registerFinish(server: String, body: JSONObject): JSONObject =
        post("$server/v1/opaque/register/finish", body)

    // -- Login (three messages) --

    /** Step 1: a challenge sealed to this device's X-Wing key. */
    suspend fun loginChallenge(server: String, username: String, deviceId: String): JSONObject =
        post("$server/v1/opaque/login/challenge", JSONObject().apply {
            put("username", username)
            put("device_id", deviceId)
        })

    /** Step 2: prove device possession; only then is the OPAQUE response released. */
    suspend fun loginStart(server: String, body: JSONObject): JSONObject =
        post("$server/v1/opaque/login/start", body)

    suspend fun loginFinish(server: String, body: JSONObject): JSONObject =
        post("$server/v1/opaque/login/finish", body)

    // -- Pairing --

    suspend fun pairJoin(server: String, body: JSONObject): JSONObject =
        post("$server/v1/pair/join", body)

    suspend fun pairStatus(server: String, pairCode: String, token: String? = null): JSONObject =
        get("$server/v1/pair/${pairCode.trim().split(Regex("\\s+")).joinToString("%20")}", token)

    suspend fun pairApprove(server: String, pairCode: String, token: String, body: JSONObject): JSONObject =
        post("$server/v1/pair/${pairCode.trim().split(Regex("\\s+")).joinToString("%20")}/approve", body, token)

    // -- Recovery --

    /**
     * `lookup_id` is derived from the phrase and reveals nothing on its own, which
     * is why the server can answer before any proof is supplied. The verification
     * keys are never handed out.
     */
    suspend fun recoverStart(server: String, username: String, lookupId: String): JSONObject =
        post("$server/v1/recover/start", JSONObject().apply {
            put("username", username)
            put("lookup_id", lookupId)
        })

    suspend fun recoverFinish(server: String, body: JSONObject): JSONObject =
        post("$server/v1/recover/finish", body)

    // -- Account --

    /** A single-use nonce to sign an account mutation over. */
    suspend fun accountChallenge(server: String, token: String): JSONObject =
        post("$server/v1/account/challenge", JSONObject(), token)

    suspend fun passwordChangeStart(server: String, token: String, request: String): JSONObject =
        post("$server/v1/account/password/start", JSONObject().apply {
            put("request", request)
        }, token)

    suspend fun passwordChange(server: String, token: String, body: JSONObject): JSONObject =
        post("$server/v1/account/password", body, token)

    suspend fun changeUsername(server: String, token: String, body: JSONObject): JSONObject =
        post("$server/v1/account/username", body, token)

    suspend fun deleteAccount(server: String, token: String, body: JSONObject): JSONObject =
        delete("$server/v1/account", token, body)

    suspend fun listDevices(server: String, token: String): JSONArray =
        JSONArray(getRaw("$server/v1/account/devices", token))

    // -- Collections --

    suspend fun listChanges(
        server: String,
        collectionId: String,
        token: String,
        after: Long = 0,
        limit: Int = 500,
    ): JSONObject =
        get("$server/v1/collections/$collectionId/changes?after=$after&limit=$limit", token)

    /** The collection's signed manifest and the entries it commits to. */
    suspend fun collectionManifest(server: String, collectionId: String, token: String): JSONObject =
        get("$server/v1/collections/$collectionId/manifest", token)

    suspend fun putObject(server: String, collectionId: String, token: String, body: JSONObject): JSONObject =
        put("$server/v1/collections/$collectionId/objects", body, token)

    /**
     * Replaces the collection key and re-encrypts every object under it.
     *
     * One endpoint for revoking a device, changing the recovery phrase, and
     * finishing a recovery, because each has to invalidate the old key and the work
     * is identical.
     */
    suspend fun rotate(server: String, collectionId: String, token: String, body: JSONObject): JSONObject =
        post("$server/v1/collections/$collectionId/rotate", body, token)
}
