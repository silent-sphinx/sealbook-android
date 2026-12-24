package com.sealbook.app.ui.auth

import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import com.sealbook.app.ui.components.BlockScreenshots
import com.sealbook.app.ui.contacts.initialsOf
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
    BlockScreenshots()
    var mode by remember { mutableStateOf("register") } // "register" or "signin"
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    val stored = uiState.enrolledDevice
    val lockName = uiState.lockName?.takeIf { it.isNotEmpty() }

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
            .accentBackdrop()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.height(12.dp))
            ServerChip(serverUrl = uiState.serverUrl, onClick = onOpenSettings)
            Spacer(modifier = Modifier.height(28.dp))

            LogoHalo(haloSize = 120.dp, logoSize = 84.dp)
            Spacer(modifier = Modifier.height(18.dp))
            Text(
                text = when {
                    stored != null -> if (lockName == null) "Welcome back" else "Welcome back, $lockName"
                    mode == "signin" -> "Sign in"
                    else -> "Create your account"
                },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = when {
                    stored != null -> "Unlock to open your vault as ${stored.username}."
                    mode == "signin" -> "Approve this device from one you are already signed in on."
                    else -> "Everything is encrypted on this device before it reaches the server."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = TextMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 320.dp),
            )
            Spacer(modifier = Modifier.height(28.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Panel),
                shape = Radius.Lg,
                border = BorderStroke(1.dp, DividerStrong)
            ) {
                Column(modifier = Modifier.padding(20.dp)) {

                    if (stored != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(Radius.Lg)
                                .background(Background)
                                .padding(12.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.size(36.dp).clip(CircleShape).background(AccentGlow)
                            ) {
                                Text(
                                    text = initialsOf(lockName ?: stored.username),
                                    color = Accent,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = lockName ?: stored.username,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = TextPrimary,
                            )
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                        PasswordField(
                            value = password,
                            onValueChange = { password = it },
                            label = "Password",
                            imeAction = ImeAction.Go,
                            onAction = { if (password.isNotBlank() && !uiState.isLoading) onLogin(password) },
                        )

                        uiState.errorMessage?.let {
                            Spacer(modifier = Modifier.height(12.dp))
                            AuthErrorBanner(it)
                        }

                        Spacer(modifier = Modifier.height(18.dp))
                        PrimaryButton(
                            text = "Unlock",
                            enabled = password.isNotBlank() && !uiState.isLoading,
                            loading = uiState.isLoading,
                            onClick = { onLogin(password) },
                        )

                        if (fingerprintReady) {
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = promptFingerprint,
                                enabled = !uiState.isLoading,
                                shape = Radius.Lg,
                                border = BorderStroke(1.dp, DividerStrong),
                                modifier = Modifier.fillMaxWidth().height(50.dp)
                            ) {
                                Icon(
                                    Icons.Default.Fingerprint,
                                    contentDescription = null,
                                    tint = Accent,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Unlock with fingerprint", color = TextPrimary, fontSize = FontSize.Title)
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(
                            onClick = {
                                if (uiState.queuedChanges > 0) confirmingSignOut = true else onResetDevice()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Not you? Sign out", color = TextMuted, style = MaterialTheme.typography.bodySmall)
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
                        ModeSwitcher(mode = mode, onSelect = { mode = it })
                        Spacer(modifier = Modifier.height(20.dp))

                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text("Username") },
                            leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                imeAction = if (mode == "register") ImeAction.Next else ImeAction.Go
                            ),
                            keyboardActions = KeyboardActions(
                                onGo = { if (username.isNotBlank() && !uiState.isLoading) onPairJoin(username) }
                            ),
                            shape = Radius.Lg,
                            modifier = Modifier.fillMaxWidth(),
                            colors = authFieldColors(),
                        )

                        if (mode == "register") {
                            val mismatch = confirmPassword.isNotEmpty() && password != confirmPassword
                            val canRegister = username.isNotBlank() && password.isNotBlank() &&
                                password == confirmPassword && !uiState.isLoading

                            Spacer(modifier = Modifier.height(12.dp))
                            PasswordField(
                                value = password,
                                onValueChange = { password = it },
                                label = "Password",
                                imeAction = ImeAction.Next,
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            PasswordField(
                                value = confirmPassword,
                                onValueChange = { confirmPassword = it },
                                label = "Confirm password",
                                isError = mismatch,
                                supportingText = if (mismatch) "Passwords do not match" else null,
                                imeAction = ImeAction.Go,
                                onAction = { if (canRegister) onRegister(username, password) },
                            )

                            uiState.errorMessage?.let {
                                Spacer(modifier = Modifier.height(12.dp))
                                AuthErrorBanner(it)
                            }

                            Spacer(modifier = Modifier.height(18.dp))
                            PrimaryButton(
                                text = "Create account",
                                enabled = canRegister,
                                loading = uiState.isLoading,
                                onClick = { onRegister(username, password) },
                            )
                        } else {
                            uiState.errorMessage?.let {
                                Spacer(modifier = Modifier.height(12.dp))
                                AuthErrorBanner(it)
                            }

                            Spacer(modifier = Modifier.height(18.dp))
                            PrimaryButton(
                                text = "Continue",
                                enabled = username.isNotBlank() && !uiState.isLoading,
                                loading = uiState.isLoading,
                                onClick = { onPairJoin(username) },
                            )

                            Spacer(modifier = Modifier.height(8.dp))
                            TextButton(
                                onClick = onNavigateRecover,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Key, contentDescription = null, tint = TextMuted, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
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

@Composable
private fun ServerChip(serverUrl: String, onClick: () -> Unit) {
    val host = remember(serverUrl) { Uri.parse(serverUrl).host ?: serverUrl }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(Radius.Full)
            .background(Panel)
            .border(1.dp, DividerStrong, Radius.Full)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Icon(Icons.Default.Dns, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = host,
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 240.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Icon(Icons.Default.Settings, contentDescription = "Server settings", tint = TextMuted, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun ModeSwitcher(mode: String, onSelect: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(Radius.Lg)
            .background(Background)
            .padding(4.dp)
    ) {
        listOf("register" to "Create account", "signin" to "Sign in").forEach { (key, label) ->
            val selected = mode == key
            val bg by animateColorAsState(if (selected) Elevated else Background, label = "tab-bg")
            val fg by animateColorAsState(if (selected) TextPrimary else TextMuted, label = "tab-fg")
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(Radius.Md)
                    .background(bg)
                    .clickable { onSelect(key) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = fg,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                )
            }
        }
    }
}
