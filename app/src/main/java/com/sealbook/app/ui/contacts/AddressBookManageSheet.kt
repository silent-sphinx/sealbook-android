package com.sealbook.app.ui.contacts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.sealbook.app.data.model.*
import androidx.compose.ui.graphics.Color
import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.ui.components.CollectionRow
import com.sealbook.app.ui.components.CollectionSheet
import com.sealbook.app.ui.theme.*

/** Address books on the shared [CollectionSheet]: create, rename, colour and delete. */
@Composable
fun AddressBookManageSheet(
    addressBooks: List<AddressBook>,
    contacts: List<Contact>,
    onDismiss: () -> Unit,
    onCreateBook: (name: String) -> Unit,
    onRenameBook: (id: String, newName: String) -> Unit,
    onColorBook: (id: String, color: String?) -> Unit,
    onHideBook: (id: String, hide: Boolean) -> Unit,
    onDeleteBook: (id: String, destinationId: String?) -> Unit,
) {
    val counts = remember(contacts) { contacts.groupingBy { it.addressBookId }.eachCount() }
    val rows = addressBooks.map { book ->
        val count = counts[book.id] ?: 0
        CollectionRow(
            id = book.id,
            name = book.name,
            tone = Color(ContactSerialization.addressBookTone(book)),
            caption = "$count contact${if (count == 1) "" else "s"}",
            protected = book.id == DEFAULT_ADDRESS_BOOK_ID,
            tag = "Default".takeIf { book.id == DEFAULT_ADDRESS_BOOK_ID },
            hiddenFromAll = book.hideFromAll,
        )
    }
    CollectionSheet(
        title = "Address books",
        kind = "address book",
        rows = rows,
        onDismiss = onDismiss,
        onCreate = { name, _ -> onCreateBook(name) },
        onRename = onRenameBook,
        onColor = onColorBook,
        onHideFromAll = onHideBook,
        hideFromAllLabel = "All contacts",
        currentColor = { id -> addressBooks.firstOrNull { it.id == id }?.color },
        deleteDialog = { id, close ->
            addressBooks.firstOrNull { it.id == id }?.let { DeleteAddressBookDialog(it, addressBooks, onDeleteBook, close) }
        },
    )
}

@Composable
private fun DeleteAddressBookDialog(
    book: AddressBook,
    addressBooks: List<AddressBook>,
    onDeleteBook: (id: String, destinationId: String?) -> Unit,
    close: () -> Unit,
) {
    var moveDestinationId by remember(book.id) {
        mutableStateOf(addressBooks.firstOrNull { it.id != book.id }?.id)
    }
    var moveMenuExpanded by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = close,
        containerColor = Panel,
        title = { Text("Delete address book?", color = TextPrimary, fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                Text(
                    "Choose what to do with the contacts in \"${book.name}\".",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(12.dp))
                Box {
                    OutlinedCard(
                        onClick = { moveMenuExpanded = true },
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.outlinedCardColors(containerColor = Background),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Line)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                addressBooks.firstOrNull { it.id == moveDestinationId }?.name ?: "Move contacts to the trash with it",
                                color = TextPrimary
                            )
                            Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = TextMuted)
                        }
                    }
                    DropdownMenu(
                        expanded = moveMenuExpanded,
                        onDismissRequest = { moveMenuExpanded = false },
                        modifier = Modifier.background(Panel)
                    ) {
                        addressBooks.filter { it.id != book.id }.forEach { destination ->
                            DropdownMenuItem(
                                text = { Text("Move to ${destination.name}", color = TextPrimary) },
                                onClick = {
                                    moveDestinationId = destination.id
                                    moveMenuExpanded = false
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Move contacts to the trash with it", color = Danger) },
                            onClick = {
                                moveDestinationId = null
                                moveMenuExpanded = false
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onDeleteBook(book.id, moveDestinationId)
                    close()
                },
                colors = ButtonDefaults.buttonColors(containerColor = Danger, contentColor = androidx.compose.ui.graphics.Color.White),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text("Delete", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = close) {
                Text("Cancel", color = TextMuted)
            }
        }
    )
}
