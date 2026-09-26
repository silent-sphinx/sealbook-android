package com.sealbook.app.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sealbook.app.data.api.SealbookApi
import com.sealbook.app.data.crypto.pairConfirmationCode
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.storage.DeviceStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import uniffi.sealbook_android.*

data class PairState(
    val pairId: String,
    val confirm: String,
    val username: String = "",
    val isReady: Boolean = false,
    val pendingDevice: DeviceResult? = null,
)

data class AuthUiState(
    val serverUrl: String = DEFAULT_SERVER_URL,
    val enrolledDevice: DeviceState? = null,
    val currentSession: Session? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val recoveryPhrase: String? = null,
    val pairState: PairState? = null,
    val serverCheck: ServerCheckState = ServerCheckState(),
)

data class ServerCheckState(
    val isChecking: Boolean = false,
    val isReachable: Boolean? = null,
    val message: String? = null,
)

private const val DEFAULT_SERVER_URL = "https://sealbook-api.featherback-gray.ts.net"

private fun networkErrorMessage(error: Throwable): String {
    val chain = generateSequence(error) { it.cause }.toList()
    val detail = chain.firstOrNull { !it.message.isNullOrBlank() }?.message
    val type = chain.firstOrNull()?.javaClass?.simpleName ?: "Error"
    return "$type${if (detail.isNullOrBlank()) "" else ": $detail"}"
}

class AuthViewModel(application: Application) : AndroidViewModel(application) {
    private val storage = DeviceStorage(application)
    private val api = SealbookApi()
    private val storedDevice = storage.load()

    private val _uiState = MutableStateFlow(
        AuthUiState(
            serverUrl = storedDevice?.server ?: DEFAULT_SERVER_URL,
            enrolledDevice = storedDevice
        )
    )
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    fun updateServerUrl(url: String) {
        val normalized = url.trim().removeSuffix("/")
        _uiState.update { state ->
            state.enrolledDevice?.let { device ->
                val updatedDevice = device.copy(server = normalized)
                storage.save(updatedDevice)
                state.copy(serverUrl = normalized, enrolledDevice = updatedDevice)
            } ?: state.copy(serverUrl = normalized)
        }
    }

    fun checkAndSaveServerUrl(url: String) {
        val normalized = url.trim().removeSuffix("/")
        val parsed = runCatching { Uri.parse(normalized) }.getOrNull()
        if (normalized.isBlank() || parsed?.scheme !in setOf("http", "https") || parsed?.host.isNullOrBlank()) {
            _uiState.update { it.copy(serverCheck = ServerCheckState(message = "Enter a valid http or https URL.")) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(serverCheck = ServerCheckState(isChecking = true)) }
            try {
                api.checkHealth(normalized)
                updateServerUrl(normalized)
                _uiState.update {
                    it.copy(serverCheck = ServerCheckState(isReachable = true, message = "Connection verified."))
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(serverCheck = ServerCheckState(isReachable = false, message = networkErrorMessage(t)))
                }
            }
        }
    }

