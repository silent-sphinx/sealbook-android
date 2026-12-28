package com.sealbook.app.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.sealbook.app.ui.components.AccountPasswordField
import com.sealbook.app.ui.components.PasswordPrompt
import com.sealbook.app.ui.components.BlockScreenshots
import com.sealbook.app.ui.components.ButtonTone
import com.sealbook.app.ui.components.SbButton
import com.sealbook.app.ui.components.SealbookTopBar
import com.sealbook.app.data.devices.DeviceLabels
import com.sealbook.app.data.repository.VaultStore
import com.sealbook.app.ui.components.PairingQrScanner
import com.sealbook.app.ui.components.Tone
import com.sealbook.app.ui.components.pairingWordsFromScan
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.ui.contacts.AddressBookManageSheet
import com.sealbook.app.ui.calendar.CalendarProgressDialog
import com.sealbook.app.ui.components.sealbookFieldColors
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.ContactsViewModel
import com.sealbook.app.viewmodel.ContactsViewModelFactory
import androidx.lifecycle.viewmodel.compose.viewModel

/** The settings pages that work on the account itself or on contacts. The others have screens of their own. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    session: Session,
    page: SettingsPage,
    onBack: () -> Unit,
    onLock: () -> Unit,
    onSignOut: () -> Unit = {},
    onPasswordChanged: (DeviceState) -> Unit = {},
    onUsernameChanged: (DeviceState) -> Unit = {},
    onAccountDeleted: () -> Unit = {},
    onPhoneSync: () -> Unit = {},
    // What this page changes lives on the auth view model, which this screen does not hold.
    lockSections: @Composable () -> Unit = {},
    viewModel: ContactsViewModel = viewModel(
        factory = ContactsViewModelFactory(session) { state ->
            onPasswordChanged(state)
            onLock()
        }
    )
) {
    val uiState by viewModel.uiState.collectAsState()
    var pairCodeInput by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var confirmingPassword by remember { mutableStateOf(false) }
    var showSignOutConfirm by remember { mutableStateOf(false) }
    val vault by VaultStore.of(session).state.collectAsState()
    if (page.isSecret) BlockScreenshots()
    val deviceName = remember(vault.objects) { DeviceLabels.thisDeviceName(session, vault.objects) }

    Scaffold(
        containerColor = Background,
        topBar = {
            SealbookTopBar(title = page.title, onBack = onBack)
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            when (page) {
                SettingsPage.PROFILE -> {
                    DisplayNameSection(session)
                    UsernameSection(session, onRenamed = onUsernameChanged)
                }
                SettingsPage.LEAVE -> {
                    SignOutSection(onSignOut = { showSignOutConfirm = true })
                    DeleteAccountSection(session, onDeleted = onAccountDeleted)
                }
                SettingsPage.PASSWORD -> {
                    SettingsSection {
                        Text("Change password", color = TextPrimary, style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            "Update the password used to unlock this device and protect your encrypted vault.",
                            color = TextMuted,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        AccountPasswordField(
                            value = newPassword,
                            onValueChange = { newPassword = it; viewModel.clearPasswordError() },
                            label = "New password",
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        AccountPasswordField(
                            value = confirmPassword,
                            onValueChange = { confirmPassword = it; viewModel.clearPasswordError() },
                            label = "Confirm new password",
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        SbButton(
                            text = "Change password...",
                            onClick = {
                                confirmingPassword = viewModel.canChangePasswordTo(newPassword, confirmPassword)
                            },
                            enabled = newPassword.isNotBlank() && confirmPassword.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        uiState.passwordError?.takeUnless { confirmingPassword }?.let { message ->
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(message, color = Danger, style = MaterialTheme.typography.bodySmall)
                        }
                        uiState.successMessage?.let { message ->
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(message, color = Success, style = MaterialTheme.typography.bodySmall)
                        }
                }
                }
                SettingsPage.LOCK -> lockSections()
                SettingsPage.DEVICES -> {
                    SettingsSection {
                        Text("This device", color = TextMuted, style = MaterialTheme.typography.labelSmall)
                        if (deviceName.isNotEmpty()) {
                            Text(deviceName, color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                        }
                        Text(session.state.deviceId, color = TextMuted, style = MaterialTheme.typography.bodySmall)
                    }
                    SettingsSection {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = Accent)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Authorize a new device", color = TextPrimary, style = MaterialTheme.typography.titleMedium)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            "Authorize another phone, tablet, or browser to use this encrypted vault.",
                            color = TextMuted,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        var scanning by remember { mutableStateOf(false) }
                        val preview = uiState.pairPreview
                        when {
                            preview != null -> {
                                var approving by remember { mutableStateOf(false) }
                                Text(
                                    "The new device matched the code. It says it is:",
                                    color = TextMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Text(
                                    preview.description.ifBlank { "A device that did not say what it is" },
                                    color = TextPrimary,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                VaultSettingsNotice(
                                    "Approving gives it your vault's encryption keys. Only approve if you are holding this device and started the pairing yourself.",
                                    tone = Tone.Warning,
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SbButton(
                                        text = "Don't approve",
                                        onClick = { viewModel.cancelPair() },
                                        modifier = Modifier.weight(1f),
                                        tone = ButtonTone.Secondary,
                                    )
                                    SbButton(
                                        text = "Approve...",
                                        onClick = { approving = true },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (approving) {
                                    PasswordPrompt(
                                        title = "Approve this device?",
                                        text = "Enter your password to give the new device your vault's encryption keys.",
                                        confirmLabel = "Approve",
                                        busyLabel = "Approving...",
                                        busy = uiState.isPairingBusy,
                                        error = uiState.pairError,
                                        onConfirm = viewModel::approvePair,
                                        onDismiss = {
                                            approving = false
                                            viewModel.clearMessages()
                                        },
                                    )
                                }
                            }
                            uiState.pairResponse != null -> {
                                Text("Waiting for the new device…", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                                Spacer(modifier = Modifier.height(8.dp))
                                SbButton(
                                    text = "Cancel",
                                    onClick = { viewModel.cancelPair() },
                                    modifier = Modifier.fillMaxWidth(),
                                    tone = ButtonTone.Secondary,
                                )
                            }
                            scanning -> {
                                PairingQrScanner(
                                    onScan = { text ->
                                        scanning = false
                                        pairCodeInput = pairingWordsFromScan(text)
                                        viewModel.respondToPairCode(pairCodeInput)
                                    },
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                SbButton(
                                    text = "Type the words instead",
                                    onClick = { scanning = false },
                                    modifier = Modifier.fillMaxWidth(),
                                    tone = ButtonTone.Secondary,
                                )
                            }
                            else -> {
                                OutlinedTextField(
                                    value = pairCodeInput,
                                    onValueChange = { pairCodeInput = it },
                                    placeholder = { Text("The eight words on the new device", color = TextMuted) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = sealbookFieldColors()
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SbButton(
                                        text = "Scan QR code",
                                        onClick = { scanning = true },
                                        enabled = !uiState.isPairingBusy,
                                        modifier = Modifier.weight(1f),
                                        tone = ButtonTone.Secondary,
                                    )
                                    SbButton(
                                        text = "Connect",
                                        onClick = { viewModel.respondToPairCode(pairCodeInput) },
                                        enabled = pairCodeInput.isNotBlank() && !uiState.isPairingBusy,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                        uiState.pairError?.takeIf { preview == null }?.let {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(it, color = Danger, style = MaterialTheme.typography.bodySmall)
                        }
                        uiState.pairSuccess?.let {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(it, color = Success, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    DevicesSection(session)
                }
                SettingsPage.RECOVERY -> RecoveryPhraseSection(session)
                SettingsPage.BACKUP -> {
                    AccountExportSection(session)
                    AccountRestoreSection(session)
                }
                SettingsPage.CONTACTS -> {
                    uiState.errorMessage?.let {
                        VaultSettingsNotice(message = it, tone = Tone.Error, onDismiss = viewModel::clearMessages)
                    }
                    uiState.successMessage?.let {
                        VaultSettingsNotice(message = it, tone = Tone.Success, onDismiss = viewModel::clearMessages)
                    }
                    ContactDetailSection(session)
                    MenuGroup {
                        MenuRow(
                            icon = Icons.Default.Book,
                            title = "Address books",
                            description = "Create, rename, colour or remove",
                            onClick = { viewModel.openAddressBookDialog() },
                        )
                        MenuDivider()
                        MenuRow(
                            icon = Icons.Default.PhoneAndroid,
                            title = "Phone sync",
                            description = "Show address books in the phone's Contacts app",
                            onClick = onPhoneSync,
                        )
                    }
                    DateRemindersSection(session)
                    ContactImportExport(
                        addressBooks = uiState.addressBooks,
                        contacts = uiState.contacts,
                        selectedBookId = uiState.selectedBookId,
                        isLoading = uiState.isLoading,
                        onImport = viewModel::importContacts,
                        onExport = viewModel::exportContacts,
                    )
                }
                // These have screens of their own.
                SettingsPage.APPEARANCE, SettingsPage.FEATURES, SettingsPage.CALENDAR, SettingsPage.NOTES,
                SettingsPage.BOOKMARKS, SettingsPage.TASKS, SettingsPage.SERVER, SettingsPage.ABOUT -> Unit
            }
        }
    }

    if (confirmingPassword) {
        PasswordPrompt(
            title = "Change password?",
            text = "Enter the password you use now to replace it with the new one. This device then asks for the new one.",
            confirmLabel = "Change password",
            busyLabel = "Changing...",
            busy = uiState.changingPassword,
            error = uiState.passwordError,
            onConfirm = { viewModel.changePassword(it, newPassword) },
            onDismiss = {
                confirmingPassword = false
                viewModel.clearPasswordError()
            },
        )
    }

    if (showSignOutConfirm) {
        AlertDialog(
            onDismissRequest = { showSignOutConfirm = false },
            shape = Radius.Lg,
            title = { Text("Sign out of this device?", color = TextPrimary) },
            text = {
                val sync = VaultStore.of(session).state.collectAsState().value
                val queued = sync.pending + sync.failed.size
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (queued > 0) {
                        VaultSettingsNotice(
                            "$queued change${if (queued == 1) "" else "s"} made on this device " +
                                "${if (queued == 1) "has" else "have"} not synced yet and will be lost.",
                            tone = Tone.Warning,
                        )
                    }
                    Text(
                        "This device's keys are removed from this phone. Nothing is deleted from " +
                            "your account. To get back in you will need to pair from another " +
                            "signed-in device, or use your 24 recovery words.",
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showSignOutConfirm = false
                    onSignOut()
                }) { Text("Sign out", color = Danger) }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutConfirm = false }) {
                    Text("Cancel", color = TextMuted)
                }
            },
        )
    }

    if (page == SettingsPage.CONTACTS) {
        uiState.importProgress?.let { progress ->
            CalendarProgressDialog(
                title = "Importing contacts",
                description = "Each contact is written and signed separately. Keep the app open.",
                current = progress.current,
                total = progress.total,
            )
        }
    }

    if (uiState.showAddressBookDialog) {
        AddressBookManageSheet(
            addressBooks = uiState.addressBooks,
            contacts = uiState.contacts,
            onDismiss = { viewModel.closeAddressBookDialog() },
            onCreateBook = { viewModel.createAddressBook(it) },
            onRenameBook = { id, name -> viewModel.renameAddressBook(id, name) },
            onColorBook = viewModel::setAddressBookColor,
            onHideBook = viewModel::setAddressBookHideFromAll,
            onDeleteBook = { id, destination -> viewModel.deleteAddressBook(id, destination) }
        )
    }
}

@Composable
internal fun SettingsSection(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = Panel,
        shape = Radius.Lg,
        border = androidx.compose.foundation.BorderStroke(1.dp, DividerStrong),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), content = content)
    }
}

@Composable
private fun SignOutSection(onSignOut: () -> Unit) {
    VaultSettingsCard(
        title = "Sign out of this device",
        subtitle = "Removes this device's keys from this phone. Your account and everything in it stays on the server.",
    ) {
        VaultSettingsNotice(
            "To get back in you will need another device that is still signed in, or your 24 recovery words.",
            tone = Tone.Info,
        )
        SbButton(
            text = "Sign out...",
            onClick = onSignOut,
            icon = Icons.AutoMirrored.Filled.Logout,
            modifier = Modifier.fillMaxWidth(),
            tone = ButtonTone.DangerSecondary,
        )
    }
}
