package com.sealbook.app.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sealbook.app.data.api.AuthClient
import com.sealbook.app.data.api.SealbookApi
import com.sealbook.app.data.api.VaultClient
import com.sealbook.app.data.api.signedManifestJson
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
    val serverUrl: String = "",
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

private fun networkErrorMessage(error: Throwable): String {
    val chain = generateSequence(error) { it.cause }.toList()
    val detail = chain.firstOrNull { !it.message.isNullOrBlank() }?.message
    val type = chain.firstOrNull()?.javaClass?.simpleName ?: "Error"
    return "$type${if (detail.isNullOrBlank()) "" else ": $detail"}"
}

class AuthViewModel(application: Application) : AndroidViewModel(application) {
    private val storage = DeviceStorage(application)
    private val api = SealbookApi()
    private val auth = AuthClient(api)
    private val storedDevice = storage.load()

    private val _uiState = MutableStateFlow(
        AuthUiState(
            serverUrl = storedDevice?.server ?: "",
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
                    val registered = auth.register(
                        server = _uiState.value.serverUrl,
                        username = cleanUsername,
                        password = password,
                    )
                    storage.save(registered.session.state)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            enrolledDevice = registered.session.state,
                            currentSession = registered.session,
                            recoveryPhrase = registered.phrase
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
                    val session = auth.login(device, password)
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

                    val session = auth.login(devState, password)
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
                    val recovered = auth.recover(
                        server = _uiState.value.serverUrl,
                        username = cleanUsername,
                        phrase = phrase,
                        password = password,
                    )
                    storage.save(recovered.session.state)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            enrolledDevice = recovered.session.state,
                            currentSession = recovered.session,
                            // Recovery rotates the vault key, so the phrase just used
                            // no longer works. The phrase screen shows this one.
                            recoveryPhrase = recovered.phrase
                        )
                    }
                }
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Recovery failed") }
            }
        }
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
