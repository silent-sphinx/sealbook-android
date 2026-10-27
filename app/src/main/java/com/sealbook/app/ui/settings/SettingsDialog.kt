package com.sealbook.app.ui.settings

import uniffi.sealbook_core.formatConfirmation
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.model.Session
import com.sealbook.app.ui.contacts.formTextFieldColors
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.PairPreview

@Composable
fun SettingsDialog(
    session: Session,
    pairPreview: PairPreview?,
    isPairingBusy: Boolean,
    pairError: String?,
    pairSuccess: String?,
    onDismiss: () -> Unit,
    onPreviewPair: (code: String) -> Unit,
    onApprovePair: () -> Unit,
    onCancelPair: () -> Unit,
    onOpenAddressBooks: () -> Unit,
    onOpenImportExport: () -> Unit,
    onLock: () -> Unit
) {
    var pairCodeInput by remember { mutableStateOf("") }
    var showPairSection by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Settings, contentDescription = null, tint = Accent, modifier = Modifier.size(24.dp))
                Spacer(modifier = Modifier.width(10.dp))
                Text("Settings", color = TextPrimary, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleLarge)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                // Account Info Card
                Surface(
                    color = Background,
                    shape = RoundedCornerShape(12.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Line),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Surface)
                                    .border(1.dp, Line, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Person, contentDescription = null, tint = Accent, modifier = Modifier.size(20.dp))
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = session.state.username,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp
                                )
                                Text(
                                    text = session.state.server,
                                    color = TextMuted,
                                    fontSize = 12.sp
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        HorizontalDivider(thickness = 1.dp, color = Line)
                        Spacer(modifier = Modifier.height(8.dp))

                        Text("DEVICE ID", style = MaterialTheme.typography.labelSmall, color = TextMuted, letterSpacing = 1.sp)
                        Text(session.state.deviceId, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = TextMuted)
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Authorize New Device Section
                Surface(
                    color = Background,
                    shape = RoundedCornerShape(12.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Line),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Devices, contentDescription = null, tint = Accent, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Authorize New Device", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            }
                            IconButton(onClick = { showPairSection = !showPairSection }) {
                                Icon(
                                    if (showPairSection) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = null,
                                    tint = TextMuted
                                )
                            }
                        }

                        if (showPairSection) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                "Allow a new phone, tablet, or web browser to join your encrypted vault without entering your password.",
                                color = TextMuted,
                                style = MaterialTheme.typography.bodySmall
                            )

                            Spacer(modifier = Modifier.height(12.dp))

                            if (pairSuccess != null) {
                                Surface(
                                    color = Surface,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                                ) {
                                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(pairSuccess, color = TextPrimary, fontSize = 13.sp)
                                    }
                                }
                            }

                            if (pairError != null) {
                                Surface(
                                    color = Surface,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                                ) {
                                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = Danger, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(pairError, color = Danger, fontSize = 13.sp)
                                    }
                                }
                            }

                            if (pairPreview == null) {
                                OutlinedTextField(
                                    value = pairCodeInput,
                                    onValueChange = { pairCodeInput = it },
                                    placeholder = { Text("Enter pairing code…", color = TextMuted, fontSize = 13.sp) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = formTextFieldColors()
                                )

                                Spacer(modifier = Modifier.height(10.dp))

                                Button(
                                    onClick = { onPreviewPair(pairCodeInput) },
                                    enabled = pairCodeInput.isNotBlank() && !isPairingBusy,
                                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (isPairingBusy) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Background, strokeWidth = 2.dp)
                                    } else {
                                        Text("Verify Pairing Request", fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            } else {
                                // Confirmation preview matching web
                                Surface(
                                    color = Surface,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text("CONFIRMATION CODE", color = TextMuted, fontSize = 11.sp, letterSpacing = 1.sp)
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            // Grouped through core, so the user
                                            // compares the same thing on both
                                            // screens.
                                            text = formatConfirmation(pairPreview.confirm),
                                            color = Accent,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 22.sp
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            "Verify that this exact code appears on the new device's screen.",
                                            color = TextMuted,
                                            fontSize = 12.sp
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            "Target Device ID: ${pairPreview.device.deviceId.take(12)}…",
                                            fontFamily = FontFamily.Monospace,
                                            color = TextMuted,
                                            fontSize = 10.sp
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(12.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = onCancelPair,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.weight(1f),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMuted)
                                    ) {
                                        Text("Cancel")
                                    }

                                    Button(
                                        onClick = onApprovePair,
                                        enabled = !isPairingBusy,
                                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        if (isPairingBusy) {
                                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Background, strokeWidth = 2.dp)
                                        } else {
                                            Text("Approve Device", fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Shortcuts
                OutlinedCard(
                    onClick = onOpenAddressBooks,
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.outlinedCardColors(containerColor = Background),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Line)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Book, contentDescription = null, tint = Accent, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Manage Address Books", color = TextPrimary, fontSize = 14.sp)
                        }
                        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Line)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedCard(
                    onClick = onOpenImportExport,
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.outlinedCardColors(containerColor = Background),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Line)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.SwapVert, contentDescription = null, tint = Accent, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Import & Export Contacts", color = TextPrimary, fontSize = 14.sp)
                        }
                        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Line)
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                // Lock Vault
                Button(
                    onClick = onLock,
                    colors = ButtonDefaults.buttonColors(containerColor = Surface, contentColor = Danger),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().height(42.dp)
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = Danger, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Lock Vault", fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = TextMuted)
            }
        }
    )
}
