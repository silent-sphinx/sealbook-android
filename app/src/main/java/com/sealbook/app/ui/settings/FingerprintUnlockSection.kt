package com.sealbook.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.sealbook.app.ui.auth.BiometricAvailability
import com.sealbook.app.ui.auth.biometricAvailability
import com.sealbook.app.ui.auth.rememberBiometricLauncher
import com.sealbook.app.ui.contacts.formTextFieldColors
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.Background
import com.sealbook.app.ui.theme.Danger
import com.sealbook.app.ui.theme.Panel
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary
import com.sealbook.app.viewmodel.AuthViewModel

/**
 * Turns fingerprint unlock on and off.
 *
 * Enrolling asks for the account password and has the view model check it against the
 * server first: sign-in is OPAQUE over the password, so an unverified one would seal
 * cleanly and then fail at every unlock.
 */
@Composable
fun FingerprintUnlockSection(authViewModel: AuthViewModel) {
    val uiState by authViewModel.uiState.collectAsState()
    val biometric = uiState.biometric
    val context = LocalContext.current
    val launcher = rememberBiometricLauncher()
    var availability by remember { mutableStateOf(biometricAvailability(context)) }
    var passwordPrompt by remember { mutableStateOf(false) }

    // The user may leave to add a fingerprint in the device's own settings.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        availability = biometricAvailability(context)
    }

    LaunchedEffect(biometric.awaitingPrompt) {
        if (!biometric.awaitingPrompt) return@LaunchedEffect
        val cipher = authViewModel.biometricEnrollCipher()
        if (cipher == null) {
            authViewModel.cancelBiometricEnrollment("This device would not create a fingerprint-protected key.")
            return@LaunchedEffect
        }
        launcher.launch(
            "Enable fingerprint unlock",
            "Confirm your fingerprint to seal your password on this device.",
            cipher,
            { authViewModel.sealBiometricUnlock(it) },
            { authViewModel.cancelBiometricEnrollment(it) },
        )
    }

    SettingsSection {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Fingerprint, contentDescription = null, tint = Accent)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Fingerprint unlock", color = TextPrimary, style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    when (availability) {
                        BiometricAvailability.AVAILABLE ->
                            "Unlock this device with your fingerprint instead of typing your password. " +
                                "Your password stays sealed in this device's hardware keystore."
                        BiometricAvailability.NOT_ENROLLED ->
                            "Add a fingerprint in your device's security settings, then turn this on."
                        BiometricAvailability.UNSUPPORTED ->
                            "This device has no fingerprint sensor Sealbook can trust with a key."
                    },
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (biometric.isBusy) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Accent, strokeWidth = 2.dp)
            } else {
                Switch(
                    modifier = Modifier.semantics { contentDescription = "Fingerprint unlock" },
                    checked = biometric.isEnrolled,
                    enabled = availability.isAvailable || biometric.isEnrolled,
                    onCheckedChange = { checked ->
                        authViewModel.clearBiometricMessage()
                        if (checked) passwordPrompt = true else authViewModel.disableBiometricUnlock()
                    }
                )
            }
        }
        biometric.message?.let { message ->
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                message,
                color = if (biometric.isError) Danger else Accent,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }

    if (passwordPrompt) {
        var password by remember { mutableStateOf("") }
        AlertDialog(
            containerColor = Panel,
            onDismissRequest = { passwordPrompt = false },
            title = { Text("Confirm your password", color = TextPrimary) },
            text = {
                Column {
                    Text(
                        "Your password is sealed under your fingerprint so this device can sign in without it.",
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Account password") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = formTextFieldColors()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        passwordPrompt = false
                        authViewModel.enrollBiometricUnlock(password)
                        password = ""
                    },
                    enabled = password.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background)
                ) {
                    Text("Enable")
                }
            },
            dismissButton = {
                TextButton(onClick = { passwordPrompt = false }) {
                    Text("Cancel", color = TextMuted)
                }
            }
        )
    }
}
