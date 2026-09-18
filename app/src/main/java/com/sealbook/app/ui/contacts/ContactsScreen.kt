package com.sealbook.app.ui.contacts

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.R
import com.sealbook.app.data.model.Contact
import com.sealbook.app.data.model.Session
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

    val filteredContacts = remember(uiState.contacts, uiState.searchQuery, uiState.selectedBookId) {
        uiState.contacts.filter { contact ->
            val matchesBook = uiState.selectedBookId == "all" || contact.addressBookId == uiState.selectedBookId
            val query = uiState.searchQuery.trim().lowercase()
            val matchesQuery = query.isEmpty() ||
                contact.name.lowercase().contains(query) ||
                (contact.email?.lowercase()?.contains(query) == true) ||
                contact.phones.any { it.value.contains(query) } ||
                contact.work.any { it.organization.lowercase().contains(query) }
            matchesBook && matchesQuery
        }
    }

    Scaffold(
        containerColor = Background,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Top 2px glowing accent gradient line matching web: bg-gradient-to-r from-accent/60 via-accent to-accent/60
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

                // Header bar matching web: border-b border-line bg-bg/80
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Background)
                        .border(
                            width = 1.dp,
                            color = Line,
                            shape = androidx.compose.ui.graphics.RectangleShape
                        )
                        .padding(horizontal = 20.dp, vertical = 14.dp),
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

                        Button(
                            onClick = onLock,
                            colors = ButtonDefaults.buttonColors(containerColor = Surface, contentColor = TextPrimary),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text("Lock", fontSize = 13.sp, fontWeight = FontWeight.Medium)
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
                .padding(horizontal = 20.dp)
        ) {
            Spacer(modifier = Modifier.height(16.dp))

            // Address Book + Add Contact Button Row matching web:
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Address Book Filter Chips Row
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        FilterChip(
                            selected = uiState.selectedBookId == "all",
                            onClick = { viewModel.setSelectedBook("all") },
                            label = { Text("All Books", fontSize = 13.sp) },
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
                            label = { Text(book.name, fontSize = 13.sp) },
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

                // Add Contact Button matching web: h-[42px] w-[42px] rounded-xl bg-accent text-bg
                IconButton(
                    onClick = { viewModel.openAddDialog() },
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Accent)
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add Contact", tint = Background, modifier = Modifier.size(22.dp))
                }
            }

            // Search Bar matching web searchField
            if (uiState.contacts.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = uiState.searchQuery,
                    onValueChange = { viewModel.setSearchQuery(it) },
                    placeholder = { Text("Search contacts…", color = TextMuted, fontSize = 14.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextMuted, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (uiState.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear", tint = TextMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentDim,
                        unfocusedBorderColor = Line,
                        focusedContainerColor = Panel,
                        unfocusedContainerColor = Panel,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (uiState.errorMessage != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Surface),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
                ) {
                    Text(
                        text = uiState.errorMessage ?: "",
                        color = Danger,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // Contact List or Empty State matching web
            if (filteredContacts.isEmpty() && !uiState.isLoading) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(bottom = 60.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        // EmptyContacts circle icon container: flex h-20 w-20 items-center justify-center rounded-full bg-surface border border-line
                        Box(
                            modifier = Modifier
                                .size(80.dp)
                                .clip(CircleShape)
                                .background(Surface)
                                .border(1.dp, Line, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Person,
                                contentDescription = null,
                                tint = TextMuted.copy(alpha = 0.5f),
                                modifier = Modifier.size(36.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(20.dp))

                        Text(
                            text = if (uiState.searchQuery.isEmpty()) "No contacts yet" else "No matching contacts",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            fontWeight = FontWeight.Medium,
                            fontSize = 16.sp
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        Text(
                            text = if (uiState.searchQuery.isEmpty()) "Add your first contact to get started." else "Try adjusting your search query.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )

                        if (uiState.searchQuery.isEmpty()) {
                            Spacer(modifier = Modifier.height(24.dp))
                            Button(
                                onClick = { viewModel.openAddDialog() },
                                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Add contact", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            }
                        }
                    }
                }
            } else {
                // Header count: uppercase tracking-[0.14em] text-mute/60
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

                // List matching web divide-y divide-line
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 32.dp)
                ) {
                    items(filteredContacts, key = { it.id }) { contact ->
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

    // Detail Dialog
    uiState.selectedContact?.let { contact ->
        ContactDetailDialog(
            contact = contact,
            onDismiss = { viewModel.selectContact(null) }
        )
    }

    // Add Contact Dialog
    if (uiState.showAddDialog) {
        AddContactDialog(
            isLoading = uiState.isLoading,
            onDismiss = { viewModel.closeAddDialog() },
            onSave = { name, email, phone, org, title ->
                viewModel.addContact(name, email, phone, org, title)
            }
        )
    }
}

// Contact Row matching ContactCard.tsx in web
@Composable
fun WebContactRow(contact: Contact, onClick: () -> Unit) {
    val (bgHsl, textHsl) = remember(contact.name) {
        var hash = 0
        for (c in contact.name) {
            hash = c.code + ((hash shl 5) - hash)
        }
        val hue = (kotlin.math.abs(hash) % 360).toFloat()
        val bgArgb = ColorUtils.HSLToColor(floatArrayOf(hue, 0.30f, 0.25f))
        val textArgb = ColorUtils.HSLToColor(floatArrayOf(hue, 0.40f, 0.75f))
        Pair(Color(bgArgb), Color(textArgb))
    }

    val initials = remember(contact.name) {
        val parts = contact.name.trim().split(Regex("\\s+"))
        if (parts.size >= 2) {
            "${parts.first().take(1)}${parts.last().take(1)}".uppercase()
        } else {
            contact.name.take(1).uppercase().ifBlank { "?" }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Initials badge matching web
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(bgHsl),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initials,
                color = textHsl,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        // Name and details
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = contact.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = TextPrimary,
                letterSpacing = (-0.2).sp
            )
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

@Composable
fun ContactDetailDialog(contact: Contact, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(R.drawable.ic_sealbook_logo),
                    contentDescription = null,
                    modifier = Modifier.size(36.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = contact.name,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (!contact.nickname.isNullOrBlank()) {
                        Text(
                            text = "\"${contact.nickname}\"",
                            color = TextMuted,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                if (contact.emails.isNotEmpty()) {
                    Text("EMAILS", style = MaterialTheme.typography.labelSmall, color = TextMuted, letterSpacing = 1.sp)
                    Spacer(modifier = Modifier.height(4.dp))
                    contact.emails.forEach { e ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                            Icon(Icons.Default.Email, contentDescription = null, tint = Accent, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(e.value, color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                }

                if (contact.phones.isNotEmpty()) {
                    Text("PHONES", style = MaterialTheme.typography.labelSmall, color = TextMuted, letterSpacing = 1.sp)
                    Spacer(modifier = Modifier.height(4.dp))
                    contact.phones.forEach { p ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                            Icon(Icons.Default.Phone, contentDescription = null, tint = Accent, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(p.value, color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                }

                if (contact.work.isNotEmpty()) {
                    Text("WORK", style = MaterialTheme.typography.labelSmall, color = TextMuted, letterSpacing = 1.sp)
                    Spacer(modifier = Modifier.height(4.dp))
                    contact.work.forEach { w ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                            Icon(Icons.Default.Business, contentDescription = null, tint = Accent, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                if (w.title != null) "${w.title} at ${w.organization}" else w.organization,
                                color = TextPrimary,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                }

                if (contact.address != null) {
                    Text("ADDRESS", style = MaterialTheme.typography.labelSmall, color = TextMuted, letterSpacing = 1.sp)
                    Spacer(modifier = Modifier.height(4.dp))
                    val addr = contact.address
                    val parts = listOfNotNull(addr.street1, addr.street2, addr.locality, addr.region, addr.postcode, addr.country)
                    parts.forEach { line ->
                        Text(line, color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                }

                Text(
                    text = "ID: ${contact.id}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = TextMuted,
                    fontSize = 10.sp
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = Accent)
            }
        }
    )
}

@Composable
fun AddContactDialog(
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onSave: (name: String, email: String, phone: String, org: String, title: String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var organization by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        title = {
            Text("New contact", color = TextPrimary, fontWeight = FontWeight.SemiBold)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(text = "Full Name", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentDim,
                        unfocusedBorderColor = Line,
                        focusedContainerColor = Background,
                        unfocusedContainerColor = Background,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )

                Spacer(modifier = Modifier.height(12.dp))

                Text(text = "Email Address", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    singleLine = true,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentDim,
                        unfocusedBorderColor = Line,
                        focusedContainerColor = Background,
                        unfocusedContainerColor = Background,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )

                Spacer(modifier = Modifier.height(12.dp))

                Text(text = "Phone Number", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    singleLine = true,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentDim,
                        unfocusedBorderColor = Line,
                        focusedContainerColor = Background,
                        unfocusedContainerColor = Background,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )

                Spacer(modifier = Modifier.height(12.dp))

                Text(text = "Organization", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedTextField(
                    value = organization,
                    onValueChange = { organization = it },
                    singleLine = true,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentDim,
                        unfocusedBorderColor = Line,
                        focusedContainerColor = Background,
                        unfocusedContainerColor = Background,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )

                Spacer(modifier = Modifier.height(12.dp))

                Text(text = "Job Title", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    singleLine = true,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentDim,
                        unfocusedBorderColor = Line,
                        focusedContainerColor = Background,
                        unfocusedContainerColor = Background,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, email, phone, organization, title) },
                enabled = name.isNotBlank() && !isLoading,
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                shape = RoundedCornerShape(8.dp)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Background, strokeWidth = 2.dp)
                } else {
                    Text("Save contact", fontWeight = FontWeight.SemiBold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextMuted)
            }
        }
    )
}
