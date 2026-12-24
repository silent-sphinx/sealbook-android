package com.sealbook.app.data.storage

import android.content.Context
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.PinnedPosture
import org.json.JSONObject

class DeviceStorage(context: Context) {
    private val prefs = SealedStorage.preferences(context, "sealbook_device")

    fun load(): DeviceState? {
        val raw = prefs.getString("device", null) ?: return null
        return try {
            val j = JSONObject(raw)
            DeviceState(
                server = j.getString("server"),
                username = j.getString("username"),
                accountId = j.getString("account_id"),
                collectionId = j.getString("collection_id"),
                deviceId = j.getString("device_id"),
                hpkeSk = j.getString("hpke_sk"),
                mldsaSeed = j.getString("mldsa_seed"),
                ed25519Sk = j.getString("ed25519_sk"),
                // Absent for a device enrolled before rosters were pinned, which
                // reads as nothing pinned yet rather than as a rewind.
                rosterSeq = j.optLong("roster_seq", 0L).toULong(),
                rosterTranscript = j.optString("roster_transcript", ""),
                manifestSeq = j.optLong("manifest_seq", 0L).toULong(),
            )
        } catch (_: Exception) { null }
    }

    /** Does nothing for a device that has signed out. */
    fun save(state: DeviceState) = synchronized(lock) {
        if (!SignedOutDevice.matches(state.deviceId)) write(state)
    }

    private fun write(state: DeviceState) {
        val j = JSONObject().apply {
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
        }
        prefs.edit().putString("device", j.toString()).apply()
    }

    /** Kept apart from the device so it outlives a sign-out and precedes enrollment. */
    fun loadServer(): String? = prefs.getString("server", null)?.takeIf { it.isNotBlank() }

    fun saveServer(url: String) {
        prefs.edit().putString("server", url).apply()
    }

    /**
     * The posture a server advertised the last time this device signed in there.
     * Kept apart from the device and keyed by server, like [loadServer], so the
     * preflight can read it before any credential is sent and it survives a
     * sign-out. A server that has since weakened a pinned flag is then refused.
     */
    fun loadPosture(server: String): PinnedPosture? {
        val raw = prefs.getString("posture:$server", null) ?: return null
        return try {
            val j = JSONObject(raw)
            PinnedPosture(
                pqRequired = j.getBoolean("pq_required"),
                deviceProof = j.getBoolean("device_proof"),
            )
        } catch (_: Exception) { null }
    }

    fun savePosture(server: String, posture: PinnedPosture) {
        val j = JSONObject().apply {
            put("pq_required", posture.pqRequired)
            put("device_proof", posture.deviceProof)
        }
        prefs.edit().putString("posture:$server", j.toString()).apply()
    }

    /**
     * The SHA-256 fingerprint of the certificate this device first saw for a
     * server, kept apart from the device and keyed by server, like [loadPosture],
     * so the preflight can compare it before any credential is sent. A changed
     * certificate for the same server is then put to the user.
     *
     * Not kept for a server with a chosen CA: that CA is what is trusted, and
     * the certificates it issues, such as Caddy's internal ones, are replaced
     * within a day, which a leaf pin would refuse every time. Nor for a publicly
     * trusted certificate, for the same reason at each renewal.
     */
    fun loadCert(server: String): String? =
        if (loadCa(server) != null) null
        else prefs.getString("cert:$server", null)?.takeIf { it.isNotBlank() }

    fun saveCert(server: String, fingerprint: String) {
        if (loadCa(server) != null) return
        prefs.edit().putString("cert:$server", fingerprint).apply()
    }

    fun forgetCert(server: String) {
        prefs.edit().remove("cert:$server").apply()
    }

    /**
     * The PEM of the certificate the user chose to trust for a server, keyed by
     * server like [loadCert] so it is never trusted for a different one.
     */
    fun loadCa(server: String): String? =
        prefs.getString("ca:$server", null)?.takeIf { it.isNotBlank() }

    fun saveCa(server: String, pem: String?) {
        prefs.edit().apply { if (pem == null) remove("ca:$server") else putString("ca:$server", pem) }.apply()
    }

    /** The server this device talks to, enrolled or not. */
    fun currentServer(): String? = load()?.server ?: loadServer()

    /**
     * The record that checks a typed password against the one this device last
     * signed in with. Cleared with the device, and on a password change, which
     * would otherwise let the old password open the vault copy.
     */
    fun loadPasswordCheck(): String? = prefs.getString("password_check", null)

    /** Does nothing if [deviceId] has signed out, as sealing the check takes long enough to be overtaken. */
    fun savePasswordCheck(deviceId: String, record: String) = synchronized(lock) {
        if (!SignedOutDevice.matches(deviceId)) prefs.edit().putString("password_check", record).apply()
    }

    fun clearPasswordCheck() {
        prefs.edit().remove("password_check").apply()
    }

    /**
     * The person's name for the unlock screen, which cannot read it from the
     * vault. Null unless they asked for it there, and empty while they have no
     * name set.
     */
    fun loadLockName(): String? = prefs.getString("lock_name", null)

    /** Null stops showing a name and forgets the copy. */
    fun saveLockName(name: String?) = synchronized(lock) {
        prefs.edit().apply { if (name == null) remove("lock_name") else putString("lock_name", name) }.apply()
    }

    /** Brings the copy up to date, unless the person has not asked for one. Returns what is now kept. */
    fun updateLockName(name: String): String? = synchronized(lock) {
        val kept = loadLockName() ?: return null
        if (kept != name) saveLockName(name)
        name
    }

    fun clear() = synchronized(lock) {
        prefs.edit().remove("device").remove("password_check").remove("lock_name").apply()
    }

    private companion object {
        /** Shared, as each instance opens the same file. */
        val lock = Any()
    }
}
