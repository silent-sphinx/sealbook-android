package com.sealbook.app.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.sealbook.app.ui.components.ButtonTone
import com.sealbook.app.ui.components.SbButton
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.ui.components.SealbookTopBar
import com.sealbook.app.data.model.ContactMode
import com.sealbook.app.data.model.FeatureKey
import com.sealbook.app.data.model.Session
import com.sealbook.app.ui.components.Tone
import com.sealbook.app.ui.components.color
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.AccountSettingsViewModel
import com.sealbook.app.viewmodel.AccountSettingsViewModelFactory
import com.sealbook.app.ui.components.LocalFilePicks
import com.sealbook.app.ui.components.OnFilesPicked
import com.sealbook.app.ui.components.PickSlot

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
            SealbookTopBar(title = "Features", onBack = onBack)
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
                VaultSettingsNotice(message = message, tone = Tone.Error, onDismiss = viewModel::clearMessages)
            }
            uiState.successMessage?.let { message ->
                VaultSettingsNotice(message = message, tone = Tone.Success, onDismiss = viewModel::clearMessages)
            }

            VaultSettingsCard(
                title = "Enabled features",
                subtitle = "Turning one off hides its tab and its settings on every device signed in " +
                    "to this account. Nothing is deleted: the entries stay in your vault and come " +
                    "back when you turn the feature on again.",
            ) {
                FeatureKey.entries.forEach { feature ->
                    val featureEnabled = !settings.isEnabled(feature) || settings.canDisable(feature)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(
                                value = settings.isEnabled(feature),
                                enabled = featureEnabled,
                                role = Role.Switch,
                                onValueChange = { viewModel.setFeature(feature, it) },
                            )
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(feature.label, color = TextPrimary, fontSize = FontSize.Body, modifier = Modifier.weight(1f))
                        Switch(
                            checked = settings.isEnabled(feature),
                            onCheckedChange = null,
                            enabled = featureEnabled,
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
        SbButton(
            text = if (uiState.exporting) "Preparing..." else "Export account",
            onClick = viewModel::buildAccountExport,
            busy = uiState.exporting,
        )
        uiState.errorMessage?.let { message ->
            VaultSettingsNotice(message = message, tone = Tone.Error, onDismiss = viewModel::clearMessages)
        }
        uiState.successMessage?.let { message ->
            VaultSettingsNotice(message = message, tone = Tone.Success, onDismiss = viewModel::clearMessages)
        }
    }
}

/**
 * Restores an account export, from this app, the web client or the CLI.
 *
 * Objects keep the ids they had in the file, so restoring a backup rebuilds
 * the vault rather than duplicating it.
 */
@Composable
fun AccountRestoreSection(
    session: Session,
    viewModel: AccountSettingsViewModel = viewModel(factory = AccountSettingsViewModelFactory(session)),
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val picked = uiState.pickedRestore
    var overwrite by remember(picked) { mutableStateOf(false) }

    val picks = LocalFilePicks.current
    OnFilesPicked(PickSlot.ACCOUNT_RESTORE) { uris, _ ->
        try {
            val document = context.contentResolver.openInputStream(uris.first())?.use {
                it.readBytes().toString(Charsets.UTF_8)
            } ?: throw IllegalStateException("The chosen file could not be opened.")
            viewModel.pickRestore(document)
        } catch (t: Throwable) {
            viewModel.restoreFailed(t.message ?: "Failed to read the file")
        }
    }

    VaultSettingsCard(
        title = "Import account data",
        subtitle = "Restore from a Sealbook account export, or move an account onto this one. " +
            "Items keep the identities they had in the file, so restoring a backup rebuilds " +
            "the vault rather than duplicating it.",
    ) {
        if (picked == null) {
            SbButton(
                text = "Choose export file",
                onClick = {
                    picks.pick(PickSlot.ACCOUNT_RESTORE) {
                        document.launch(arrayOf("application/json", "text/plain", "*/*"))
                    }
                },
                enabled = !uiState.restoring,
                tone = ButtonTone.Secondary,
            )
        } else {
            val count = picked.objects.size
            val unreadable = picked.unreadable
            Text(
                "$count item${if (count == 1) "" else "s"} from ${picked.source}",
                color = Accent,
                fontSize = FontSize.Body,
                fontWeight = FontWeight.Medium,
            )
            if (unreadable > 0) {
                VaultSettingsNotice(
                    "This file is incomplete: $unreadable item${if (unreadable == 1) "" else "s"} " +
                        "could not be opened by the device that exported it, so " +
                        "${if (unreadable == 1) "it is" else "they are"} not in the file and " +
                        "importing it will not bring ${if (unreadable == 1) "it" else "them"} back.",
                    tone = Tone.Warning,
                )
            }
            if (!picked.source.startsWith("${session.state.username} at ")) {
                VaultSettingsNotice(
                    "This file was exported from a different account. Importing it adds its " +
                        "contents to ${session.state.username}.",
                    tone = Tone.Warning,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = overwrite,
                        enabled = !uiState.restoring,
                        role = Role.Checkbox,
                        onValueChange = { overwrite = it },
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = overwrite,
                    onCheckedChange = null,
                    enabled = !uiState.restoring,
                    colors = CheckboxDefaults.colors(checkedColor = Accent, uncheckedColor = TextMuted),
                )
                Column {
                    Text("Replace items this vault already holds", color = TextPrimary, fontSize = FontSize.Body)
                    Text(
                        "Off by default: an item already here is the current one, and the " +
                            "file's copy may be older.",
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val progress = uiState.restoreProgress
                SbButton(
                    text = when {
                        progress != null -> "Importing ${progress.first} of ${progress.second}..."
                        uiState.restoring -> "Importing..."
                        else -> "Import $count item${if (count == 1) "" else "s"}"
                    },
                    onClick = { viewModel.runRestore(overwrite) },
                    enabled = !uiState.restoring,
                )
                TextButton(onClick = viewModel::clearRestore, enabled = !uiState.restoring) {
                    Text("Change file", color = TextMuted, fontSize = FontSize.Body)
                }
            }
        }
        uiState.restoreError?.let { message ->
            VaultSettingsNotice(message = message, tone = Tone.Error, onDismiss = viewModel::clearRestore)
        }
        uiState.restoreResult?.let { message ->
            VaultSettingsNotice(message = message, tone = Tone.Success, onDismiss = viewModel::clearRestore)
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
                    .selectable(
                        selected = settings.contactMode == mode,
                        role = Role.RadioButton,
                        onClick = { viewModel.setContactMode(mode) },
                    )
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(
                    selected = settings.contactMode == mode,
                    onClick = null,
                    colors = RadioButtonDefaults.colors(selectedColor = Accent, unselectedColor = TextMuted),
                )
                Text(mode.label, color = TextPrimary, fontSize = FontSize.Body)
            }
        }
        uiState.errorMessage?.let { message ->
            VaultSettingsNotice(message = message, tone = Tone.Error, onDismiss = viewModel::clearMessages)
        }
        uiState.successMessage?.let { message ->
            VaultSettingsNotice(message = message, tone = Tone.Success, onDismiss = viewModel::clearMessages)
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
            .clip(Radius.Lg)
            .background(Panel)
            .border(1.dp, DividerStrong, Radius.Lg)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = TextPrimary, fontSize = FontSize.Title, fontWeight = FontWeight.SemiBold)
        subtitle?.let { Text(it, color = TextMuted, fontSize = FontSize.Caption) }
        content()
    }
}

/** A tinted note on a settings page. One that can be dismissed goes away when it is tapped. */
@Composable
internal fun VaultSettingsNotice(message: String, tone: Tone, onDismiss: (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(Radius.Md)
            .background(tone.color.copy(alpha = 0.12f))
            .then(if (onDismiss != null) Modifier.clickable(onClick = onDismiss) else Modifier)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(tone.icon, contentDescription = null, tint = tone.color, modifier = Modifier.size(16.dp))
        Text(message, color = TextPrimary, fontSize = FontSize.Caption, modifier = Modifier.weight(1f))
    }
}
