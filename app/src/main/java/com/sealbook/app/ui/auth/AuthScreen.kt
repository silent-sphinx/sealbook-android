package com.sealbook.app.ui.auth

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.R
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.AuthUiState
import javax.crypto.Cipher

@Composable
fun AuthScreen(
    uiState: AuthUiState,
    onRegister: (username: String, password: String) -> Unit,
    onLogin: (password: String) -> Unit,
    onPairJoin: (username: String) -> Unit,
    onNavigateRecover: () -> Unit,
    onOpenSettings: () -> Unit,
    onResetDevice: () -> Unit,
    biometricEnrolled: Boolean = false,
    biometricCipher: () -> Cipher? = { null },
    onBiometricUnlock: (Cipher) -> Unit = {},
    onBiometricError: (String?) -> Unit = {},
) {
    var mode by remember { mutableStateOf("register") } // "register" or "signin"
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    val stored = uiState.enrolledDevice

    val context = LocalContext.current
    val biometricLauncher = rememberBiometricLauncher()
    val fingerprintReady = stored != null &&
        biometricEnrolled &&
        remember { biometricAvailability(context) }.isAvailable
    val promptFingerprint = {
        val cipher = biometricCipher()
        // A null cipher means the platform threw the key away; the view model says so.
        if (cipher == null) onBiometricError(null)
        else biometricLauncher.launch(
            "Unlock Sealbook",
            stored?.username ?: "",
            cipher,
            onBiometricUnlock,
            onBiometricError,
        )
    }

    // Offered straight away, so an enrolled device does not have to reach for a button
    // it will always press. The password field stays right there as the fallback.
    var autoPrompted by remember { mutableStateOf(false) }
    var confirmingSignOut by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(fingerprintReady) {
        if (fingerprintReady && !autoPrompted) {
            autoPrompted = true
            // BiometricPrompt puts up a fragment, which the host has to be resumed for.
            lifecycle.withResumed { promptFingerprint() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Spacer(modifier = Modifier.height(24.dp))

            // Server Config Toggle at Top
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.End
            ) {
                IconButton(onClick = onOpenSettings) {
                    Icon(
                        Icons.Default.Settings,
                        contentDescription = "Server Settings",
                        tint = TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // AuthCard container matching web: rounded-2xl border border-line bg-panel/60 p-6
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Panel),
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Line)
            ) {
                Column(modifier = Modifier.padding(24.dp)) {

                    if (stored != null) {
                        // ---------- UNLOCK SCREEN (WHEN DEVICE IS ENROLLED) ----------
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_sealbook_logo),
                                contentDescription = "Sealbook Logo",
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column {
                                Text(
                                    text = "Sealbook",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                                Text(
                                    text = stored.username,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextMuted
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(24.dp))

                        Text(text = "Password", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            placeholder = { Text("Enter your password", color = TextMuted, fontSize = 14.sp) },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            singleLine = true,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AccentDim,
                                unfocusedBorderColor = Line,
                                focusedContainerColor = Background,
                                unfocusedContainerColor = Background,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            )
                        )

                        if (uiState.errorMessage != null) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = uiState.errorMessage ?: "",
                                color = Danger,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }

                        Spacer(modifier = Modifier.height(20.dp))

                        Button(
                            onClick = { onLogin(password) },
                            enabled = password.isNotBlank() && !uiState.isLoading,
                            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth().height(42.dp)
                        ) {
                            if (uiState.isLoading) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Background, strokeWidth = 2.dp)
                            } else {
                                Text("Unlock", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            }
                        }

                        if (fingerprintReady) {
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = promptFingerprint,
                                enabled = !uiState.isLoading,
                                shape = RoundedCornerShape(8.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Line),
                                modifier = Modifier.fillMaxWidth().height(42.dp)
                            ) {
                                Icon(
                                    Icons.Default.Fingerprint,
                                    contentDescription = null,
                                    tint = Accent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Unlock with fingerprint", color = TextPrimary, fontSize = 14.sp)
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        TextButton(
                            onClick = {
                                if (uiState.queuedChanges > 0) confirmingSignOut = true else onResetDevice()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Sign out", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                        }
                        if (confirmingSignOut) {
                            AlertDialog(
                                onDismissRequest = { confirmingSignOut = false },
                                title = { Text("Sign out of this device?") },
                                text = {
                                    Text(
                                        "${uiState.queuedChanges} change${if (uiState.queuedChanges == 1) "" else "s"} " +
                                            "made on this device have not synced and will be lost. Unlock while " +
                                            "connected to send them first."
                                    )
                                },
                                confirmButton = {
                                    TextButton(onClick = {
                                        confirmingSignOut = false
                                        onResetDevice()
                                    }) { Text("Sign out", color = Danger) }
                                },
                                dismissButton = {
                                    TextButton(onClick = { confirmingSignOut = false }) { Text("Cancel") }
                                },
                            )
                        }

                    } else {
                        // ---------- REGISTER / PAIR SCREEN ----------
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_sealbook_logo),
                                contentDescription = "Sealbook Logo",
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column {
                                Text(
                                    text = "Sealbook",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                                Text(
                                    text = if (mode == "signin") "Pair this device with a signed-in device." else "Your private contacts.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextMuted
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(20.dp))

                        // Segmented Tab Switcher matching web (bg-bg/60 p-1 rounded-lg)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Background)
                                .padding(4.dp)
                        ) {
                            Row(modifier = Modifier.fillMaxWidth()) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (mode == "register") Surface else Background)
                                        .clickable { mode = "register" }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Create account",
                                        color = if (mode == "register") TextPrimary else TextMuted,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (mode == "register") FontWeight.SemiBold else FontWeight.Normal
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (mode == "signin") Surface else Background)
                                        .clickable { mode = "signin" }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Sign in",
                                        color = if (mode == "signin") TextPrimary else TextMuted,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (mode == "signin") FontWeight.SemiBold else FontWeight.Normal
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(20.dp))

                        if (mode == "register") {
                            Text(text = "Username", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedTextField(
                                value = username,
                                onValueChange = { username = it },
                                singleLine = true,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = AccentDim,
                                    unfocusedBorderColor = Line,
                                    focusedContainerColor = Background,
                                    unfocusedContainerColor = Background,
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary
                                )
                            )

                            Spacer(modifier = Modifier.height(14.dp))

                            Text(text = "Password", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedTextField(
                                value = password,
                                onValueChange = { password = it },
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                singleLine = true,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = AccentDim,
                                    unfocusedBorderColor = Line,
                                    focusedContainerColor = Background,
                                    unfocusedContainerColor = Background,
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary
                                )
                            )

                            Spacer(modifier = Modifier.height(14.dp))

                            Text(text = "Confirm password", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedTextField(
                                value = confirmPassword,
                                onValueChange = { confirmPassword = it },
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                singleLine = true,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = AccentDim,
                                    unfocusedBorderColor = Line,
                                    focusedContainerColor = Background,
                                    unfocusedContainerColor = Background,
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary
                                )
                            )

                            if (uiState.errorMessage != null) {
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = uiState.errorMessage ?: "",
                                    color = Danger,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }

                            Spacer(modifier = Modifier.height(20.dp))

                            Button(
                                onClick = {
                                    if (password == confirmPassword) {
                                        onRegister(username, password)
                                    }
                                },
                                enabled = username.isNotBlank() && password.isNotBlank() && (password == confirmPassword) && !uiState.isLoading,
                                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth().height(42.dp)
                            ) {
                                if (uiState.isLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Background, strokeWidth = 2.dp)
                                } else {
                                    Text("Continue", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                }
                            }
                        } else {
                            // SIGN IN TAB
                            Text(text = "Username", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedTextField(
                                value = username,
                                onValueChange = { username = it },
                                singleLine = true,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = AccentDim,
                                    unfocusedBorderColor = Line,
                                    focusedContainerColor = Background,
                                    unfocusedContainerColor = Background,
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary
                                )
                            )

                            if (uiState.errorMessage != null) {
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = uiState.errorMessage ?: "",
                                    color = Danger,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }

                            Spacer(modifier = Modifier.height(20.dp))

                            Button(
                                onClick = { onPairJoin(username) },
                                enabled = username.isNotBlank() && !uiState.isLoading,
                                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth().height(42.dp)
                            ) {
                                if (uiState.isLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Background, strokeWidth = 2.dp)
                                } else {
                                    Text("Continue", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            TextButton(
                                onClick = onNavigateRecover,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("I have my recovery words", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}
