package com.sealbook.app.ui.contacts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    onDismiss: () -> Unit,
    onToggle: (String) -> Unit,
    onShowAll: () -> Unit,
    onCreate: () -> Unit,
    onManage: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        dragHandle = { BottomSheetDefaults.DragHandle(color = Line) },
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
                        fontSize = 11.sp,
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
                    count = totalContacts,
                    selected = selectedBookIds.isEmpty(),
                    isDefault = false,
                    onClick = onShowAll,
                    onEdit = null,
                )
                addressBooks.forEach { book ->
                    BookRow(
                        name = book.name,
                        count = contactCounts[book.id] ?: 0,
                        selected = selectedBookIds.contains(book.id),
                        isDefault = book.id == DEFAULT_ADDRESS_BOOK_ID,
                        onClick = { onToggle(book.id) },
                        onEdit = onManage,
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onManage, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text("Rename or delete books", color = Accent, fontSize = 12.sp)
                }
                Spacer(modifier = Modifier.weight(1f))
                if (selectedBookIds.isNotEmpty()) {
                    TextButton(onClick = onShowAll, contentPadding = PaddingValues(horizontal = 4.dp)) {
                        Text("Show all", color = Accent, fontSize = 12.sp)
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
    count: Int,
    selected: Boolean,
    isDefault: Boolean,
    onClick: () -> Unit,
    onEdit: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(if (selected) Accent else Color.Transparent)
                .border(1.dp, if (selected) Accent else Line, CircleShape),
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
                    Icons.Default.Book,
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
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isDefault) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(color = Surface, shape = RoundedCornerShape(4.dp)) {
                        Text(
                            text = "Default",
                            color = TextMuted,
                            fontSize = 10.sp,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                    }
                }
            }
            Text(
                text = if (count == 1) "1 contact" else "$count contacts",
                color = TextMuted,
                fontSize = 11.sp,
            )
        }

        if (onEdit != null) {
            IconButton(onClick = onEdit, modifier = Modifier.size(34.dp)) {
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
