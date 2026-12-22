package com.sealbook.app.sync

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.Session
import org.json.JSONObject

class SyncSessionStorage(context: Context) {
    private val prefs = EncryptedSharedPreferences.create(
        SealbookSyncConstants.SESSION_PREFS,
        MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
        context,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    /** Refused once the session's device has signed out, as work still stopping can hold the session for longer. */
    fun save(session: Session) = synchronized(lock) {
        if (!isSignedOut(session)) write(session)
    }

    /** Saves [session] over the one stored for its device, and does nothing if that has been cleared. */
    fun replace(session: Session) = synchronized(lock) {
        if (load()?.state?.deviceId == session.state.deviceId) write(session)
    }

    private fun write(session: Session) {
        val state = session.state
        val value = JSONObject().apply {
            put("server", state.server)
            put("username", state.username)
            put("account_id", state.accountId)
            put("collection_id", state.collectionId)
            put("device_id", state.deviceId)
            put("hpke_sk", state.hpkeSk)
            put("mldsa_seed", state.mldsaSeed)
            put("ed25519_sk", state.ed25519Sk)
            put("roster_seq", state.rosterSeq.toLong())
            put("roster_transcript", state.rosterTranscript)
            put("manifest_seq", state.manifestSeq.toLong())
            put("session_token", session.token)
            put("collection_key", session.collectionKey)
            put("key_epoch", session.keyEpoch.toLong())
        }.toString()
        prefs.edit().putString("session", value).apply()
    }

    fun load(): Session? {
        val raw = prefs.getString("session", null) ?: return null
        return try {
            val value = JSONObject(raw)
            val state = DeviceState(
                server = value.getString("server"),
                username = value.getString("username"),
                accountId = value.getString("account_id"),
                collectionId = value.getString("collection_id"),
                deviceId = value.getString("device_id"),
                sessionToken = value.optString("session_token"),
                hpkeSk = value.getString("hpke_sk"),
                mldsaSeed = value.getString("mldsa_seed"),
                ed25519Sk = value.getString("ed25519_sk"),
                rosterSeq = value.optLong("roster_seq", 0L).toULong(),
                rosterTranscript = value.optString("roster_transcript", ""),
                manifestSeq = value.optLong("manifest_seq", 0L).toULong()
            )
            Session(
                state,
                value.getString("collection_key"),
                value.getString("session_token"),
                keyEpoch = value.optLong("key_epoch", 1L).toULong(),
            )
        } catch (_: Throwable) {
            null
        }
    }

    fun clear() = synchronized(lock) {
        prefs.edit().remove("session").apply()
    }

    companion object {
        private val lock = Any()

        /** An enrollment always makes a new device id, so this never has to be lifted. */
        @Volatile
        private var signedOutDevice: String? = null

        fun signOut(deviceId: String) = synchronized(lock) { signedOutDevice = deviceId }

        fun isSignedOut(session: Session): Boolean = session.state.deviceId == signedOutDevice
    }
}