    fun clearServerCheck() {
        _uiState.update { it.copy(serverCheck = ServerCheckState()) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun register(username: String, password: String) {
        val cleanUsername = username.trim()
        if (cleanUsername.isBlank() || password.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Username and password cannot be empty") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    val server = _uiState.value.serverUrl

                    // 1. OPAQUE registration start
                    val start = opaqueRegisterStart(password)
                    val started = api.registerStart(server, cleanUsername, start.request)
                    val serverResp = started.getString("response")

                    // 2. OPAQUE registration finish
                    val upload = opaqueRegisterFinish(start.state, password, serverResp)

                    // 3. Create device enrollment (ML-DSA, Ed25519, X-Wing, Argon2, phrase)
                    val enrollment = createEnrollment(password)

                    // 4. Server registration finish
                    val keyWraps = JSONArray().apply {
                        put(JSONObject().apply {
                            put("recipient_kind", "device")
                            put("recipient_id", enrollment.deviceId)
                            put("hpke_enc", enrollment.deviceEnc)
                            put("wrapped_ck", enrollment.deviceWrappedCk)
                            put("ciphersuite", enrollment.xwingCiphersuite)
                        })
                        put(JSONObject().apply {
                            put("recipient_kind", "recovery")
                            put("recipient_id", cleanUsername)
                            put("hpke_enc", enrollment.recoveryNonce)
                            put("wrapped_ck", enrollment.recoveryWrappedCk)
                            put("ciphersuite", enrollment.recoveryCiphersuite)
                        })
                        put(JSONObject().apply {
                            put("recipient_kind", "phrase")
                            put("recipient_id", cleanUsername)
                            put("hpke_enc", enrollment.phraseNonce)
                            put("wrapped_ck", enrollment.phraseWrappedCk)
                            put("ciphersuite", enrollment.phraseCiphersuite)
                        })
                    }

                    val finishBody = JSONObject().apply {
                        put("username", cleanUsername)
                        put("upload", upload)
                        put("kdf_salt", enrollment.kdfSalt)
                        put("device", JSONObject().apply {
                            put("device_id", enrollment.deviceId)
                            put("mldsa_pk", enrollment.mldsaPk)
                            put("ed25519_pk", enrollment.ed25519Pk)
                            put("xwing_hpke_pk", enrollment.hpkePk)
                        })
                        put("enrollment_signature", JSONObject().apply {
                            put("mldsa", enrollment.enrollmentMldsa)
                            put("ed25519", enrollment.enrollmentEd25519)
                        })
                        put("key_wraps", keyWraps)
                        put("phrase_recovery_pk", enrollment.phraseRecoveryPk)
                    }

                    val finished = api.registerFinish(server, finishBody)
                    val accountId = finished.getString("account_id")
                    val collectionId = finished.getString("collection_id")

                    val devState = DeviceState(
                        server = server,
                        username = username,
                        accountId = accountId,
                        collectionId = collectionId,
                        deviceId = enrollment.deviceId,
                        kdfSalt = enrollment.kdfSalt,
                        hpkeSk = enrollment.hpkeSk,
                        mldsaSeed = enrollment.mldsaSeed,
                        ed25519Sk = enrollment.ed25519Sk,
                    )

                    // 5. Initial login to acquire session token and verify unwrapping
                    val session = performLogin(devState, password)

                    // Save state to encrypted prefs
                    storage.save(devState)

                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            enrolledDevice = devState,
                            currentSession = session,
                            recoveryPhrase = enrollment.phrase
                        )
                    }
                }
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Registration failed") }
            }
        }
    }

    fun login(password: String) {
        val device = _uiState.value.enrolledDevice ?: run {
            _uiState.update { it.copy(errorMessage = "No enrolled device found") }
            return
        }

        if (password.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Password cannot be empty") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    val session = performLogin(device, password)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            currentSession = session
                        )
                    }
                }
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Authentication failed") }
            }
        }
    }

    fun startPairJoin(username: String) {
        val cleanUsername = username.trim()
        if (cleanUsername.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Username cannot be empty") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    val server = _uiState.value.serverUrl
                    val newDevice = createDevice()

                    val joinBody = JSONObject().apply {
                        put("username", cleanUsername)
                        put("device", JSONObject().apply {
                            put("device_id", newDevice.deviceId)
                            put("mldsa_pk", newDevice.mldsaPk)
                            put("ed25519_pk", newDevice.ed25519Pk)
                            put("xwing_hpke_pk", newDevice.hpkePk)
                        })
                        put("enrollment_signature", JSONObject().apply {
                            put("mldsa", newDevice.enrollmentMldsa)
                            put("ed25519", newDevice.enrollmentEd25519)
                        })
                    }

                    val joined = api.pairJoin(server, joinBody)
                    val pairId = joined.getString("pair_id")
                    val pairCode = joined.getString("pair_code")
                    val confirm = pairConfirmationCode(
                        pairId,
                        newDevice.deviceId,
                        newDevice.mldsaPk,
                        newDevice.ed25519Pk,
                        newDevice.hpkePk,
                    )
                    if (joined.getString("confirm") != confirm) {
                        throw IllegalStateException("Pairing confirmation mismatch")
                    }

                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            pairState = PairState(
                                pairId = pairCode,
                                confirm = confirm,
                                username = username,
                                isReady = false,
                                pendingDevice = newDevice
                            )
                        )
                    }

                    pollPairStatus(server, pairCode)
                }
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Pairing request failed") }
            }
        }
    }

    private fun pollPairStatus(server: String, pairId: String) {
        viewModelScope.launch {
            while (true) {
                delay(2000)
                try {
                    val status = withContext(Dispatchers.IO) {
                        api.pairStatus(server, pairId)
                    }
                    val st = status.optString("status", "")
                    if (st == "ready") {
                        _uiState.update {
                            it.copy(pairState = it.pairState?.copy(isReady = true))
                        }
                        break
                    } else if (st == "expired") {
                        _uiState.update {
                            it.copy(errorMessage = "Pairing code expired", pairState = null)
                        }
                        break
                    }
                } catch (_: Exception) {
                    // Continue polling
                }
            }
        }
    }

    fun finishPairLogin(password: String) {
        val pairState = _uiState.value.pairState ?: return
        val pendingDevice = pairState.pendingDevice ?: return
        val username = pairState.username.ifBlank { _uiState.value.enrolledDevice?.username ?: "" }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    val server = _uiState.value.serverUrl
                    val devState = DeviceState(
                        server = server,
                        username = username,
                        accountId = "",
                        collectionId = "",
                        deviceId = pendingDevice.deviceId,
                        kdfSalt = "",
                        hpkeSk = pendingDevice.hpkeSk,
                        mldsaSeed = pendingDevice.mldsaSeed,
                        ed25519Sk = pendingDevice.ed25519Sk
                    )

                    val session = performLogin(devState, password)
                    storage.save(session.state)

                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            enrolledDevice = session.state,
                            currentSession = session,
                            pairState = null
                        )
                    }
                }
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Pairing sign-in failed") }
            }
        }
    }

    fun recover(username: String, phrase: String, password: String) {
        val cleanUsername = username.trim()
        if (cleanUsername.isBlank() || phrase.isBlank() || password.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Please fill in all fields") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    val server = _uiState.value.serverUrl
                    val cleanPhrase = phrase.trim().lowercase().split(Regex("\\s+")).joinToString(" ")

                    val started = api.recoverStart(server, cleanUsername, phraseRecoveryPkB64(cleanPhrase))
                    val wrap = started.getJSONObject("wrap")
                    val hpkeEnc = wrap.getString("hpke_enc")
                    val wrappedCk = wrap.getString("wrapped_ck")
                    val recoveryId = started.getString("recovery_id")
                    val challenge = started.getString("challenge")

                    val ck = unwrapPhraseCk(cleanPhrase, hpkeEnc, wrappedCk)
                    val newDevice = createDevice()
                    val deviceWrap = wrapCkForDevice(ck, newDevice.hpkePk)

                    val finishBody = JSONObject().apply {
                        put("username", cleanUsername)
                        put(
                            "recovery_id",
                            recoveryId
                        )
                        put("challenge", challenge)
                        put("device", JSONObject().apply {
                            put("device_id", newDevice.deviceId)
                            put("mldsa_pk", newDevice.mldsaPk)
                            put("ed25519_pk", newDevice.ed25519Pk)
                            put("xwing_hpke_pk", newDevice.hpkePk)
                        })
                        put("enrollment_signature", JSONObject().apply {
                            put("mldsa", newDevice.enrollmentMldsa)
                            put("ed25519", newDevice.enrollmentEd25519)
                        })
                        put(
                            "phrase_proof",
                            phraseRecoveryProofB64(
                                cleanPhrase,
                                cleanUsername,
                                recoveryId,
                                challenge,
                                newDevice.deviceId,
                                newDevice.mldsaPk,
                                newDevice.ed25519Pk,
                                newDevice.hpkePk,
                            )
                        )
                        put("wrap", JSONObject().apply {
                            put("recipient_kind", "device")
                            put("recipient_id", newDevice.deviceId)
                            put("hpke_enc", deviceWrap.enc)
                            put("wrapped_ck", deviceWrap.wrappedCk)
                            put("ciphersuite", deviceWrap.ciphersuite)
                        })
                    }

                    val finished = api.recoverFinish(server, finishBody)
                    val accountId = finished.getString("account_id")
                    val collectionId = finished.getString("collection_id")

                    val devState = DeviceState(
                        server = server,
                        username = username,
                        accountId = accountId,
                        collectionId = collectionId,
                        deviceId = newDevice.deviceId,
                        kdfSalt = "",
                        hpkeSk = newDevice.hpkeSk,
                        mldsaSeed = newDevice.mldsaSeed,
                        ed25519Sk = newDevice.ed25519Sk,
                    )

                    val session = performLogin(devState, password)
                    storage.save(devState)

                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            enrolledDevice = devState,
                            currentSession = session
                        )
                    }
                }
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Recovery failed") }
            }
        }
    }

    private suspend fun performLogin(state: DeviceState, password: String): Session {
        val server = state.server
        val start = opaqueLoginStart(password)
        val started = api.loginStart(server, state.username, state.deviceId, start.request)

        val loginId = started.getString("login_id")
        val response = started.getString("response")
        val challengeEnc = started.getString("challenge_enc")
        val challengeCt = started.getString("challenge_ct")

        val proof = opaqueLoginFinish(
            stateB64 = start.state,
            password = password,
            responseB64 = response,
            challengeEncB64 = challengeEnc,
            challengeCtB64 = challengeCt,
            hpkeSkB64 = state.hpkeSk,
            loginId = loginId,
            username = state.username,
            deviceId = state.deviceId,
            mldsaSeedB64 = state.mldsaSeed,
            ed25519SkB64 = state.ed25519Sk,
        )

        val finishBody = JSONObject().apply {
            put("login_id", loginId)
            put("username", state.username)
            put("device_id", state.deviceId)
            put("finalization", proof.finalization)
            put("challenge", proof.challenge)
            put("device_signature", JSONObject().apply {
                put("mldsa", proof.mldsa)
                put("ed25519", proof.ed25519)
            })
        }

        val finished = api.loginFinish(server, finishBody)
        val accountId = finished.getString("account_id")
        val collectionId = finished.getString("collection_id")
        val sessionToken = finished.getString("session_token")
        val kdfSalt = finished.optString("kdf_salt", state.kdfSalt)
        val keyWraps = finished.getJSONArray("key_wraps").toString()

        val ck = unwrapCk(
            password = password,
            kdfSaltB64 = kdfSalt,
            hpkeSkB64 = state.hpkeSk,
            deviceId = state.deviceId,
            wrapsJson = keyWraps,
        )

        val updatedState = state.copy(
            accountId = accountId,
            collectionId = collectionId,
            kdfSalt = kdfSalt,
            sessionToken = sessionToken
        )

        return Session(
            state = updatedState,
            collectionKey = ck,
            token = sessionToken
        )
    }

    fun lock() {
        _uiState.update { it.copy(currentSession = null) }
    }

    fun persistPasswordChange(state: DeviceState) {
        storage.save(state)
        _uiState.update { it.copy(enrolledDevice = state, currentSession = null) }
    }

    fun resetDevice() {
        storage.clear()
        _uiState.update {
            it.copy(
                enrolledDevice = null,
                currentSession = null,
                recoveryPhrase = null,
                pairState = null,
                errorMessage = null
            )
        }
    }
}
