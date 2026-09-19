package com.sealbook.app.ui.contacts

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.R
import com.sealbook.app.data.model.Contact
import com.sealbook.app.data.model.ContactDraft
import com.sealbook.app.data.model.DEFAULT_ADDRESS_BOOK_ID
import com.sealbook.app.data.model.Session
import com.sealbook.app.ui.settings.SettingsDialog
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.ContactsViewModel
import com.sealbook.app.viewmodel.ContactsViewModelFactory

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactsScreen(
    session: Session,
    onLock: () -> Unit,
    viewModel: ContactsViewModel = viewModel(factory = ContactsViewModelFactory(session))
) {
    val uiState by viewModel.uiState.collectAsState()

    // Alphabetically sorted & filtered contacts
    val filteredContacts = remember(uiState.contacts, uiState.searchQuery, uiState.selectedBookId) {
        val inBook = if (uiState.selectedBookId == "all") {
            uiState.contacts
        } else {
            uiState.contacts.filter { it.addressBookId == uiState.selectedBookId }
        }
        val query = uiState.searchQuery.trim().lowercase()
        val matches = if (query.isEmpty()) {
            inBook
        } else {
            inBook.filter { contact ->
                contact.name.lowercase().contains(query) ||
                    (contact.nickname?.lowercase()?.contains(query) == true) ||
                    (contact.email?.lowercase()?.contains(query) == true) ||
                    contact.phones.any { it.value.contains(query) } ||
                    contact.work.any { it.organization.lowercase().contains(query) }
            }
        }
        matches.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name.trim().ifEmpty { "Untitled" } })
    }

    // Grouped by initial letter (A-Z, #)
    val groupedContacts = remember(filteredContacts) {
        filteredContacts.groupBy { contact ->
            val firstChar = contact.name.trim().firstOrNull()?.uppercaseChar() ?: '#'
            if (firstChar in 'A'..'Z') firstChar else '#'
        }
    }

    Scaffold(
        containerColor = Background,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Background)
                    .statusBarsPadding()
            ) {
                // Top glowing accent line matching web
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    Accent.copy(alpha = 0.6f),
                                    Accent,
                                    Accent.copy(alpha = 0.6f)
                                )
                            )
                        )
                )

                // Header bar matching web
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Background)
                        .border(
                            width = 1.dp,
                            color = Line,
                            shape = androidx.compose.ui.graphics.RectangleShape
                        )
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f, fill = false)
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_sealbook_logo),
                            contentDescription = null,
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Sealbook",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary,
                                letterSpacing = (-0.3).sp
                            )
                            Text(
                                text = "@${session.state.username}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(onClick = { viewModel.loadVault() }) {
                            if (uiState.isLoading) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Accent, strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = TextMuted, modifier = Modifier.size(20.dp))
                            }
                        }

                        IconButton(onClick = { viewModel.openImportExportDialog() }) {
                            Icon(Icons.Default.SwapVert, contentDescription = "Import & Export", tint = TextMuted, modifier = Modifier.size(20.dp))
                        }

                        IconButton(onClick = { viewModel.openSettingsDialog() }) {
                            Icon(Icons.Default.Settings, contentDescription = "Settings", tint = TextMuted, modifier = Modifier.size(20.dp))
                        }

                        Button(
                            onClick = onLock,
                            colors = ButtonDefaults.buttonColors(containerColor = Surface, contentColor = TextPrimary),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text("Lock", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(14.dp))

            // Address Book Filter Chips Row & Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Address Book Filter Chips Row
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item {
                        FilterChip(
                            selected = uiState.selectedBookId == "all",
                            onClick = { viewModel.setSelectedBook("all") },
                            label = { Text("All Books", fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Accent,
                                selectedLabelColor = Background,
                                containerColor = Panel,
                                labelColor = TextMuted
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = uiState.selectedBookId == "all",
                                borderColor = Line
                            )
                        )
                    }
                    items(uiState.addressBooks) { book ->
                        FilterChip(
                            selected = uiState.selectedBookId == book.id,
                            onClick = { viewModel.setSelectedBook(book.id) },
                            label = { Text(book.name, fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Accent,
                                selectedLabelColor = Background,
                                containerColor = Panel,
                                labelColor = TextMuted
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = uiState.selectedBookId == book.id,
                                borderColor = Line
                            )
                        )
                    }
                }

                // Manage Address Books Button
                IconButton(
                    onClick = { viewModel.openAddressBookDialog() },
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Panel)
                        .border(1.dp, Line, RoundedCornerShape(10.dp))
                ) {
                    Icon(Icons.Default.Book, contentDescription = "Manage Address Books", tint = TextMuted, modifier = Modifier.size(18.dp))
                }

                // Add Contact Button matching web
                IconButton(
                    onClick = { viewModel.openAddContact() },
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Accent)
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add Contact", tint = Background, modifier = Modifier.size(20.dp))
                }
            }

            // Search Bar
            if (uiState.contacts.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = uiState.searchQuery,
                    onValueChange = { viewModel.setSearchQuery(it) },
                    placeholder = { Text("Search contacts…", color = TextMuted, fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextMuted, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (uiState.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear", tint = TextMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentDim,
                        unfocusedBorderColor = Line,
                        focusedContainerColor = Panel,
                        unfocusedContainerColor = Panel,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Notifications / Messages
            if (uiState.errorMessage != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Surface),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                ) {
                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = Danger, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = uiState.errorMessage ?: "",
                            color = Danger,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { viewModel.clearMessages() }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = TextMuted, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }

            if (uiState.successMessage != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Surface),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                ) {
                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = uiState.successMessage ?: "",
                            color = TextPrimary,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { viewModel.clearMessages() }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = TextMuted, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }

            // Contact List or Empty State
            if (filteredContacts.isEmpty() && !uiState.isLoading) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(bottom = 60.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(76.dp)
                                .clip(CircleShape)
                                .background(Surface)
                                .border(1.dp, Line, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Person,
                                contentDescription = null,
                                tint = TextMuted.copy(alpha = 0.5f),
                                modifier = Modifier.size(34.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(18.dp))

                        Text(
                            text = if (uiState.searchQuery.isEmpty()) "No contacts yet" else "No matching contacts",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            fontWeight = FontWeight.Medium,
                            fontSize = 15.sp
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        Text(
                            text = if (uiState.searchQuery.isEmpty()) "Add your first contact to get started." else "Try adjusting your search query.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )

                        if (uiState.searchQuery.isEmpty()) {
                            Spacer(modifier = Modifier.height(20.dp))
                            Button(
                                onClick = { viewModel.openAddContact() },
                                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Add contact", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = "${filteredContacts.size} ${if (filteredContacts.size == 1) "CONTACT" else "CONTACTS"}${if (uiState.searchQuery.isNotEmpty()) " FOUND" else ""}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        letterSpacing = 1.4.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = TextMuted.copy(alpha = 0.6f),
                    modifier = Modifier.padding(bottom = 6.dp)
                )

                // Alphabetically grouped contacts list
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 32.dp)
                ) {
                    groupedContacts.forEach { (initial, contactsInGroup) ->
                        item(key = "section_$initial") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(Surface)
                                        .border(1.dp, Line, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = initial.toString(),
                                        color = Accent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                HorizontalDivider(
                                    thickness = 1.dp,
                                    color = Line.copy(alpha = 0.5f),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        items(contactsInGroup, key = { it.id }) { contact ->
                            WebContactRow(
                                contact = contact,
                                onClick = { viewModel.selectContact(contact) }
                            )
                            HorizontalDivider(thickness = 1.dp, color = Line)
                        }
                    }
                }
            }
        }
    }

    // Detail Dialog
    uiState.selectedContact?.let { contact ->
        ContactDetailDialog(
            contact = contact,
            addressBooks = uiState.addressBooks,
            onDismiss = { viewModel.selectContact(null) },
            onEdit = { viewModel.openEditContact(contact) },
            onDelete = { viewModel.deleteContact(contact.id) }
        )
    }

    // Add Contact Dialog
    if (uiState.isAddingContact) {
        val targetBook = if (uiState.selectedBookId != "all") uiState.selectedBookId else DEFAULT_ADDRESS_BOOK_ID
        ContactFormDialog(
            initialDraft = ContactDraft(addressBookId = targetBook),
            existingId = null,
            addressBooks = uiState.addressBooks,
            isLoading = uiState.isLoading,
            onDismiss = { viewModel.closeAddContact() },
            onSave = { draft, _ -> viewModel.saveContact(draft, null) }
        )
    }

    // Edit Contact Dialog
    uiState.editingContact?.let { contact ->
        ContactFormDialog(
            initialDraft = contact.toDraft(),
            existingId = contact.id,
            addressBooks = uiState.addressBooks,
            isLoading = uiState.isLoading,
            onDismiss = { viewModel.closeEditContact() },
            onSave = { draft, id -> viewModel.saveContact(draft, id) }
        )
    }

    // Address Books Dialog
    if (uiState.showAddressBookDialog) {
        AddressBookDialog(
            addressBooks = uiState.addressBooks,
            contacts = uiState.contacts,
            isLoading = uiState.isLoading,
            onDismiss = { viewModel.closeAddressBookDialog() },
            onCreateBook = { name -> viewModel.createAddressBook(name) },
            onRenameBook = { id, name -> viewModel.renameAddressBook(id, name) },
            onDeleteBook = { id -> viewModel.deleteAddressBook(id) }
        )
    }

    // Import / Export Dialog
    if (uiState.showImportExportDialog) {
        ImportExportDialog(
            addressBooks = uiState.addressBooks,
            selectedBookId = uiState.selectedBookId,
            isLoading = uiState.isLoading,
            onDismiss = { viewModel.closeImportExportDialog() },
            onImport = { drafts, bookId -> viewModel.importContacts(drafts, bookId) },
            onExport = { fmt, bookId -> viewModel.exportContacts(fmt, bookId) }
        )
    }

    // Settings Dialog
    if (uiState.showSettingsDialog) {
        SettingsDialog(
            session = session,
            pairPreview = uiState.pairPreview,
            isPairingBusy = uiState.isPairingBusy,
            pairError = uiState.pairError,
            pairSuccess = uiState.pairSuccess,
            onDismiss = { viewModel.closeSettingsDialog() },
            onPreviewPair = { code -> viewModel.previewPair(code) },
            onApprovePair = { viewModel.approvePair() },
            onCancelPair = { viewModel.cancelPair() },
            onOpenAddressBooks = {
                viewModel.closeSettingsDialog()
                viewModel.openAddressBookDialog()
            },
            onOpenImportExport = {
                viewModel.closeSettingsDialog()
                viewModel.openImportExportDialog()
            },
            onLock = {
                viewModel.closeSettingsDialog()
                onLock()
            }
        )
    }
}

// Contact Row matching ContactCard.tsx in web, with ContactAvatar component
@Composable
fun WebContactRow(contact: Contact, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Profile Picture Avatar badge
        ContactAvatar(
            name = contact.name,
            avatar = contact.avatar,
            size = 40.dp
        )

        Spacer(modifier = Modifier.width(12.dp))

        // Name and details
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = contact.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = TextPrimary,
                    letterSpacing = (-0.2).sp
                )
                if (!contact.pronouns.isNullOrBlank()) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "(${contact.pronouns})",
                        color = TextMuted,
                        fontSize = 11.sp
                    )
                }
            }
            val sub = contact.work.firstOrNull()?.organization
                ?: contact.email
                ?: contact.phones.firstOrNull()?.value
            if (sub != null) {
                Text(
                    text = sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    fontSize = 12.sp
                )
            }
        }

        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Line, modifier = Modifier.size(18.dp))
    }
}
