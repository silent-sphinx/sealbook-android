package com.sealbook.app.data.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import uniffi.sealbook_android.HttpClient
import uniffi.sealbook_android.HttpException
import uniffi.sealbook_android.ServerCertificate
import uniffi.sealbook_core.AuthRequest

class ApiError(message: String, val status: Int = 0) : Exception(message) {
    /**
     * True when the server was reached but its certificate was not accepted. That
     * is not the server being offline, so it must be shown rather than retried
     * quietly.
     */
    val isCertificateProblem: Boolean get() = status == 0 && message.orEmpty().startsWith(CERTIFICATE_PREFIX)

    /** True when no answer came from the server, so the request may work later as it is. */
    val isUnreachable: Boolean get() = status == 0 && !isCertificateProblem

    /** True when another device wrote first and the request should be rebuilt. */
    val isConflict: Boolean get() = status == 409
}

private const val CERTIFICATE_PREFIX = "Can't verify the server's certificate"

/** Wraps a transport failure, naming a rejected certificate as such. */
internal fun transportError(t: Throwable): ApiError {
    val detail = generateSequence(t) { it.cause }.mapNotNull { it.message }.joinToString(": ").ifBlank { "Request failed" }
    return if (detail.contains("certificate", ignoreCase = true)) {
        ApiError("$CERTIFICATE_PREFIX ($detail). Check the CA certificate in the server settings.", 0)
    } else {
        ApiError(t.message ?: "Request failed", 0)
    }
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
    private val injected: HttpClient? = null,
    private val publicClient: () -> HttpClient = SealbookHttp::publicClient,
) {
    // Looked up per request, since choosing a custom CA replaces the shared client.
    private val client: HttpClient get() = injected ?: SealbookHttp.client()

    private fun fail(text: String, status: Int): Nothing {
        if (status in 300..399) {
            throw ApiError("The server redirects to another address. Enter that address in the server settings.", status)
        }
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
            throw transportError(t)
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
            throw transportError(t)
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

    /** The server's self-described crypto profile, as served. */
    suspend fun cryptoProfile(server: String): String = send("GET", "$server/health/crypto")

    /**
     * The certificate seen on the last request, for the preflight to pin or
     * compare. Read right after [cryptoProfile], whose handshake captured it.
     */
    fun serverCertificate(): ServerCertificate? = client.serverCertificate()

    /**
     * The certificate [server] presents if a public authority vouches for it,
     * or null. Asks for the crypto profile, which says nothing about the
     * account, without trusting a chosen CA.
     */
    suspend fun publicCertificate(server: String): ServerCertificate? = withContext(Dispatchers.IO) {
        try {
            val probe = publicClient()
            probe.request("GET", "$server/health/crypto", null, null)
            probe.serverCertificate()?.takeIf { it.publiclyTrusted }
        } catch (_: HttpException) {
            null
        }
    }

    // -- Registration, login, recovery and account operations --

    /**
     * Sends a request core decided on and hands the answer back for core to
     * read, for every round of every auth flow. The path and the body are both
     * core's, so nothing here spells an endpoint or assembles a body.
     */
    suspend fun authPost(server: String, request: AuthRequest, token: String? = null): String =
        sendRaw("POST", "$server${request.path}", request.body, token)

    /** As [authPost], for the one auth request the server takes as a DELETE. */
    suspend fun authDelete(server: String, request: AuthRequest, token: String): String =
        sendRaw("DELETE", "$server${request.path}", request.body, token)

    // -- Pairing --

    /** The body is core's: it carries the enrollment signature and the CPace share. */
    suspend fun pairJoin(server: String, body: String): String =
        sendRaw("POST", "$server/v2/pair/join", body)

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
    suspend fun pairStatusCode(
        server: String,
        path: String,
        token: String? = null,
    ): Pair<Int, String> =
        withContext(Dispatchers.IO) {
            val response = try {
                client.request("GET", "$server$path", null, token)
            } catch (t: Throwable) {
                throw transportError(t)
            }
            response.status.toInt() to response.body
        }

    /** One of the pairing steps core built a path and body for. */
    suspend fun pairPost(server: String, path: String, token: String?, body: String): String =
        sendRaw("POST", "$server$path", body, token)

    /**
     * Ends this device's session on the server.
     *
     * The token is what identifies the session, so nothing else goes in the
     * body. Locking without this leaves a usable token on the server until it
     * expires.
     */
    suspend fun revokeSession(server: String, token: String): JSONObject =
        delete("$server/v2/session", token, JSONObject())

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
            "$server/v2/collections/$collectionId/changes?after=$after&limit=$limit" +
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
        get("$server/v2/collections/$collectionId/keys", token)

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
    /** The response as sent, for core to read the walk's facts out of. */
    suspend fun listChangesAt(server: String, path: String, token: String): String =
        getRaw("$server$path", token)

    suspend fun putObject(server: String, collectionId: String, token: String, body: JSONObject): JSONObject =
        put("$server/v2/collections/$collectionId/objects", body, token)

    suspend fun putObjects(server: String, collectionId: String, token: String, body: JSONObject): JSONObject =
        put("$server/v2/collections/$collectionId/objects/batch", body, token)

    /**
     * Replaces the collection key and re-encrypts every object under it.
     *
     * One endpoint for revoking a device, changing the recovery phrase, and
     * finishing a recovery, because each has to invalidate the old key and the work
     * is identical.
     */
    suspend fun rotate(server: String, collectionId: String, token: String, body: JSONObject): JSONObject =
        post("$server/v2/collections/$collectionId/rotate", body, token)
}
