package com.sealbook.app.ui.contacts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.sealbook.app.ui.components.PrimaryAction
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.model.ARCHIVE_VIEW_NAME
import com.sealbook.app.data.model.AddressBook
import com.sealbook.app.data.model.Contact
import com.sealbook.app.data.model.ContactDraft
import com.sealbook.app.data.model.DEFAULT_ADDRESS_BOOK_ID
import com.sealbook.app.data.model.Session
import com.sealbook.app.sync.SealbookContactSources
import com.sealbook.app.ui.components.CappedFontScale
import com.sealbook.app.ui.components.RotationOwedBanner
import com.sealbook.app.ui.components.ListRow
import com.sealbook.app.ui.components.SbChip
import com.sealbook.app.ui.components.SealbookMenuItem
import com.sealbook.app.ui.components.SealbookMoreAction
import com.sealbook.app.ui.components.SealbookTopBar
import com.sealbook.app.ui.components.SearchField
import com.sealbook.app.ui.components.Tag
import com.sealbook.app.ui.components.MessageBanners
import com.sealbook.app.ui.components.EmptyState
import com.sealbook.app.ui.components.EmptyStateButton
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.ContactsViewModel
import com.sealbook.app.viewmodel.ContactsViewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.sealbook.app.ui.components.LocalFilePicks
import com.sealbook.app.ui.components.PickSlot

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

    var showBookSheet by remember { mutableStateOf(false) }
    var showNewAddressBook by remember { mutableStateOf(false) }
    var sortMode by remember { mutableStateOf(ContactSortMode.NAME) }

    // After a lock, reopens the contact that a picked file is waiting for.
    val picks = LocalFilePicks.current
    val pickedFor = (picks.waiting(PickSlot.CONTACT_FILES) ?: picks.waiting(PickSlot.CONTACT_PHOTO))?.first()
    LaunchedEffect(pickedFor, uiState.contacts, uiState.isLoading) {
        if (pickedFor == null || uiState.selectedContact?.id == pickedFor) return@LaunchedEffect
        // The cached copy shows first, and writing from it could undo a newer change.
        if (uiState.isLoading) return@LaunchedEffect
        uiState.contacts.firstOrNull { it.id == pickedFor }?.let(viewModel::selectContact)
    }

    // A selected contact takes the whole screen rather than a dialog: a card
    // with a profile and several blocks outgrows one, and the list's scroll and
    // filter are left untouched underneath for the trip back. Matches how the
    // note editor opens over its list.
    uiState.selectedContact?.let { contact ->
        ContactDetailScreen(
            contact = contact,
            addressBooks = uiState.addressBooks,
            editing = uiState.isEditingContact,
            isLoading = uiState.isLoading,
            errorMessage = uiState.errorMessage,
            onBack = { viewModel.selectContact(null) },
            onEditingChange = { viewModel.setEditingContact(it) },
            onSave = { draft -> viewModel.saveContact(draft, contact.id) },
            onSaveAvatar = { avatar -> viewModel.saveAvatar(contact, avatar) },
            onDelete = { viewModel.deleteContact(contact.id) },
            onArchive = { viewModel.setArchived(contact, !contact.archived) },
            attachmentsReadOnly = !contact.readable || viewModel.attachmentsBlockedReason() != null,
            uploadingAttachments = uiState.uploadingAttachments,
            deletingAttachmentId = uiState.deletingAttachmentId,
            onAddAttachments = { files -> viewModel.addAttachments(contact.id, files) },
            onDeleteAttachment = { id -> viewModel.deleteAttachment(contact.id, id) },
            loadAttachment = viewModel::loadAttachment,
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

    // A hidden book's contacts are left out of "All contacts" but not out of a
    // search, and picking the book shows them.
    val hiddenBookIds = remember(uiState.addressBooks) {
        uiState.addressBooks.filter { it.hideFromAll }.map { it.id }.toSet()
    }
    val overview = remember(live, hiddenBookIds) { live.filter { it.addressBookId !in hiddenBookIds } }

    val inBook = remember(live, overview, archived, books, showArchive, searching) {
        when {
            showArchive -> archived
            books.isEmpty() -> if (searching) live else overview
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

    fun closeSearch() = viewModel.setSearchQuery("")

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            SealbookTopBar(
                title = selectedBookName,
                busy = uiState.isLoading,
                onTitleClick = { showBookSheet = true },
                titleCount = inBook.size,
                actions = {
                    SealbookMoreAction { dismiss ->
                        ContactSortMode.entries.forEach { mode ->
                            SealbookMenuItem("Sort by ${mode.label.lowercase()}", checked = mode == sortMode) {
                                dismiss()
                                sortMode = mode
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = Divider)
                        SealbookMenuItem("Find duplicates") {
                            dismiss()
                            viewModel.findDuplicates()
                        }
                    }
                },
            ) {
                CappedFontScale {
                    SearchField(
                        query = query,
                        onQueryChange = { viewModel.setSearchQuery(it) },
                        placeholder = "Search contacts",
                        modifier = Modifier.padding(start = Space.Lg, end = Space.Lg, top = Space.Xs, bottom = 10.dp),
                    )
                    BookChips(
                        books = uiState.addressBooks.filter { !it.archived },
                        selected = books,
                        archiveCount = archived.size,
                        showArchive = showArchive,
                        onAll = { viewModel.showAllBooks() },
                        onToggle = { viewModel.toggleSelectedBook(it) },
                        onArchive = { viewModel.setShowArchive(!showArchive) },
                    )
                }
            }
        },
        floatingActionButton = {
            PrimaryAction(text = "New contact", icon = Icons.Default.PersonAdd, onClick = { viewModel.openAddContact() })
        },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            if (searching) {
                SearchSummary(
                    resultCount = results.size,
                    matchesElsewhere = matchesElsewhere,
                    onSearchAllBooks = { viewModel.showAllBooks() },
                )
            }

            RotationOwedBanner(session)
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
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(bottom = 88.dp),
                    ) {
                        items(
                            items = entries,
                            key = { entry ->
                                when (entry) {
                                    is ContactListEntry.Header -> "header-${entry.label}"
                                    is ContactListEntry.Person -> entry.contact.id
                                }
                            },
                        ) { entry ->
                            when (entry) {
                                is ContactListEntry.Header -> SectionHeader(entry.label)
                                is ContactListEntry.Person -> ContactRow(
                                    contact = entry.contact,
                                    // The book is worth naming whenever the list could hold
                                    // more than one; in the archive it is where a restore goes.
                                    book = uiState.addressBooks
                                        .firstOrNull { it.id == entry.contact.addressBookId }
                                        ?.takeIf { showArchive || (books.size != 1 && uiState.addressBooks.size > 1) },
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
            addressBooks = uiState.addressBooks,
            isLoading = uiState.isLoading,
            errorMessage = uiState.errorMessage,
            onDismiss = { viewModel.closeAddContact() },
            onSave = { draft -> viewModel.saveContact(draft, null) }
        )
    }

    uiState.duplicates?.let { review ->
        DuplicatesSheet(
            review = review,
            contacts = uiState.contacts,
            books = uiState.addressBooks,
            busy = uiState.isLoading,
            errorMessage = uiState.errorMessage,
            onKeep = viewModel::keepDuplicate,
            onSkip = viewModel::skipDuplicate,
            onRuleOut = viewModel::ruleOutDuplicate,
            onMerge = viewModel::mergeDuplicates,
            onDismiss = viewModel::closeDuplicates,
        )
    }

    if (showBookSheet) {
        AddressBookSheet(
            addressBooks = uiState.addressBooks,
            selectedBookIds = books,
            contactCounts = contactCounts,
            totalContacts = overview.size,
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
        AddressBookManageSheet(
            addressBooks = uiState.addressBooks,
            contacts = uiState.contacts,
            onDismiss = { viewModel.closeAddressBookDialog() },
            onCreateBook = { name -> viewModel.createAddressBook(name) },
            onRenameBook = { id, name -> viewModel.renameAddressBook(id, name) },
            onColorBook = viewModel::setAddressBookColor,
            onHideBook = viewModel::setAddressBookHideFromAll,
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

/** "All", each address book, and the Archive when it holds anything. */
@Composable
private fun BookChips(
    books: List<AddressBook>,
    selected: Set<String>,
    archiveCount: Int,
    showArchive: Boolean,
    onAll: () -> Unit,
    onToggle: (String) -> Unit,
    onArchive: () -> Unit,
) {
    if (books.size < 2 && archiveCount == 0) return
    LazyRow(
        contentPadding = PaddingValues(horizontal = Space.Lg),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(bottom = Space.Sm),
    ) {
        item(key = "all") { SbChip("All", selected = selected.isEmpty() && !showArchive, onClick = onAll) }
        items(books, key = { it.id }) { book ->
            SbChip(
                text = book.name,
                selected = book.id in selected,
                dot = Color(ContactSerialization.addressBookTone(book)),
                onClick = { onToggle(book.id) },
            )
        }
        if (archiveCount > 0) {
            item(key = "archive") { SbChip(ARCHIVE_VIEW_NAME, selected = showArchive, icon = Icons.Default.Archive, onClick = onArchive) }
        }
    }
}

/** The result count, or a way out of a book filter that hides matches. */
@Composable
private fun SearchSummary(resultCount: Int, matchesElsewhere: Int, onSearchAllBooks: () -> Unit) {
    if (matchesElsewhere > 0) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onSearchAllBooks)
                .padding(horizontal = Space.Xl, vertical = Space.Sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (matchesElsewhere == 1) {
                    "1 more match in another address book"
                } else {
                    "$matchesElsewhere more matches in other address books"
                },
                color = TextMuted,
                fontSize = FontSize.Caption,
                modifier = Modifier.weight(1f),
            )
            Text("Search all", color = Accent, fontSize = FontSize.Caption, fontWeight = FontWeight.Medium)
        }
    } else {
        Text(
            text = if (resultCount == 1) "1 contact" else "$resultCount contacts",
            color = TextMuted,
            fontSize = FontSize.Caption,
            modifier = Modifier.padding(horizontal = Space.Xl, vertical = 6.dp),
        )
    }
}

/** The initial, or whatever the current sort calls this section. */
@Composable
private fun SectionHeader(label: String) {
    Text(
        text = label,
        color = TextMuted,
        fontSize = FontSize.Caption,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = Space.Xl, end = Space.Xl, top = 10.dp, bottom = Space.Xs),
    )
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
            .width(30.dp)
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        labels.forEach { label ->
            val enabled = available.contains(label)
            Box(
                modifier = Modifier
                    // A weight rather than a fixed size: the rail takes the
                    // whole column height whatever the letter count, and the
                    // targets grow with it instead of being clipped.
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .clickable(enabled = enabled) { onPick(label) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = if (enabled) Accent else TextMuted.copy(alpha = 0.3f),
                    fontSize = FontSize.Caption,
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
    EmptyState(
        icon = if (searching) Icons.Default.Search else Icons.Default.Person,
        title = when {
            searching -> "No matching contacts"
            archive -> "The Archive is empty"
            filtered && bookCount == 1 -> "\u201c$bookName\u201d is empty"
            filtered -> "Nothing in these $bookCount books"
            else -> "No contacts yet"
        },
        body = when {
            searching -> "Try fewer words, or search every address book."
            archive -> "Archiving a contact takes it out of its address book and puts it here, without deleting anything."
            filtered -> "Add a contact, or show every address book."
            else -> "Add your first contact to get started."
        },
        action = {
            when {
                searching -> EmptyStateButton(Icons.Default.Close, "Clear search", onClearSearch)
                archive -> EmptyStateButton(Icons.Default.Book, "Back to contacts", onClearFilter)
                filtered -> EmptyStateButton(Icons.Default.Book, "All contacts", onClearFilter)
                else -> EmptyStateButton(Icons.Default.Add, "Add contact", onAdd)
            }
        },
    )
}


/**
 * One contact: avatar, name with any nickname, and the first of whatever else
 * identifies them. [book] is shown only when the list could hold several books.
 */
@Composable
fun ContactRow(contact: Contact, book: AddressBook? = null, onClick: () -> Unit) {
    val sub = contact.companyName()
        ?: contact.email
        ?: contact.emails.firstOrNull()?.value?.takeIf { it.isNotBlank() }
        ?: contact.phones.firstOrNull()?.value?.takeIf { it.isNotBlank() }
    ListRow(
        title = contact.displayName(),
        titleSuffix = contact.nickname?.takeIf { it.isNotBlank() }?.let { "\u201c$it\u201d" },
        subtitle = sub,
        leading = { ContactAvatar(name = contact.displayName(), avatar = contact.avatar, size = 40.dp) },
        trailing = book?.let {
            { Tag(it.name, tone = Color(ContactSerialization.addressBookTone(it)), modifier = Modifier.widthIn(max = 110.dp)) }
        },
        onClick = onClick,
    )
}
