package com.sealbook.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import com.sealbook.app.data.model.ContactMode
import com.sealbook.app.data.model.FeatureKey
import com.sealbook.app.data.model.Session
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.AccountSettingsViewModel
import com.sealbook.app.viewmodel.AccountSettingsViewModelFactory

/**
 * The section toggles that decide which tabs the account shows.
 *
 * Its own screen to match the web client, where turning a feature off is kept
 * apart from the accent and the per-section preferences it used to sit beside.
 */
@Composable
fun FeaturesSettingsScreen(
    session: Session,
    onBack: () -> Unit,
    viewModel: AccountSettingsViewModel = viewModel(factory = AccountSettingsViewModelFactory(session)),
) {
    val settings by viewModel.settings.collectAsState()
    val uiState by viewModel.uiState.collectAsState()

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
                Text("Features", color = TextPrimary, style = MaterialTheme.typography.titleLarge)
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

            VaultSettingsCard(
                title = "Sections",
                subtitle = "Turn contacts, calendar, notes, or bookmarks off for this " +
                    "account. A section switched off loses its tab on every device. Nothing " +
                    "in it is deleted.",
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
        }
    }
}

/**
 * The whole vault as one decrypted JSON file, saved through the file picker.
 *
 * Carries objects this app does not itself read, so it is a full backup rather
 * than a copy of what is on screen. Lives in Account settings to match the web
 * client, beside the other identity and recovery controls.
 */
@Composable
fun AccountExportSection(
    session: Session,
    viewModel: AccountSettingsViewModel = viewModel(factory = AccountSettingsViewModelFactory(session)),
) {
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

    VaultSettingsCard(
        title = "Account export",
        subtitle = "Every object in the vault as one JSON file, decrypted on this device. " +
            "It carries objects this app does not itself read, so it is a whole backup " +
            "rather than what is on screen.",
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
        uiState.errorMessage?.let { message ->
            VaultSettingsNotice(message = message, tone = Danger, onDismiss = viewModel::clearMessages)
        }
        uiState.successMessage?.let { message ->
            VaultSettingsNotice(message = message, tone = Success, onDismiss = viewModel::clearMessages)
        }
    }
}

/**
 * The basic/detailed contact switch. Lives in Contacts settings to match the
 * web client, beside the contact import and export it governs.
 */
@Composable
fun ContactDetailSection(
    session: Session,
    viewModel: AccountSettingsViewModel = viewModel(factory = AccountSettingsViewModelFactory(session)),
) {
    val settings by viewModel.settings.collectAsState()
    val uiState by viewModel.uiState.collectAsState()

    VaultSettingsCard(
        title = "Contact detail",
        subtitle = "Detailed adds the relationship sections: how you met, interests, pets, " +
            "career and the rest. Switching back to basic hides them without deleting anything.",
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
        uiState.errorMessage?.let { message ->
            VaultSettingsNotice(message = message, tone = Danger, onDismiss = viewModel::clearMessages)
        }
        uiState.successMessage?.let { message ->
            VaultSettingsNotice(message = message, tone = Success, onDismiss = viewModel::clearMessages)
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
