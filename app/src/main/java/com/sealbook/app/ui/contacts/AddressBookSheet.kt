package com.sealbook.app.ui.contacts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.model.ARCHIVE_VIEW_NAME
import com.sealbook.app.data.model.AddressBook
import com.sealbook.app.data.model.DEFAULT_ADDRESS_BOOK_ID
import com.sealbook.app.ui.theme.*

/**
 * The address books, as a bottom sheet reached from the header.
 *
 * The same shape as the calendar's list sheet, for the same reason: the web
 * client keeps this in a sidebar column and a phone has no room for one, so
 * the book filter lives behind one header button instead of spending a
 * permanent dropdown's worth of the screen on a control that is usually left
 * on "All contacts".
 *
 * Any number of books can be shown at once, the way the calendar shows any
 * number of calendars: picking one does not put the others away, because "work
 * and family but not the imported archive" is an ordinary thing to want and
 * single selection turns it into switching back and forth. Switching the last
 * book off is the same as asking for all of them, so the list cannot be left
 * empty by the filter alone — and the sheet stays open while you choose.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddressBookSheet(
    addressBooks: List<AddressBook>,
    selectedBookIds: Set<String>,
    contactCounts: Map<String, Int>,
    totalContacts: Int,
    archivedCount: Int,
    archiveSelected: Boolean,
    onDismiss: () -> Unit,
    onToggle: (String) -> Unit,
    onShowAll: () -> Unit,
    onShowArchive: () -> Unit,
    onCreate: () -> Unit,
    onManage: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        dragHandle = { BottomSheetDefaults.DragHandle(color = Faint) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Address books",
                        color = TextPrimary,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "Tap books to show them. Pick as many as you like.",
                        color = TextMuted,
                        fontSize = FontSize.Caption,
                    )
                }
                IconButton(onClick = onCreate) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = "New address book",
                        tint = Accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Column(modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                BookRow(
                    name = "All contacts",
                    caption = contactCaption(totalContacts),
                    // No book filter is not the same as showing the books: the
                    // archive is what is on screen, so this row is not current.
                    selected = selectedBookIds.isEmpty() && !archiveSelected,
                    onClick = onShowAll,
                    onEdit = null,
                )
                val (archivedBooks, liveBooks) = addressBooks.partition { it.archived }
                val bookRow: @Composable (AddressBook) -> Unit = { book ->
                    BookRow(
                        name = book.name,
                        tone = Color(ContactSerialization.addressBookTone(book)),
                        caption = contactCaption(contactCounts[book.id] ?: 0),
                        selected = selectedBookIds.contains(book.id),
                        tag = "Default".takeIf { book.id == DEFAULT_ADDRESS_BOOK_ID },
                        dimmed = book.archived,
                        onClick = { onToggle(book.id) },
                        onEdit = onManage,
                    )
                }
                liveBooks.forEach { bookRow(it) }

                if (archivedBooks.isNotEmpty()) {
                    // Open from the start when an archived book is being shown, so it can be switched off.
                    var archivedOpen by rememberSaveable { mutableStateOf(archivedBooks.any { it.id in selectedBookIds }) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(Radius.Md)
                            .clickable(onClickLabel = if (archivedOpen) "Hide archived books" else "Show archived books") {
                                archivedOpen = !archivedOpen
                            }
                            .heightIn(min = 44.dp)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Archived books · ${archivedBooks.size}",
                            color = TextMuted,
                            fontSize = FontSize.Caption,
                            fontWeight = FontWeight.Medium,
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            if (archivedOpen) Icons.Default.ExpandMore else Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = Faint,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    if (archivedOpen) archivedBooks.forEach { bookRow(it) }
                }

                // Below the line rather than in a section of its own: the
                // archive is not a book, and nothing can be filed into it by
                // picking it here.
                HorizontalDivider(
                    modifier = Modifier.padding(top = 6.dp, bottom = 6.dp),
                    thickness = 1.dp,
                    color = SealbookTheme.colors.divider,
                )
                BookRow(
                    name = ARCHIVE_VIEW_NAME,
                    caption = if (archivedCount == 0) {
                        "Nothing archived"
                    } else {
                        contactCaption(archivedCount)
                    },
                    selected = archiveSelected,
                    icon = Icons.Default.Archive,
                    badgeShape = Radius.Md,
                    onClick = onShowArchive,
                    onEdit = null,
                )
            }

            Spacer(modifier = Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onManage, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text("Manage books", color = Accent, fontSize = FontSize.Caption)
                }
                Spacer(modifier = Modifier.weight(1f))
                if (selectedBookIds.isNotEmpty()) {
                    TextButton(onClick = onShowAll, contentPadding = PaddingValues(horizontal = 4.dp)) {
                        Text("Show all", color = Accent, fontSize = FontSize.Caption)
                    }
                }
            }
        }
    }
}

/**
 * One book.
 *
 * The leading badge doubles as the selection state, the way the calendar's
 * colour swatch does: a filled tick for the book being shown, a hollow ring
 * with its initial otherwise.
 */
@Composable
private fun BookRow(
    name: String,
    caption: String,
    selected: Boolean,
    tone: Color = Accent,
    tag: String? = null,
    /** An archived book: still pickable, drawn quieter than the live ones. */
    dimmed: Boolean = false,
    icon: ImageVector = Icons.Default.Book,
    /** Square marks the row that is not a book; the books keep the circle. */
    badgeShape: Shape = CircleShape,
    onClick: () -> Unit,
    onEdit: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(Radius.Md)
            .selectable(selected = selected, onClick = onClick)
            .alpha(if (dimmed && !selected) 0.6f else 1f)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(badgeShape)
                .background(if (selected) tone else Color.Transparent)
                .border(1.dp, if (selected) tone else SealbookTheme.colors.dividerStrong, badgeShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = null,
                    tint = Background,
                    modifier = Modifier.size(15.dp),
                )
            } else {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = TextMuted,
                    modifier = Modifier.size(13.dp),
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = name,
                    color = if (selected) TextPrimary else TextMuted,
                    fontSize = FontSize.Body,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (tag != null) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(color = Surface, shape = RoundedCornerShape(4.dp)) {
                        Text(
                            text = tag,
                            color = TextMuted,
                            fontSize = FontSize.Caption,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                    }
                }
            }
            Text(
                text = caption,
                color = TextMuted,
                fontSize = FontSize.Caption,
            )
        }

        if (onEdit != null) {
            IconButton(onClick = onEdit) {
                Icon(
                    Icons.Default.Edit,
                    contentDescription = "Manage $name",
                    tint = TextMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

private fun contactCaption(count: Int): String =
    if (count == 1) "1 contact" else "$count contacts"
