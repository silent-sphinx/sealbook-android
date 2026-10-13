package com.sealbook.app.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.ui.contacts.AddressBookDialog
import com.sealbook.app.ui.contacts.ImportExportDialog
import com.sealbook.app.ui.contacts.formTextFieldColors
import com.sealbook.app.ui.theme.*
import com.sealbook.app.sync.SealbookContactSources
import com.sealbook.app.viewmodel.ContactsViewModel
import com.sealbook.app.viewmodel.ContactsViewModelFactory
import androidx.lifecycle.viewmodel.compose.viewModel

enum class SettingsSection { ALL, ACCOUNT, CONTACTS }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    session: Session,
    onBack: () -> Unit,
    onLock: () -> Unit,
    onSignOut: () -> Unit = {},
    onPasswordChanged: (DeviceState) -> Unit = {},
    section: SettingsSection = SettingsSection.ALL,
    // Fingerprint unlock lives on the auth view model, which this screen does not hold.
    unlockSection: @Composable () -> Unit = {},
    viewModel: ContactsViewModel = viewModel(
        factory = ContactsViewModelFactory(session) { state ->
            onPasswordChanged(state)
            onLock()
        }
    )
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    var pairCodeInput by remember { mutableStateOf("") }
    var currentPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var passwordMessage by remember { mutableStateOf<String?>(null) }
    var sourceMessage by remember { mutableStateOf<String?>(null) }
    var syncEnabled by remember { mutableStateOf(SealbookContactSources.isEnabled(context)) }
    var syncBookIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var syncBooksInitialized by remember { mutableStateOf(false) }
    var knownBookIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var syncBooksMenuExpanded by remember { mutableStateOf(false) }
    var showSignOutConfirm by remember { mutableStateOf(false) }
    if (section != SettingsSection.ACCOUNT) LaunchedEffect(uiState.addressBooks) {
        val currentBookIds = uiState.addressBooks.map { it.id }.toSet()
        if (!syncBooksInitialized) {
            val enabledBookIds = SealbookContactSources.enabledBookIds(context).intersect(currentBookIds)
            syncBookIds = enabledBookIds
            knownBookIds = currentBookIds
            syncBooksInitialized = currentBookIds.isNotEmpty()
            if (syncEnabled && enabledBookIds.isNotEmpty()) {
                SealbookContactSources.enable(context, session, uiState.addressBooks, enabledBookIds)
            }
        } else {
            val newBookIds = currentBookIds - knownBookIds
            if (syncEnabled && newBookIds.isNotEmpty()) {
                syncBookIds += newBookIds
                SealbookContactSources.enable(context, session, uiState.addressBooks, syncBookIds + newBookIds)
                sourceMessage = "New address books added to phone Contacts."
            }
            knownBookIds = currentBookIds
        }
    }
    val contactPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions[Manifest.permission.WRITE_CONTACTS] == true) {
            SealbookContactSources.enable(context, session, uiState.addressBooks, syncBookIds)
            syncEnabled = true
            sourceMessage = "Sealbook address books are now available in Contacts."
        } else {
            sourceMessage = "Contacts permission is required to expose Sealbook sources."
        }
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
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                }
                Text("Settings", color = TextPrimary, style = MaterialTheme.typography.titleLarge)
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (section != SettingsSection.CONTACTS) SettingsSection {
                Text(session.state.username, color = TextPrimary, style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(4.dp))
                Text(session.state.server, color = TextMuted, style = MaterialTheme.typography.bodySmall)
                Spacer(modifier = Modifier.height(12.dp))
                Text("Device ID", color = TextMuted, style = MaterialTheme.typography.labelSmall)
                Text(session.state.deviceId, color = TextPrimary, style = MaterialTheme.typography.bodySmall)
            }

            if (section != SettingsSection.CONTACTS) unlockSection()

            if (section != SettingsSection.ACCOUNT) {
                ContactDetailSection(session)
            }
            if (section != SettingsSection.ACCOUNT) {
                SettingsAction(
                    icon = Icons.Default.SwapVert,
                    title = "Import and export",
                    description = "Move contacts into or out of your encrypted vault.",
                    onClick = { viewModel.openImportExportDialog() }
                )
                SettingsAction(
                    icon = Icons.Default.Book,
                    title = "Manage address books",
                    description = "Create, rename, or remove address books.",
                    onClick = { viewModel.openAddressBookDialog() }
                )
            }
            if (section != SettingsSection.CONTACTS) SettingsSection {
                Text("Change password", color = TextPrimary, style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    "Update the password used to unlock this device and protect your encrypted vault.",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = currentPassword,
                    onValueChange = { currentPassword = it; passwordMessage = null },
                    label = { Text("Current password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = formTextFieldColors()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = newPassword,
                    onValueChange = { newPassword = it; passwordMessage = null },
                    label = { Text("New password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = formTextFieldColors()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it; passwordMessage = null },
                    label = { Text("Confirm new password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = formTextFieldColors()
                )
                Spacer(modifier = Modifier.height(10.dp))
                Button(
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
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background)
                ) {
                    Text("Change password")
                }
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
            if (section != SettingsSection.ACCOUNT) SettingsSection {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 16.dp)
                    ) {
                        Text("Sync with phone Contacts", color = TextPrimary, style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Expose selected address books as read-only contact sources.", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(
                        checked = syncEnabled,
                        onCheckedChange = { checked ->
                            if (!checked) {
                                SealbookContactSources.disable(context)
                                syncEnabled = false
                                sourceMessage = "Sealbook sources removed from phone Contacts."
                            } else {
                                val hasWritePermission = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.WRITE_CONTACTS
                                ) == PackageManager.PERMISSION_GRANTED
                                if (hasWritePermission) {
                                    SealbookContactSources.enable(context, session, uiState.addressBooks, syncBookIds)
                                    syncEnabled = true
                                    sourceMessage = "Sealbook address books are now available in Contacts."
                                } else {
                                    contactPermissionLauncher.launch(
                                        arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
                                    )
                                }
                            }
                        }
                    )
                }
                if (syncEnabled) {
                    Spacer(modifier = Modifier.height(12.dp))
                    ExposedDropdownMenuBox(
                        expanded = syncBooksMenuExpanded,
                        onExpandedChange = { syncBooksMenuExpanded = it }
                    ) {
                        OutlinedTextField(
                            value = uiState.addressBooks
                                .filter { it.id in syncBookIds }
                                .joinToString(", ") { it.name }
                                .ifBlank { "Select address books" },
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Address books") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = syncBooksMenuExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth(),
                            colors = formTextFieldColors()
                        )
                        ExposedDropdownMenu(
                            expanded = syncBooksMenuExpanded,
                            onDismissRequest = { syncBooksMenuExpanded = false }
                        ) {
                            uiState.addressBooks.forEach { book ->
                                val selected = book.id in syncBookIds
                                DropdownMenuItem(
                                    text = { Text(book.name, color = TextPrimary) },
                                    leadingIcon = {
                                        if (selected) Icon(Icons.Default.Check, contentDescription = null, tint = Accent)
                                    },
                                    onClick = {
                                        val updatedIds = if (selected) syncBookIds - book.id else syncBookIds + book.id
                                        syncBookIds = updatedIds
                                        SealbookContactSources.enable(context, session, uiState.addressBooks, updatedIds)
                                        sourceMessage = "Phone Contacts sync updated."
                                    }
                                )
                            }
                        }
                    }
                }
                sourceMessage?.let { message ->
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(message, color = Accent, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (section != SettingsSection.CONTACTS) SettingsSection {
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
                if (uiState.pairPreview == null) {
                    OutlinedTextField(
                        value = pairCodeInput,
                        onValueChange = { pairCodeInput = it },
                        placeholder = { Text("Pairing code", color = TextMuted) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = formTextFieldColors()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = { viewModel.previewPair(pairCodeInput) },
                        enabled = pairCodeInput.isNotBlank() && !uiState.isPairingBusy,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background)
                    ) {
                        Text("Verify pairing code")
                    }
                } else {
                    Text("Confirmation code", color = TextMuted, style = MaterialTheme.typography.labelSmall)
                    Text(uiState.pairPreview?.confirm ?: "", color = Accent, style = MaterialTheme.typography.titleLarge)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { viewModel.cancelPair() }, modifier = Modifier.weight(1f)) {
                            Text("Cancel")
                        }
                        Button(
                            onClick = { viewModel.approvePair() },
                            enabled = !uiState.isPairingBusy,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background)
                        ) {
                            Text("Approve")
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

            if (section != SettingsSection.CONTACTS) {
                AccountExportSection(session)
            }

            if (section != SettingsSection.CONTACTS) {
                Button(
                    onClick = onLock,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Surface, contentColor = Danger)
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Lock vault")
                }

                OutlinedButton(
                    onClick = { showSignOutConfirm = true },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(10.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Line),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Danger),
                ) {
                    Text("Sign out of this device...")
                }
                Text(
                    "Removes this device's keys from this phone. Your account and everything " +
                        "in it stays on the server.",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }

    if (showSignOutConfirm) {
        AlertDialog(
            onDismissRequest = { showSignOutConfirm = false },
            containerColor = Panel,
            shape = RoundedCornerShape(14.dp),
            title = { Text("Sign out of this device?", color = TextPrimary) },
            text = {
                Text(
                    "This device's keys are removed from this phone. Nothing is deleted from " +
                        "your account. To get back in you will need to pair from another " +
                        "signed-in device, or use your 24 recovery words.",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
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

    if (uiState.showImportExportDialog) {
        ImportExportDialog(
            addressBooks = uiState.addressBooks,
            selectedBookId = uiState.selectedBookId,
            isLoading = uiState.isLoading,
            importProgress = uiState.importProgress,
            onDismiss = { viewModel.closeImportExportDialog() },
            onImport = { drafts, bookId -> viewModel.importContacts(drafts, bookId) },
            onExport = { format, bookId -> viewModel.exportContacts(format, bookId) }
        )
    }

    if (uiState.showAddressBookDialog) {
        AddressBookDialog(
            addressBooks = uiState.addressBooks,
            contacts = uiState.contacts,
            isLoading = uiState.isLoading,
            onDismiss = { viewModel.closeAddressBookDialog() },
            onCreateBook = { viewModel.createAddressBook(it) },
            onRenameBook = { id, name -> viewModel.renameAddressBook(id, name) },
            onDeleteBook = { id, destination -> viewModel.deleteAddressBook(id, destination) }
        )
    }
}

@Composable
internal fun SettingsSection(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = Panel,
        shape = RoundedCornerShape(12.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Line),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), content = content)
    }
}

@Composable
private fun SettingsAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String,
    onClick: () -> Unit
) {
    OutlinedCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = Panel),
        border = androidx.compose.foundation.BorderStroke(1.dp, Line)
    ) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = Accent)
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(title, color = TextPrimary, style = MaterialTheme.typography.titleMedium)
                Text(description, color = TextMuted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
