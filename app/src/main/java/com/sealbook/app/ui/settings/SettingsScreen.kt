package com.sealbook.app.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.sealbook.app.ui.components.AccountPasswordField
import com.sealbook.app.ui.components.BlockScreenshots
import com.sealbook.app.ui.components.ButtonTone
import com.sealbook.app.ui.components.SbButton
import com.sealbook.app.ui.components.SealbookTopBar
import com.sealbook.app.data.devices.DeviceLabels
import com.sealbook.app.data.repository.VaultStore
import com.sealbook.app.ui.components.PairingQrScanner
import com.sealbook.app.ui.components.pairingWordsFromScan
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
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

/**
 * A page of the settings screen. [ACCOUNT] is the menu that leads to the other account pages.
 * One that [isSecret] shows or asks for a password, a phrase or a pairing code.
 */
enum class SettingsSection(val title: String, val isSecret: Boolean = false) {
    ACCOUNT("Account"),
    NAME("Your name"),
    PROFILE("Account name", isSecret = true),
    PASSWORD("Password", isSecret = true),
    UNLOCK("Unlock"),
    DEVICES("Devices", isSecret = true),
    RECOVERY("Recovery phrase", isSecret = true),
    BACKUP("Backup and restore"),
    DELETE("Delete account"),
    CONTACTS("Contacts"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    session: Session,
    onBack: () -> Unit,
    onLock: () -> Unit,
    onSignOut: () -> Unit = {},
    onPasswordChanged: (DeviceState) -> Unit = {},
    onUsernameChanged: (DeviceState) -> Unit = {},
    onAccountDeleted: () -> Unit = {},
    onPhoneSync: () -> Unit = {},
    section: SettingsSection = SettingsSection.ACCOUNT,
    onOpenPage: (SettingsSection) -> Unit = {},
    // Fingerprint unlock and the unlock screen's name live on the auth view model, which this screen does not hold.
    unlockSection: @Composable () -> Unit = {},
    lockNameSection: @Composable () -> Unit = {},
    viewModel: ContactsViewModel = viewModel(
        factory = ContactsViewModelFactory(session) { state ->
            onPasswordChanged(state)
            onLock()
        }
    )
) {
    val uiState by viewModel.uiState.collectAsState()
    var pairCodeInput by remember { mutableStateOf("") }
    var currentPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var passwordMessage by remember { mutableStateOf<String?>(null) }
    var showSignOutConfirm by remember { mutableStateOf(false) }
    val vault by VaultStore.of(session).state.collectAsState()
    if (section.isSecret) BlockScreenshots()
    val deviceName = remember(vault.objects) { DeviceLabels.thisDeviceName(session, vault.objects) }

    Scaffold(
        containerColor = Background,
        topBar = {
            SealbookTopBar(title = section.title, onBack = onBack)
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
            when (section) {
                SettingsSection.ACCOUNT -> AccountMenu(
                    username = session.state.username,
                    server = session.state.server,
                    deviceName = deviceName,
                    onOpenPage = onOpenPage,
                    onLock = onLock,
                    onSignOut = { showSignOutConfirm = true },
                )
                SettingsSection.NAME -> {
                    DisplayNameSection(session)
                    lockNameSection()
                }
                SettingsSection.PROFILE -> AccountNameSection(session, onRenamed = onUsernameChanged)
                SettingsSection.PASSWORD -> {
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
                            value = currentPassword,
                            onValueChange = { currentPassword = it; passwordMessage = null },
                            label = "Current password",
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        AccountPasswordField(
                            value = newPassword,
                            onValueChange = { newPassword = it; passwordMessage = null },
                            label = "New password",
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        AccountPasswordField(
                            value = confirmPassword,
                            onValueChange = { confirmPassword = it; passwordMessage = null },
                            label = "Confirm new password",
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        SbButton(
                            text = "Change password",
                            onClick = {
                                passwordMessage = when {
                                    newPassword.length < 8 -> "New password must be at least 8 characters."
                                    newPassword != confirmPassword -> "New passwords do not match."
                                    else -> {
                                        viewModel.changePassword(currentPassword, newPassword)
                                        "Updating password..."
                                    }
                                }
                            },
                            enabled = currentPassword.isNotBlank() && newPassword.isNotBlank() && confirmPassword.isNotBlank() && !uiState.isLoading,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        passwordMessage?.let { message ->
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(message, color = if (message.startsWith("Password updated") || message.startsWith("Updating")) Accent else Danger, style = MaterialTheme.typography.bodySmall)
                        }
                        uiState.errorMessage?.let { message ->
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(message, color = Danger, style = MaterialTheme.typography.bodySmall)
                        }
                        uiState.successMessage?.let { message ->
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(message, color = Accent, style = MaterialTheme.typography.bodySmall)
                        }
                }
                }
                SettingsSection.UNLOCK -> unlockSection()
                SettingsSection.DEVICES -> {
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
                                var approvalPassword by remember { mutableStateOf("") }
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
                                Text(
                                    "Approving gives it your vault's encryption keys. Only approve if you are holding this device and started the pairing yourself.",
                                    color = TextMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                AccountPasswordField(
                                    value = approvalPassword,
                                    onValueChange = { approvalPassword = it },
                                    label = "Current password",
                                    enabled = !uiState.isPairingBusy,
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
                                        text = "Approve",
                                        onClick = { viewModel.approvePair(approvalPassword) },
                                        enabled = approvalPassword.isNotEmpty() && !uiState.isPairingBusy,
                                        modifier = Modifier.weight(1f),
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
                        uiState.pairError?.let {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(it, color = Danger, style = MaterialTheme.typography.bodySmall)
                        }
                        uiState.pairSuccess?.let {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(it, color = Accent, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    DevicesSection(session)
                }
                SettingsSection.RECOVERY -> RecoveryPhraseSection(session)
                SettingsSection.BACKUP -> {
                    AccountExportSection(session)
                    AccountRestoreSection(session)
                }
                SettingsSection.DELETE -> DeleteAccountSection(session, onDeleted = onAccountDeleted)
                SettingsSection.CONTACTS -> {
                    uiState.errorMessage?.let {
                        VaultSettingsNotice(message = it, tone = Danger, onDismiss = viewModel::clearMessages)
                    }
                    uiState.successMessage?.let {
                        VaultSettingsNotice(message = it, tone = Success, onDismiss = viewModel::clearMessages)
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
                    ContactImportExport(
                        addressBooks = uiState.addressBooks,
                        contacts = uiState.contacts,
                        selectedBookId = uiState.selectedBookId,
                        isLoading = uiState.isLoading,
                        onImport = viewModel::importContacts,
                        onExport = viewModel::exportContacts,
                    )
                    DateRemindersSection(session)
                }
            }
        }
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
                        Text(
                            "$queued change${if (queued == 1) "" else "s"} made on this device " +
                                "${if (queued == 1) "has" else "have"} not synced yet and will be lost.",
                            color = Danger,
                            style = MaterialTheme.typography.bodySmall,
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

    if (section == SettingsSection.CONTACTS) {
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

/** The account page's menu. Its own column, so the group labels set the spacing rather than the screen's gap. */
@Composable
private fun AccountMenu(
    username: String,
    server: String,
    deviceName: String,
    onOpenPage: (SettingsSection) -> Unit,
    onLock: () -> Unit,
    onSignOut: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        AccountHeader(
            username = username,
            server = server,
            caption = if (deviceName.isNotEmpty()) "Signed in on $deviceName" else "Signed in on this device",
        )

        MenuGroupLabel("Sign-in")
        MenuGroup {
            MenuRow(
                icon = Icons.Default.Badge,
                title = "Account name",
                description = "The name you sign in with",
                onClick = { onOpenPage(SettingsSection.PROFILE) },
            )
            MenuDivider()
            MenuRow(
                icon = Icons.Default.Password,
                title = "Password",
                description = "Change the password that unlocks your vault",
                onClick = { onOpenPage(SettingsSection.PASSWORD) },
            )
            MenuDivider()
            MenuRow(
                icon = Icons.Default.Fingerprint,
                title = "Unlock",
                description = "Fingerprint unlock, auto-lock and screenshots",
                onClick = { onOpenPage(SettingsSection.UNLOCK) },
            )
        }

        MenuGroupLabel("Devices and recovery")
        MenuGroup {
            MenuRow(
                icon = Icons.Default.Devices,
                title = "Devices",
                description = "Authorize a new device, manage paired ones",
                onClick = { onOpenPage(SettingsSection.DEVICES) },
            )
            MenuDivider()
            MenuRow(
                icon = Icons.Default.Key,
                title = "Recovery phrase",
                description = "Your 24 recovery words",
                onClick = { onOpenPage(SettingsSection.RECOVERY) },
            )
            MenuDivider()
            MenuRow(
                icon = Icons.Default.Backup,
                title = "Backup and restore",
                description = "Export or restore your whole account",
                onClick = { onOpenPage(SettingsSection.BACKUP) },
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
        SbButton(
            text = "Lock vault",
            onClick = onLock,
            icon = Icons.Default.Lock,
            modifier = Modifier.fillMaxWidth(),
            tone = ButtonTone.Secondary,
        )
        Spacer(modifier = Modifier.height(10.dp))
        SbButton(
            text = "Sign out of this device...",
            onClick = onSignOut,
            icon = Icons.AutoMirrored.Filled.Logout,
            modifier = Modifier.fillMaxWidth(),
            tone = ButtonTone.DangerSecondary,
        )
        Text(
            "Removes this device's keys from this phone. Your account and everything " +
                "in it stays on the server.",
            color = TextMuted,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp),
        )

        MenuGroupLabel("Danger zone")
        MenuGroup {
            MenuRow(
                icon = Icons.Default.DeleteForever,
                title = "Delete account",
                description = "Remove your account from the server for good",
                tint = Danger,
                onClick = { onOpenPage(SettingsSection.DELETE) },
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}
