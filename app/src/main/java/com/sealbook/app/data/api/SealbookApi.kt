package com.sealbook.app.data.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import uniffi.sealbook_android.HttpClient

class ApiError(message: String, val status: Int = 0) : Exception(message) {
    /** True when another device wrote first and the request should be rebuilt. */
    val isConflict: Boolean get() = status == 409
}

/**
 * The Sealbook HTTP API, protocol `sealbook-v1`.
 *
 * Three things about its shape are load-bearing:
 *
 *  * login is three messages, because the server releases no OPAQUE credential
 *    response until the device has proved possession of its keys;
 *  * every object write carries a revision and a device-signed manifest, which is
 *    what lets a client detect a withheld or rolled-back object;
 *  * account mutations are authorised by a device signature over a server-issued
 *    challenge rather than by how recently the session was created.
 */
class SealbookApi(
    private val client: HttpClient = SealbookHttp.client()
) {
    private fun fail(text: String, status: Int): Nothing {
        val message = try {
            JSONObject(text).optString("error", text)
        } catch (_: Exception) {
            text
        }
        throw ApiError(message.ifBlank { "Request failed ($status)" }, status)
    }

    /**
     * Every request the app makes goes through here.
     *
     * The transport is Rust rather than the platform's, because the server's
     * post-quantum-only handshake is one Android's TLS stack cannot do; see
     * [SealbookHttp]. A transport failure carries the whole cause chain, since
     * the outermost layer of a refused handshake says only that a connection
     * failed.
     */
    private suspend fun send(
        method: String,
        url: String,
        body: JSONObject? = null,
        token: String? = null,
    ): String = withContext(Dispatchers.IO) {
        val response = try {
            client.request(method, url, body?.toString(), token)
        } catch (t: Throwable) {
            throw ApiError(t.message ?: "Request failed", 0)
        }
        val status = response.status.toInt()
        if (status !in 200..299) fail(response.body, status)
        response.body
    }

    private suspend fun post(url: String, body: JSONObject, token: String? = null): JSONObject =
        JSONObject(send("POST", url, body, token))

    private suspend fun put(url: String, body: JSONObject, token: String): JSONObject =
        JSONObject(send("PUT", url, body, token))

    private suspend fun get(url: String, token: String? = null): JSONObject =
        JSONObject(getRaw(url, token))

    private suspend fun getRaw(url: String, token: String? = null): String =
        send("GET", url, token = token)

    /** For a request whose body core serialized, so it is not rebuilt here. */
    private suspend fun sendRaw(
        method: String,
        url: String,
        body: String,
        token: String? = null,
    ): String = withContext(Dispatchers.IO) {
        val response = try {
            client.request(method, url, body, token)
        } catch (t: Throwable) {
            throw ApiError(t.message ?: "Request failed", 0)
        }
        val status = response.status.toInt()
        if (status !in 200..299) fail(response.body, status)
        response.body
    }

    private suspend fun delete(url: String, token: String, body: JSONObject): JSONObject =
        JSONObject(send("DELETE", url, body, token))

    suspend fun checkHealth(server: String): Boolean {
        val text = send("GET", "$server/health").trim()
        if (text != "ok") throw ApiError("Health check failed", 0)
        return true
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

    /** The body is core's: it carries the enrollment signature over the keys. */
    suspend fun pairJoin(server: String, body: String): String =
        sendRaw("POST", "$server/v1/pair/join", body)

    /**
     * The pairing as the server will show it to this caller, by the path core
     * resolved the typed code to.
     */
    suspend fun pairStatus(server: String, path: String, token: String? = null): String =
        getRaw("$server$path", token)

    /**
     * As [pairStatus], handing back the status code rather than raising on it: a
     * code that has timed out is a 404, which core reads as expiry.
     */
    suspend fun pairStatusCode(server: String, path: String): Pair<Int, String> =
        withContext(Dispatchers.IO) {
            val response = try {
                client.request("GET", "$server$path", null, null)
            } catch (t: Throwable) {
                throw ApiError(t.message ?: "Request failed", 0)
            }
            response.status.toInt() to response.body
        }

    suspend fun pairApprove(server: String, path: String, token: String, body: String): String =
        sendRaw("POST", "$server$path", body, token)

    // -- Recovery --

    /**
     * `lookup_id` is derived from the phrase and reveals nothing on its own, which
     * is why the server can answer before any proof is supplied. The verification
     * keys are never handed out.
     */
    suspend fun recoverStart(
        server: String,
        username: String,
        lookupId: String,
        opaqueRequest: String,
    ): JSONObject =
        post("$server/v1/recover/start", JSONObject().apply {
            put("username", username)
            put("lookup_id", lookupId)
            // The replacement password's OPAQUE registration starts here, so the
            // response comes back with the material the phrase proof has to cover.
            put("opaque_request", opaqueRequest)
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

    /**
     * Ends this device's session on the server.
     *
     * The token is what identifies the session, so nothing else goes in the
     * body. Locking without this leaves a usable token on the server until it
     * expires.
     */
    suspend fun revokeSession(server: String, token: String): JSONObject =
        delete("$server/v1/session", token, JSONObject())

    // -- Collections --

    /**
     * A page of the change feed.
     *
     * `snapshot` walks live objects instead of the revision log, which is what a
     * device whose watermark has fallen outside the retention window has to do: the
     * server answers `resync` rather than serving the remaining tail, since that
     * would silently skip the writes in between.
     */
    suspend fun listChanges(
        server: String,
        collectionId: String,
        token: String,
        after: Long = 0,
        limit: Int = 500,
        snapshot: Boolean = false,
    ): JSONObject =
        get(
            "$server/v1/collections/$collectionId/changes?after=$after&limit=$limit" +
                if (snapshot) "&snapshot=true" else "",
            token,
        )

    /**
     * The account's roster history from `from` on, oldest first.
     *
     * This is the signed answer to which devices exist. There is no unsigned one:
     * the server serves no device list of its own, because a list it could add to
     * is one a client must not read.
     */
    /**
     * The roster history at the server-relative [path] core asked for, as served.
     *
     * Returned unparsed: core reads the history itself, so parsing it here would
     * only be undone.
     */
    suspend fun collectionRoster(server: String, path: String, token: String): String =
        getRaw("$server$path", token)

    /** The collection key wrapped for each recipient, at the current epoch. */
    suspend fun collectionKeys(server: String, collectionId: String, token: String): JSONObject =
        get("$server/v1/collections/$collectionId/keys", token)

    /**
     * The manifest at the server-relative [path] core asked for, as served.
     *
     * Returned unparsed, like [collectionRoster]: core reads it itself, and the
     * same call serves both the whole manifest and a bucket answer because core
     * is what decides which was asked for.
     */
    suspend fun collectionManifest(server: String, path: String, token: String): String =
        getRaw("$server$path", token)

    /**
     * One page of the change feed at the server-relative [path] core asked for.
     *
     * Core decides the cursor, the page size and whether the walk reads the
     * live rows or the revision log, so there is nothing here to pass but the
     * path it produced.
     */
    suspend fun listChangesAt(server: String, path: String, token: String): JSONObject =
        get("$server$path", token)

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
