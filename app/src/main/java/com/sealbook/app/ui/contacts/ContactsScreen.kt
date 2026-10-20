package com.sealbook.app.ui.contacts

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.data.model.ARCHIVE_VIEW_NAME
import com.sealbook.app.data.model.AddressBook
import com.sealbook.app.data.model.Contact
import com.sealbook.app.data.model.ContactDraft
import com.sealbook.app.data.model.DEFAULT_ADDRESS_BOOK_ID
import com.sealbook.app.data.model.Session
import com.sealbook.app.sync.SealbookContactSources
import com.sealbook.app.ui.components.SealbookLockButton
import com.sealbook.app.ui.components.SealbookRefreshAction
import com.sealbook.app.ui.components.SealbookTab
import com.sealbook.app.ui.components.SealbookTabBar
import com.sealbook.app.ui.components.SealbookTopBar
import com.sealbook.app.ui.components.SealbookTopBarAction
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.ContactsViewModel
import com.sealbook.app.viewmodel.ContactsViewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The contacts list.
 *
 * Shares its chrome with the calendar deliberately: search is a panel under
 * the header rather than a permanent field, the book filter is a sheet behind
 * one header button rather than a dropdown that spends a fifth of a phone
 * screen on a control usually left alone, and the one way to add something is
 * the floating square. What is left of the screen is the list.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactsScreen(
    session: Session,
    onLock: () -> Unit,
    onSettings: () -> Unit,
    onNavigateTab: (SealbookTab) -> Unit,
    viewModel: ContactsViewModel = viewModel(factory = ContactsViewModelFactory(session))
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    // The sync adapter signs in with its own stored copy of the session, which
    // goes stale when this device unlocks with a new one.
    LaunchedEffect(session.token) {
        withContext(Dispatchers.IO) {
            if (SealbookContactSources.isEnabled(context)) SealbookContactSources.syncNow(context, session)
        }
    }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var showSearch by remember { mutableStateOf(false) }
    var showBookSheet by remember { mutableStateOf(false) }
    var showNewAddressBook by remember { mutableStateOf(false) }
    var sortMode by remember { mutableStateOf(ContactSortMode.NAME) }

    // A selected contact takes the whole screen rather than a dialog: a card
    // with a profile and several blocks outgrows one, and the list's scroll and
    // filter are left untouched underneath for the trip back. Matches how the
    // note editor opens over its list.
    uiState.selectedContact?.let { contact ->
        ContactDetailScreen(
            contact = contact,
            addressBooks = uiState.addressBooks,
            onBack = { viewModel.selectContact(null) },
            onEdit = { viewModel.openEditContact(contact) },
            onDelete = { viewModel.deleteContact(contact.id) },
            onArchive = { viewModel.setArchived(contact, !contact.archived) },
        )
        return
    }

    val query = uiState.searchQuery
    val searching = query.isNotBlank()

    // Archived contacts are out of every book, so they are out of the counts the
    // book sheet shows as well as out of the list.
    val live = remember(uiState.contacts) { uiState.contacts.filter { !it.archived } }
    val archived = remember(uiState.contacts) { uiState.contacts.filter { it.archived } }

    val contactCounts = remember(live) {
        live.groupingBy { it.addressBookId }.eachCount()
    }

    val books = uiState.selectedBookIds
    val showArchive = uiState.showArchive
    val filtered = books.isNotEmpty() || showArchive

    val inBook = remember(live, archived, books, showArchive) {
        when {
            showArchive -> archived
            books.isEmpty() -> live
            else -> live.filter { books.contains(it.addressBookId) }
        }
    }

    // Ranked while searching, sectioned otherwise: a ranked list has no useful
    // A-Z sections, and a sectioned one buries the contact you just typed the
    // name of wherever their initial happens to fall.
    val results = remember(inBook, query, uiState.addressBooks) {
        searchContacts(inBook, query, uiState.addressBooks)
    }
    val groups = remember(results, sortMode, searching) {
        if (searching) listOf(ContactGroup("", results)) else groupContacts(results, sortMode)
    }
    val entries = remember(groups, searching) { flattenGroups(groups, showHeaders = !searching) }
    val sectionOffsets = remember(entries) {
        entries.withIndex()
            .filter { it.value is ContactListEntry.Header }
            .associate { (index, entry) -> (entry as ContactListEntry.Header).label to index }
    }

    // Searching inside one book hides matches sitting in the others, which
    // reads as "this contact is gone" rather than "you are filtered".
    val matchesElsewhere = remember(live, query, books, showArchive, results) {
        if (!searching || books.isEmpty() || showArchive) {
            0
        } else {
            searchContacts(live, query, uiState.addressBooks).size - results.size
        }
    }

    // One book is named; several are counted, because three names will not fit
    // across a phone's header and a count is what you actually need to know.
    val selectedBookName = when {
        showArchive -> ARCHIVE_VIEW_NAME
        books.isEmpty() -> "All contacts"
        books.size == 1 -> uiState.addressBooks.firstOrNull { it.id == books.first() }?.name ?: "All contacts"
        else -> "${books.size} books"
    }

    fun closeSearch() {
        showSearch = false
        viewModel.setSearchQuery("")
    }

    Scaffold(
        containerColor = Background,
        topBar = {
            SealbookTopBar(
                title = "Contacts",
                username = session.state.username,
                offline = session.offline,
                actions = {
                    SealbookTopBarAction(
                        icon = if (showSearch) Icons.Default.Close else Icons.Default.Search,
                        contentDescription = if (showSearch) "Close search" else "Search contacts",
                    ) { if (showSearch) closeSearch() else showSearch = true }
                    SealbookTopBarAction(Icons.Default.Book, "Address books") { showBookSheet = true }
                    SealbookRefreshAction(busy = uiState.isLoading) {
                        viewModel.loadVault()
                        SealbookContactSources.syncNow(context, session)
                    }
                    SealbookTopBarAction(Icons.Default.Settings, "Settings", onSettings)
                    SealbookLockButton(onClick = onLock)
                },
            ) {
                ContactsFilterBar(
                    bookName = selectedBookName,
                    count = if (searching) results.size else inBook.size,
                    searching = searching,
                    filtered = filtered,
                    sortMode = sortMode,
                    onOpenBooks = { showBookSheet = true },
                    onClearFilter = { viewModel.showAllBooks() },
                    onSortMode = { sortMode = it },
                )
            }
        },
        bottomBar = {
            SealbookTabBar(
                current = SealbookTab.CONTACTS,
                onSelect = { tab -> if (tab != SealbookTab.CONTACTS) onNavigateTab(tab) },
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { viewModel.openAddContact() },
                containerColor = Accent,
                contentColor = Background,
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Default.PersonAdd, contentDescription = "New contact")
            }
        },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            AnimatedVisibility(visible = showSearch) {
                ContactSearchPanel(
                    query = query,
                    resultCount = results.size,
                    matchesElsewhere = matchesElsewhere,
                    onQueryChange = { viewModel.setSearchQuery(it) },
                    onSearchAllBooks = { viewModel.showAllBooks() },
                )
            }

            MessageBanners(
                errorMessage = uiState.errorMessage,
                successMessage = uiState.successMessage,
                onDismiss = { viewModel.clearMessages() },
            )

            if (entries.isEmpty() && !uiState.isLoading) {
                ContactsEmptyState(
                    searching = searching,
                    filtered = filtered,
                    archive = showArchive,
                    bookName = selectedBookName,
                    bookCount = books.size,
                    onAdd = { viewModel.openAddContact() },
                    onClearSearch = { closeSearch() },
                    onClearFilter = { viewModel.showAllBooks() },
                )
            } else {
                Row(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f).padding(start = 16.dp),
                        contentPadding = PaddingValues(bottom = 88.dp),
                    ) {
                        itemsIndexed(
                            items = entries,
                            key = { _, entry ->
                                when (entry) {
                                    is ContactListEntry.Header -> "header-${entry.label}"
                                    is ContactListEntry.Person -> entry.contact.id
                                }
                            },
                        ) { index, entry ->
                            when (entry) {
                                is ContactListEntry.Header -> SectionHeader(entry.label)
                                is ContactListEntry.Person -> ContactRow(
                                    contact = entry.contact,
                                    // In the archive the book is where a restore
                                    // would put the contact back, so it is worth
                                    // showing whatever the filter is.
                                    bookName = uiState.addressBooks
                                        .firstOrNull { it.id == entry.contact.addressBookId }
                                        ?.name
                                        ?.takeIf { showArchive || (searching && books.size != 1) },
                                    showDivider = entries.getOrNull(index + 1) is ContactListEntry.Person,
                                    onClick = { viewModel.selectContact(entry.contact) },
                                )
                            }
                        }
                    }

                    // Only with A-Z sections to jump to: under the other sorts
                    // the letters point at nothing.
                    if (!searching && sortMode == ContactSortMode.NAME && sectionOffsets.size > 1) {
                        AlphabetRail(
                            available = sectionOffsets.keys,
                            onPick = { label ->
                                sectionOffsets[label]?.let { index ->
                                    scope.launch { listState.animateScrollToItem(index) }
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    if (uiState.isAddingContact) {
        // A new contact lands in the book being looked at, but only when that
        // is unambiguous: with several in view there is no "here" to add to.
        val targetBook = books.singleOrNull() ?: DEFAULT_ADDRESS_BOOK_ID
        ContactFormDialog(
            initialDraft = ContactDraft(addressBookId = targetBook),
            existingId = null,
            addressBooks = uiState.addressBooks,
            isLoading = uiState.isLoading,
            onDismiss = { viewModel.closeAddContact() },
            onSave = { draft, _ -> viewModel.saveContact(draft, null) }
        )
    }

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

    if (showBookSheet) {
        AddressBookSheet(
            addressBooks = uiState.addressBooks,
            selectedBookIds = books,
            contactCounts = contactCounts,
            totalContacts = live.size,
            archivedCount = archived.size,
            archiveSelected = showArchive,
            onDismiss = { showBookSheet = false },
            onToggle = { viewModel.toggleSelectedBook(it) },
            onShowAll = { viewModel.showAllBooks() },
            onShowArchive = { viewModel.setShowArchive(!showArchive) },
            onCreate = {
                showBookSheet = false
                showNewAddressBook = true
            },
            onManage = {
                showBookSheet = false
                viewModel.openAddressBookDialog()
            },
        )
    }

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

/** A list row, or the heading above a run of them. */
private sealed interface ContactListEntry {
    data class Header(val label: String) : ContactListEntry
    data class Person(val contact: Contact) : ContactListEntry
}

private fun flattenGroups(groups: List<ContactGroup>, showHeaders: Boolean): List<ContactListEntry> =
    buildList {
        groups.forEach { group ->
            if (showHeaders && group.label.isNotEmpty()) add(ContactListEntry.Header(group.label))
            group.contacts.forEach { add(ContactListEntry.Person(it)) }
        }
    }

/**
 * The book being shown, and how the list is ordered.
 *
 * Same two-row shape as the calendar's period bar — a heading with its reset
 * on the right, a segmented switch under it — so the two screens' headers line
 * up rather than merely resemble each other.
 */
@Composable
private fun ContactsFilterBar(
    bookName: String,
    count: Int,
    searching: Boolean,
    filtered: Boolean,
    sortMode: ContactSortMode,
    onOpenBooks: () -> Unit,
    onClearFilter: () -> Unit,
    onSortMode: (ContactSortMode) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(36.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(7.dp))
                    .clickable(onClick = onOpenBooks)
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Book, contentDescription = null, tint = TextMuted, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(7.dp))
                Text(
                    text = bookName,
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.2).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(modifier = Modifier.width(7.dp))
                Text(
                    text = if (searching) "$count found" else count.toString(),
                    color = TextMuted,
                    fontSize = 11.sp,
                )
            }

            if (filtered) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .clickable(onClick = onClearFilter)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                ) {
                    Text("All", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(Panel)
                .border(1.dp, Line, RoundedCornerShape(9.dp))
                .padding(2.dp),
        ) {
            ContactSortMode.entries.forEach { entry ->
                val active = entry == sortMode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (active) Surface else Color.Transparent)
                        .clickable(enabled = !active) { onSortMode(entry) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = entry.label,
                        color = if (active) Accent else TextMuted,
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
    }
}

/**
 * Search, as a panel under the header.
 *
 * It filters the list in place rather than drawing its own results, because
 * unlike the calendar's grid the list underneath is already the right shape to
 * show them. The field takes focus on open, so the panel costs one tap.
 */
@Composable
private fun ContactSearchPanel(
    query: String,
    resultCount: Int,
    matchesElsewhere: Int,
    onQueryChange: (String) -> Unit,
    onSearchAllBooks: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    Column(modifier = Modifier.fillMaxWidth().background(Panel.copy(alpha = 0.6f))) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = { Text("Name, email, phone, company", color = TextMuted, fontSize = 13.sp) },
            leadingIcon = {
                Icon(Icons.Default.Search, contentDescription = null, tint = TextMuted, modifier = Modifier.size(17.dp))
            },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear", tint = TextMuted, modifier = Modifier.size(15.dp))
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            colors = formTextFieldColors(),
            textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .focusRequester(focusRequester),
        )

        if (query.isNotBlank() && matchesElsewhere > 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onSearchAllBooks)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (matchesElsewhere == 1) {
                        "1 more match in another address book"
                    } else {
                        "$matchesElsewhere more matches in other address books"
                    },
                    color = TextMuted,
                    fontSize = 11.sp,
                    modifier = Modifier.weight(1f),
                )
                Text("Search all", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
        } else if (query.isNotBlank()) {
            Text(
                text = if (resultCount == 1) "1 contact" else "$resultCount contacts",
                color = TextMuted,
                fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }

        HorizontalDivider(thickness = 1.dp, color = Line)
    }
}

/** The initial, or whatever the current sort calls this section. */
@Composable
private fun SectionHeader(label: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 4.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (label.length == 1) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Surface)
                    .border(1.dp, Line, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        } else {
            Text(
                text = label,
                color = Accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 220.dp),
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        HorizontalDivider(thickness = 1.dp, color = Line.copy(alpha = 0.5f), modifier = Modifier.weight(1f))
    }
}

/**
 * The A-Z jump rail.
 *
 * A long list is otherwise a long scroll: the calendar can page a month at a
 * time from its header, and this is the equivalent for a list whose sections
 * are known in advance. Letters no section exists for are drawn but inert, so
 * the rail keeps the same spacing whoever is in the vault.
 */
@Composable
private fun AlphabetRail(available: Set<String>, onPick: (String) -> Unit) {
    val labels = remember(available) {
        buildList {
            ('A'..'Z').forEach { add(it.toString()) }
            if (available.contains("#")) add("#")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(26.dp)
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        labels.forEach { label ->
            val enabled = available.contains(label)
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .clickable(enabled = enabled) { onPick(label) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = if (enabled) Accent else TextMuted.copy(alpha = 0.3f),
                    fontSize = 9.sp,
                    fontWeight = if (enabled) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

/** Nothing to show, and the one control that gets you out of it. */
@Composable
private fun ContactsEmptyState(
    searching: Boolean,
    filtered: Boolean,
    archive: Boolean,
    bookName: String,
    bookCount: Int,
    onAdd: () -> Unit,
    onClearSearch: () -> Unit,
    onClearFilter: () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize().padding(bottom = 60.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .background(Surface)
                    .border(1.dp, Line, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (searching) Icons.Default.Search else Icons.Default.Person,
                    contentDescription = null,
                    tint = TextMuted.copy(alpha = 0.5f),
                    modifier = Modifier.size(32.dp),
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = when {
                    searching -> "No matching contacts"
                    archive -> "The Archive is empty"
                    filtered && bookCount == 1 -> "“$bookName” is empty"
                    filtered -> "Nothing in these $bookCount books"
                    else -> "No contacts yet"
                },
                color = TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = when {
                    searching -> "Try fewer words, or search every address book."
                    archive -> "Archiving a contact takes it out of its address book and puts it here, without deleting anything."
                    filtered -> "Add a contact, or show every address book."
                    else -> "Add your first contact to get started."
                },
                color = TextMuted,
                style = MaterialTheme.typography.bodySmall,
            )

            Spacer(modifier = Modifier.height(20.dp))

            when {
                searching -> EmptyStateButton(Icons.Default.Close, "Clear search", onClearSearch)
                archive -> EmptyStateButton(Icons.Default.Book, "Back to contacts", onClearFilter)
                filtered -> EmptyStateButton(Icons.Default.Book, "All contacts", onClearFilter)
                else -> EmptyStateButton(Icons.Default.Add, "Add contact", onAdd)
            }
        }
    }
}

@Composable
private fun EmptyStateButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(label, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    }
}

@Composable
private fun MessageBanners(errorMessage: String?, successMessage: String?, onDismiss: () -> Unit) {
    if (errorMessage != null) {
        Banner(text = errorMessage, tint = Danger, icon = Icons.Default.ErrorOutline, onDismiss = onDismiss)
    }
    if (successMessage != null) {
        Banner(text = successMessage, tint = TextPrimary, icon = Icons.Default.CheckCircle, onDismiss = onDismiss)
    }
}

@Composable
private fun Banner(text: String, tint: Color, icon: ImageVector, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Surface)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = if (tint == Danger) Danger else Accent, modifier = Modifier.size(17.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = text, color = tint, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        IconButton(onClick = onDismiss, modifier = Modifier.size(22.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = TextMuted, modifier = Modifier.size(13.dp))
        }
    }
}

/**
 * One contact, as the web client's card: avatar, name, and the first of
 * whatever else identifies them. [bookName] is shown only when a result could
 * have come from any book, so it answers "which book is this one in" without
 * repeating the filter you are already looking at.
 */
@Composable
fun ContactRow(contact: Contact, bookName: String? = null, showDivider: Boolean = true, onClick: () -> Unit) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(top = 10.dp, bottom = if (showDivider) 10.dp else 4.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ContactAvatar(name = contact.displayName(), avatar = contact.avatar, size = 36.dp)

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = contact.displayName(),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = TextPrimary,
                        letterSpacing = (-0.2).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (!contact.nickname.isNullOrBlank()) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "\"${contact.nickname}\"",
                            color = TextMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                val sub = contact.companyName()
                    ?: contact.email
                    ?: contact.emails.firstOrNull()?.value?.takeIf { it.isNotBlank() }
                    ?: contact.phones.firstOrNull()?.value?.takeIf { it.isNotBlank() }
                if (sub != null) {
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (bookName != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = bookName,
                    color = TextMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .widthIn(max = 100.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .border(1.dp, Line, RoundedCornerShape(20.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
        if (showDivider) HorizontalDivider(thickness = 1.dp, color = Line.copy(alpha = 0.6f))
    }
}
