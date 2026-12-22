package com.sealbook.app.ui.auth

import android.content.ClipData
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.ui.components.BlockScreenshots
import com.sealbook.app.ui.components.PairingQrCode
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.PairState
import kotlinx.coroutines.launch

@Composable
fun PairScreen(
    pairState: PairState,
    isLoading: Boolean,
    errorMessage: String?,
    onFinishLogin: (password: String) -> Unit,
    onCancel: () -> Unit
) {
    BlockScreenshots()
    var password by remember { mutableStateOf("") }
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val copyWords: () -> Unit = {
        scope.launch {
            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Pairing words", pairState.pairCode)))
            Toast.makeText(context, "Pairing words copied", Toast.LENGTH_SHORT).show()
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
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f).padding(top = 8.dp)) {
                    Text(
                        text = "Pair this device",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (pairState.username.isNotBlank())
                            "Approve it from a device already signed in as ${pairState.username}."
                        else
                            "Approve it from a device you are already signed in on.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                }
                IconButton(onClick = onCancel, modifier = Modifier.offset(x = 12.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Cancel", tint = TextMuted)
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth()) { StatusPill(approved = pairState.isReady) }
            Spacer(modifier = Modifier.height(14.dp))

            StepCard(number = 1, title = "Scan or enter this code there", done = pairState.isReady) {
                Text(
                    "On the signed-in device, choose Add device on the web, or Settings, Account, Authorize a new device in the app.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
                Spacer(modifier = Modifier.height(10.dp))
                if (pairState.qrText.isNotBlank()) {
                    PairingQrCode(
                        text = pairState.qrText,
                        modifier = Modifier.width(180.dp).align(Alignment.CenterHorizontally),
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(Radius.Lg)
                        .background(Background)
                        .clickable(onClick = copyWords)
                        .padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp)
                ) {
                    Text(
                        text = pairState.pairCode,
                        fontFamily = FontFamily.Monospace,
                        fontSize = FontSize.Title,
                        lineHeight = 22.sp,
                        color = Accent,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = copyWords) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy pairing words", tint = TextMuted, modifier = Modifier.size(18.dp))
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            StepCard(number = 2, title = "Approve it there", done = pairState.isReady) {
                Text(
                    "That device shows what is joining and asks before adding it. The code works once, so start again here if it was mistyped.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            StepCard(number = 3, title = "Enter your password", done = false, active = pairState.isReady) {
                AnimatedVisibility(
                    visible = pairState.isReady,
                    enter = fadeIn() + expandVertically(),
                ) {
                    Column {
                        PasswordField(
                            value = password,
                            onValueChange = { password = it },
                            label = "Password",
                            imeAction = ImeAction.Go,
                            onAction = { if (password.isNotBlank() && !isLoading) onFinishLogin(password) },
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        PrimaryButton(
                            text = "Finish pairing",
                            enabled = password.isNotBlank() && !isLoading,
                            loading = isLoading,
                            onClick = { onFinishLogin(password) },
                        )
                    }
                }
                if (!pairState.isReady) {
                    Text(
                        "Available once the other device approves.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                }
            }

            errorMessage?.let {
                Spacer(modifier = Modifier.height(12.dp))
                AuthErrorBanner(it)
            }

            Spacer(modifier = Modifier.height(4.dp))
            TextButton(onClick = onCancel) {
                Text("Cancel pairing", color = TextMuted, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun StatusPill(approved: Boolean) {
    val pulse = rememberInfiniteTransition(label = "pulse")
    val dotAlpha by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "dot",
    )
    val tint = if (approved) Success else Accent
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(Radius.Full)
            .background(tint.copy(alpha = 0.10f))
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        if (approved) {
            Icon(Icons.Default.Check, contentDescription = null, tint = Success, modifier = Modifier.size(16.dp))
        } else {
            Box(modifier = Modifier.size(8.dp).alpha(dotAlpha).clip(CircleShape).background(Accent))
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = if (approved) "Approved" else "Waiting for approval",
            color = tint,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun StepCard(
    number: Int,
    title: String,
    done: Boolean,
    active: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().alpha(if (active) 1f else 0.6f),
        colors = CardDefaults.cardColors(containerColor = Panel),
        shape = Radius.Lg,
        border = BorderStroke(1.dp, DividerStrong),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(if (done) Success.copy(alpha = 0.15f) else AccentGlow)
                ) {
                    if (done) {
                        Icon(Icons.Default.Check, contentDescription = "Done", tint = Success, modifier = Modifier.size(15.dp))
                    } else {
                        Text("$number", color = Accent, fontSize = FontSize.Body, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            }
            Spacer(modifier = Modifier.height(8.dp))
            content()
        }
    }
}
