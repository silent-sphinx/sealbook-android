package com.sealbook.app.ui.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.api.CustomCa
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.ServerCheckState

@Composable
fun ServerSettingsScreen(
    serverUrl: String,
    checkState: ServerCheckState,
    savedCa: CustomCa?,
    onCheckAndSave: (String, CustomCa?) -> Unit,
    onClearCheck: () -> Unit,
    onBack: () -> Unit,
) {
    var draft by remember(serverUrl) { mutableStateOf(serverUrl) }
    var ca by remember(savedCa) { mutableStateOf(savedCa) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextMuted)
            }
            Text("Connection settings", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
        }

        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Panel),
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Line),
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Settings, contentDescription = null, tint = Accent)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Sealbook server", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Enter the server address used by this app. It will be saved only after the health endpoint responds.", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                    Spacer(modifier = Modifier.height(18.dp))
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it; onClearCheck() },
                        label = { Text("Server URL") },
                        placeholder = { Text("https://your-sealbook-domain.example") },
                        singleLine = true,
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (checkState.isReachable == true) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Success, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(checkState.message, color = if (checkState.isReachable == false) Danger else Success, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Spacer(modifier = Modifier.height(18.dp))
                    Button(
                        onClick = { onCheckAndSave(draft, ca) },
                        enabled = !checkState.isChecking,
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth().height(44.dp),
                    ) {
                        if (checkState.isChecking) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Background, strokeWidth = 2.dp)
                        } else {
                            Text("Check and save", fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    }
}