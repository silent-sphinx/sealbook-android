package com.sealbook.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.data.model.*
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.AccountSettingsViewModel
import com.sealbook.app.viewmodel.AccountSettingsViewModelFactory

/**
 * The preferences that live in the vault rather than on the device: which
 * sections the account uses, how much of a contact the form shows, and the
 * accent. All three sync, so a change here shows up on the web client too.
 */
@Composable
fun AppearanceSettingsScreen(
    session: Session,
    onBack: () -> Unit,
    viewModel: AccountSettingsViewModel = viewModel(factory = AccountSettingsViewModelFactory(session)),
) {
    val settings by viewModel.settings.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val exportData = uiState.pendingExport

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val data = exportData
        if (uri == null || data == null) {
            viewModel.exportSaved(written = false)
        } else {
            try {
                // Written here rather than in the view model: the write grant
                // belongs to the picker's result and does not outlive it.
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(data.data.toByteArray(Charsets.UTF_8))
                } ?: throw IllegalStateException("The chosen location could not be opened.")
                viewModel.exportSaved(written = true)
            } catch (t: Throwable) {
                viewModel.exportFailed(t.message ?: "Failed to write the export")
            }
        }
    }

    // The picker opens once the export has been built, so the file is named
    // after the account and nothing is half-written if the build fails.
    LaunchedEffect(exportData) {
        exportData?.let { saveLauncher.launch(it.filename) }
    }

    Scaffold(
        containerColor = Background,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .background(Background)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                }
                Text("Appearance and sections", color = TextPrimary, style = MaterialTheme.typography.titleMedium)
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            uiState.errorMessage?.let { message ->
                VaultSettingsNotice(message = message, tone = Danger, onDismiss = viewModel::clearMessages)
            }
            uiState.successMessage?.let { message ->
                VaultSettingsNotice(message = message, tone = Success, onDismiss = viewModel::clearMessages)
            }

            VaultSettingsCard(title = "Accent", subtitle = "Tints this app and the web client.") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AccentKey.entries.forEach { accent ->
                        val selected = settings.accent == accent
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color(accent.base))
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) TextPrimary else Line,
                                    shape = CircleShape,
                                )
                                .clickable { viewModel.setAccent(accent) },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = accent.label,
                                    tint = Background,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            VaultSettingsCard(
                title = "Sections",
                subtitle = "A section switched off loses its tab. Nothing in it is deleted.",
            ) {
                FeatureKey.entries.forEach { feature ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(feature.label, color = TextPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Switch(
                            checked = settings.isEnabled(feature),
                            onCheckedChange = { viewModel.setFeature(feature, it) },
                            enabled = !settings.isEnabled(feature) || settings.canDisable(feature),
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Background,
                                checkedTrackColor = Accent,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = Surface,
                            ),
                        )
                    }
                }
            }

            VaultSettingsCard(
                title = "Account export",
                subtitle = "Every object in the vault as one JSON file, decrypted on this " +
                    "device. It carries objects this app does not itself read, so it is a " +
                    "whole backup rather than what is on screen.",
            ) {
                Button(
                    onClick = viewModel::buildAccountExport,
                    enabled = !uiState.exporting,
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    if (uiState.exporting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            color = Background,
                            strokeWidth = 2.dp,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(if (uiState.exporting) "Preparing..." else "Export account", fontSize = 13.sp)
                }
            }

            VaultSettingsCard(
                title = "Contact detail",
                subtitle = "Detailed adds the relationship sections: how you met, " +
                    "interests, pets, career and the rest.",
            ) {
                ContactMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.setContactMode(mode) }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = settings.contactMode == mode,
                            onClick = { viewModel.setContactMode(mode) },
                            colors = RadioButtonDefaults.colors(selectedColor = Accent, unselectedColor = TextMuted),
                        )
                        Text(mode.label, color = TextPrimary, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

@Composable
internal fun VaultSettingsCard(
    title: String,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Panel)
            .border(1.dp, Line, RoundedCornerShape(12.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        subtitle?.let { Text(it, color = TextMuted, fontSize = 12.sp) }
        content()
    }
}

@Composable
internal fun VaultSettingsNotice(message: String, tone: Color, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(tone.copy(alpha = 0.12f))
            .clickable(onClick = onDismiss)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(message, color = TextPrimary, fontSize = 12.sp)
    }
}
