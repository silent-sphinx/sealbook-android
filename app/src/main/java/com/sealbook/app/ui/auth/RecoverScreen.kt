package com.sealbook.app.ui.auth

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.sealbook.app.R
import com.sealbook.app.data.crypto.Bip39Words
import com.sealbook.app.ui.components.BlockScreenshots
import com.sealbook.app.ui.components.SecretKeyboardOptions
import com.sealbook.app.ui.theme.*

@Composable
fun RecoverScreen(
    isLoading: Boolean,
    errorMessage: String?,
    onRecover: (username: String, phrase: String, password: String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    BlockScreenshots()
    var username by remember { mutableStateOf("") }
    var phrase by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    val validation = remember(phrase) {
        if (phrase.isBlank()) null
        else Bip39Words.validatePhrase(phrase)
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                // Extract words from possible file formats (e.g. numbered list, JSON, or plain words)
                val cleanWords = text.replace(Regex("[0-9]+\\."), "")
                    .replace(Regex("[\",\\[\\]{}]"), " ")
                    .trim()
                    .split(Regex("\\s+"))
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                if (cleanWords.isNotBlank()) {
                    phrase = cleanWords
                }
            } catch (_: Exception) {
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Spacer(modifier = Modifier.height(32.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Panel),
                shape = Radius.Lg,
                border = androidx.compose.foundation.BorderStroke(1.dp, DividerStrong)
            ) {
                Column(modifier = Modifier.padding(24.dp)) {
                    // Brand matching web
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        SealMark(size = 44.dp)
                        Spacer(modifier = Modifier.width(14.dp))
                        Column {
                            Text(
                                text = "Recovery words",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                            Text(
                                text = "Use the 24 words from when you created the account.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(24.dp))

                    Text(text = "Username", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        singleLine = true,
                        shape = Radius.Md,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AccentDim,
                            unfocusedBorderColor = DividerStrong,
                            focusedContainerColor = Background,
                            unfocusedContainerColor = Background,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = "24 Recovery Words", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                        TextButton(
                            onClick = { filePickerLauncher.launch("text/*") },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                        ) {
                            Icon(Icons.Default.UploadFile, contentDescription = null, tint = Accent, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Upload file", color = Accent, fontSize = FontSize.Caption)
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = phrase,
                        onValueChange = { phrase = it },
                        placeholder = { Text("word1 word2 word3 ...", color = TextMuted, fontSize = FontSize.Body) },
                        keyboardOptions = SecretKeyboardOptions,
                        minLines = 3,
                        maxLines = 5,
                        shape = Radius.Md,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AccentDim,
                            unfocusedBorderColor = DividerStrong,
                            focusedContainerColor = Background,
                            unfocusedContainerColor = Background,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )

                    // Word count indicator & validation badge matching web
                    validation?.let { v ->
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val countColor = if (v.isLengthValid) Accent else TextMuted
                            Text(
                                text = "${v.count} / 24 words",
                                color = countColor,
                                fontSize = FontSize.Caption,
                                fontWeight = if (v.isLengthValid) FontWeight.SemiBold else FontWeight.Normal
                            )

                            if (v.invalidWords.isNotEmpty()) {
                                Text(
                                    text = "Invalid word: ${v.invalidWords.first()}",
                                    color = Danger,
                                    fontSize = FontSize.Caption
                                )
                            } else if (v.isValid) {
                                Text(
                                    text = "Valid BIP-39 phrase",
                                    color = Accent,
                                    fontSize = FontSize.Caption,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(text = "New Password", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                        shape = Radius.Md,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AccentDim,
                            unfocusedBorderColor = DividerStrong,
                            focusedContainerColor = Background,
                            unfocusedContainerColor = Background,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )

                    if (errorMessage != null) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = errorMessage,
                            color = Danger,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    Button(
                        onClick = { onRecover(username, phrase, password) },
                        enabled = username.isNotBlank() && phrase.isNotBlank() && password.isNotBlank() && !isLoading,
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                        shape = Radius.Md,
                        modifier = Modifier.fillMaxWidth().height(42.dp)
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Background, strokeWidth = 2.dp)
                        } else {
                            Text("Continue", fontWeight = FontWeight.SemiBold, fontSize = FontSize.Body)
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    TextButton(
                        onClick = onBack,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Back", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}
