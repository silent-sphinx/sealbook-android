package com.sealbook.app.data.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class ApiError(message: String) : Exception(message)

class SealbookApi(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
) {
    private val json = "application/json; charset=utf-8".toMediaType()

    private suspend fun post(url: String, body: JSONObject, token: String? = null): JSONObject =
        withContext(Dispatchers.IO) {
            val rb = body.toString().toRequestBody(json)
            val req = Request.Builder().url(url).post(rb).apply {
                token?.let { addHeader("Authorization", "Bearer $it") }
            }.build()
            val resp = client.newCall(req).execute()
            val text = resp.body?.string() ?: ""
            if (!resp.isSuccessful) {
                val err = try { JSONObject(text).optString("error", text) } catch (_: Exception) { text }
                throw ApiError(err)
            }
            JSONObject(text)
        }

    private suspend fun put(url: String, body: JSONObject, token: String): JSONObject =
        withContext(Dispatchers.IO) {
            val rb = body.toString().toRequestBody(json)
            val req = Request.Builder().url(url).put(rb)
                .addHeader("Authorization", "Bearer $token")
                .build()
            val resp = client.newCall(req).execute()
            val text = resp.body?.string() ?: ""
            if (!resp.isSuccessful) {
                val err = try { JSONObject(text).optString("error", text) } catch (_: Exception) { text }
                throw ApiError(err)
            }
            JSONObject(text)
        }

    private suspend fun get(url: String, token: String? = null): JSONObject =
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url(url).get().apply {
                token?.let { addHeader("Authorization", "Bearer $it") }
            }.build()
            val resp = client.newCall(req).execute()
            val text = resp.body?.string() ?: ""
            if (!resp.isSuccessful) {
                val err = try { JSONObject(text).optString("error", text) } catch (_: Exception) { text }
                throw ApiError(err)
            }
            JSONObject(text)
        }

    private suspend fun delete(url: String, token: String): JSONObject =
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url(url).delete()
                .addHeader("Authorization", "Bearer $token")
                .build()
            val resp = client.newCall(req).execute()
            val text = resp.body?.string() ?: ""
            if (!resp.isSuccessful) {
                val err = try { JSONObject(text).optString("error", text) } catch (_: Exception) { text }
                throw ApiError(err)
            }
            JSONObject(text)
        }

    suspend fun checkHealth(server: String): Boolean =
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url("$server/health").get().build()
            val resp = client.newCall(req).execute()
            val text = resp.body?.string()?.trim() ?: ""
            if (!resp.isSuccessful || text != "ok") {
                throw ApiError("Health check failed (${resp.code})")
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

    // -- Login --

    suspend fun loginStart(
        server: String, username: String, deviceId: String, request: String
    ): JSONObject = post("$server/v1/opaque/login/start", JSONObject().apply {
        put("username", username)
        put("device_id", deviceId)
        put("request", request)
    })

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

    suspend fun recoverStart(server: String, username: String, phraseRecoveryPk: String): JSONObject =
        post("$server/v1/recover/start", JSONObject().apply {
            put("username", username)
            put("phrase_recovery_pk", phraseRecoveryPk)
        })

    suspend fun recoverFinish(server: String, body: JSONObject): JSONObject =
        post("$server/v1/recover/finish", body)

    suspend fun passwordChangeStart(server: String, token: String, request: String): JSONObject =
        post("$server/v1/account/password/start", JSONObject().apply {
            put("request", request)
        }, token)

    suspend fun passwordChange(server: String, token: String, body: JSONObject): JSONObject =
        post("$server/v1/account/password", body, token)

    suspend fun changeUsername(server: String, token: String, newUsername: String, upload: String): JSONObject =
        post("$server/v1/account/username", JSONObject().apply {
            put("new_username", newUsername)
            put("upload", upload)
        }, token)

    suspend fun changePhrase(server: String, token: String, body: JSONObject): JSONObject =
        post("$server/v1/account/phrase", body, token)

    suspend fun deleteAccount(server: String, token: String): JSONObject =
        delete("$server/v1/account", token)

    // -- Collections --

    suspend fun listChanges(server: String, collectionId: String, token: String, after: Long = 0): JSONObject =
        get("$server/v1/collections/$collectionId/changes?after=$after", token)

    suspend fun putObject(server: String, collectionId: String, token: String, body: JSONObject): JSONObject =
        put("$server/v1/collections/$collectionId/objects", body, token)
}
