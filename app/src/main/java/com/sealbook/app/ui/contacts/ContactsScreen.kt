package com.sealbook.app.ui.contacts

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.R
import com.sealbook.app.data.model.Contact
import com.sealbook.app.data.model.ContactDraft
import com.sealbook.app.data.model.DEFAULT_ADDRESS_BOOK_ID
import com.sealbook.app.data.model.Session
import com.sealbook.app.sync.SealbookContactSources
import com.sealbook.app.ui.components.SealbookTab
import com.sealbook.app.ui.components.SealbookTabBar
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.ContactsViewModel
import com.sealbook.app.viewmodel.ContactsViewModelFactory

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactsScreen(
    session: Session,
    onLock: () -> Unit,
    onSettings: () -> Unit,
    onNavigateCalendar: () -> Unit,
    viewModel: ContactsViewModel = viewModel(factory = ContactsViewModelFactory(session))
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    var addressBookMenuExpanded by remember { mutableStateOf(false) }
    var showAddMenu by remember { mutableStateOf(false) }
    var showNewAddressBook by remember { mutableStateOf(false) }

    // Alphabetically sorted & filtered contacts
    val filteredContacts = remember(
        uiState.contacts,
        uiState.searchQuery,
        uiState.selectedBookId,
        uiState.addressBooks,
    ) {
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
                // Everything the web client searches: every email and phone rather
                // than just the first, job titles as well as employers, and the
                // address book's name.
                val haystack = buildList {
                    add(contact.name)
                    contact.nickname?.let { add(it) }
                    contact.email?.let { add(it) }
                    contact.emails.forEach { add(it.value) }
                    contact.phones.forEach { add(it.value) }
                    contact.work.forEach { add("${it.organization} ${it.title ?: ""}") }
                    add(uiState.addressBooks.firstOrNull { it.id == contact.addressBookId }?.name ?: "")
                }.joinToString(" ").lowercase()
                haystack.contains(query)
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

                // Keep the primary controls visible together on narrow screens.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Background)
                        .border(
                            width = 1.dp,
                            color = Line,
                            shape = androidx.compose.ui.graphics.RectangleShape
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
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

                    }

                    IconButton(
                        onClick = {
                            viewModel.loadVault()
                            SealbookContactSources.syncNow(context, session)
                        },
                        modifier = Modifier.size(40.dp)
                    ) {
                        if (uiState.isLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Accent, strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh vault", tint = TextMuted, modifier = Modifier.size(20.dp))
                        }
                    }

                    IconButton(onClick = onSettings, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings", tint = TextMuted, modifier = Modifier.size(20.dp))
                    }

                    Button(
                            onClick = onLock,
                            colors = ButtonDefaults.buttonColors(containerColor = Surface, contentColor = TextPrimary),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
                            modifier = Modifier.height(36.dp)
                        ) {
                            Text("Lock", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                }
            }
        },
        bottomBar = {
            SealbookTabBar(
                current = SealbookTab.CONTACTS,
                onSelect = { tab -> if (tab == SealbookTab.CALENDAR) onNavigateCalendar() },
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ExposedDropdownMenuBox(
                    expanded = addressBookMenuExpanded,
                    onExpandedChange = { addressBookMenuExpanded = it },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = if (uiState.selectedBookId == "all") {
                            "All Books"
                        } else {
                            uiState.addressBooks.firstOrNull { it.id == uiState.selectedBookId }?.name ?: "Select address book"
                        },
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Address book", fontSize = 11.sp) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = addressBookMenuExpanded) },
                        leadingIcon = { Icon(Icons.Default.Book, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        singleLine = true,
                        textStyle = LocalTextStyle.current.copy(
                            fontSize = 13.sp,
                            lineHeight = 20.sp,
                            textAlign = TextAlign.Start
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AccentDim,
                            unfocusedBorderColor = Line,
                            focusedContainerColor = Panel,
                            unfocusedContainerColor = Panel,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedLabelColor = Accent,
                            unfocusedLabelColor = TextMuted
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                            .height(64.dp)
                    )

                    ExposedDropdownMenu(
                        expanded = addressBookMenuExpanded,
                        onDismissRequest = { addressBookMenuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("All Books") },
                            onClick = {
                                viewModel.setSelectedBook("all")
                                addressBookMenuExpanded = false
                            }
                        )
                        uiState.addressBooks.forEach { book ->
                            DropdownMenuItem(
                                text = { Text(book.name) },
                                onClick = {
                                    viewModel.setSelectedBook(book.id)
                                    addressBookMenuExpanded = false
                                }
                            )
                        }
                    }
                }

            }

            // Search Bar
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (uiState.contacts.isNotEmpty()) {
                OutlinedTextField(
                    value = uiState.searchQuery,
                    onValueChange = { viewModel.setSearchQuery(it) },
                    placeholder = { Text("Search ${uiState.contacts.size} Contacts", color = TextMuted, fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextMuted, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (uiState.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear", tint = TextMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    },
                    singleLine = true,
                    textStyle = LocalTextStyle.current.copy(
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        textAlign = TextAlign.Start
                    ),
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentDim,
                        unfocusedBorderColor = Line,
                        focusedContainerColor = Panel,
                        unfocusedContainerColor = Panel,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.weight(1f).height(52.dp)
                )
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }

                IconButton(
                    onClick = { showAddMenu = true },
                    modifier = Modifier
                        .height(52.dp)
                        .width(84.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Accent)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = Background, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Add", color = Background, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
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
            onSave = { draft, id -> viewModel.saveContact(draft, id) },
            onDelete = { viewModel.deleteContact(contact.id) }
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
            onDeleteBook = { id, destination -> viewModel.deleteAddressBook(id, destination) }
        )
    }

    if (showAddMenu) {
        AddContactMenuDialog(
            onDismiss = { showAddMenu = false },
            onAddContact = {
                showAddMenu = false
                viewModel.openAddContact()
            },
            onAddAddressBook = {
                showAddMenu = false
                showNewAddressBook = true
            }
        )
    }

    if (showNewAddressBook) {
        CreateAddressBookDialog(
            onDismiss = { showNewAddressBook = false },
            onCreate = {
                showNewAddressBook = false
                viewModel.createAddressBook(it)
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
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Profile Picture Avatar badge
        ContactAvatar(
            name = contact.name,
            avatar = contact.avatar,
            size = 44.dp
        )

        Spacer(modifier = Modifier.width(14.dp))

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
