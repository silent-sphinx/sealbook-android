package com.sealbook.app.ui.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.api.CustomCa
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.ServerCheckState

@Composable
fun ServerSetupScreen(
    serverUrl: String,
    checkState: ServerCheckState,
    savedCa: CustomCa?,
    onCheckAndSave: (String, CustomCa?) -> Unit,
    onClearCheck: () -> Unit,
) {
    var draft by remember(serverUrl) { mutableStateOf(serverUrl) }
    var ca by remember(savedCa) { mutableStateOf(savedCa) }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }

    Box(modifier = Modifier.fillMaxSize().accentBackdrop()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.height(56.dp))

            AnimatedVisibility(
                visible = shown,
                enter = fadeIn(tween(500)) + slideInVertically(tween(500)) { -it / 6 },
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    LogoHalo(haloSize = 148.dp, logoSize = 104.dp)
                    Spacer(modifier = Modifier.height(24.dp))
                    Text(
                        text = "Welcome to Sealbook",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Contacts, calendar, notes, tasks and bookmarks, sealed on this device before they go anywhere.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(max = 340.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(36.dp))

            AnimatedVisibility(
                visible = shown,
                enter = fadeIn(tween(500, delayMillis = 200)) + slideInVertically(tween(500, delayMillis = 200)) { it / 8 },
            ) {
                Column {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = Panel),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, Line),
                    ) {
                        Column(modifier = Modifier.padding(20.dp)) {
                            Text(
                                "You'll need a Sealbook server",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                "Sealbook syncs through a server you choose: your own, or one run by someone you trust. Enter its address to get started.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                            )
                            Spacer(modifier = Modifier.height(18.dp))
                            OutlinedTextField(
                                value = draft,
                                onValueChange = { draft = it; onClearCheck() },
                                label = { Text("Server address") },
                                placeholder = { Text("https://sealbook.example.com", color = TextMuted) },
                                leadingIcon = { Icon(Icons.Default.Dns, contentDescription = null, tint = TextMuted) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(onGo = { if (!checkState.isChecking) onCheckAndSave(draft, ca) }),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = AccentDim,
                                    unfocusedBorderColor = Line,
                                    focusedContainerColor = Background,
                                    unfocusedContainerColor = Background,
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary,
                                    focusedLabelColor = Accent,
                                    unfocusedLabelColor = TextMuted,
                                ),
                            )

                            Spacer(modifier = Modifier.height(18.dp))
                            CustomCaField(
                                ca = ca,
                                onChange = { ca = it; onClearCheck() },
                                enabled = !checkState.isChecking,
                            )

                            if (checkState.message != null) {
                                Spacer(modifier = Modifier.height(10.dp))
                                val ok = checkState.isReachable == true
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        if (ok) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                                        contentDescription = null,
                                        tint = if (ok) Success else Danger,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(checkState.message, color = if (ok) Success else Danger, style = MaterialTheme.typography.bodySmall)
                                }
                            }

                            Spacer(modifier = Modifier.height(18.dp))
                            Button(
                                onClick = { onCheckAndSave(draft, ca) },
                                enabled = !checkState.isChecking && draft.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                            ) {
                                if (checkState.isChecking) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Background, strokeWidth = 2.dp)
                                } else {
                                    Text("Connect", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        "Not sure what to enter? Ask whoever runs your Sealbook server for its address. You can change it later from the sign-in screen.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    )
                    Spacer(modifier = Modifier.height(32.dp))
                }
            }
        }
    }
}
