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
import com.sealbook.app.ui.theme.*

@Composable
fun AddressBookDialog(
    addressBooks: List<AddressBook>,
    contacts: List<Contact>,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onCreateBook: (name: String) -> Unit,
    onRenameBook: (id: String, newName: String) -> Unit,
    onDeleteBook: (id: String, destinationId: String?) -> Unit
) {
    var newBookName by remember { mutableStateOf("") }
    var editingBook by remember { mutableStateOf<AddressBook?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deletingBook by remember { mutableStateOf<AddressBook?>(null) }
    var moveDestinationId by remember { mutableStateOf<String?>(null) }
    var moveMenuExpanded by remember { mutableStateOf(false) }

    val contactCounts = remember(contacts) {
        val map = mutableMapOf<String, Int>()
        for (c in contacts) {
            map[c.addressBookId] = (map[c.addressBookId] ?: 0) + 1
        }
        map
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        containerColor = Panel,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Book, contentDescription = null, tint = Accent, modifier = Modifier.size(24.dp))
                Spacer(modifier = Modifier.width(10.dp))
                Text("Address Books", color = TextPrimary, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleLarge)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    "Organize your contacts into separate encrypted address books.",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall
                )

                Spacer(modifier = Modifier.height(16.dp))

                // Create new book section
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newBookName,
                        onValueChange = { newBookName = it },
                        placeholder = { Text("New address book name…", color = TextMuted, fontSize = 13.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f),
                        colors = formTextFieldColors()
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (newBookName.isNotBlank()) {
                                onCreateBook(newBookName.trim())
                                newBookName = ""
                            }
                        },
                        enabled = newBookName.isNotBlank() && !isLoading,
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text("Add", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider(thickness = 1.dp, color = Line)
                Spacer(modifier = Modifier.height(12.dp))

                // Existing Books list
                addressBooks.forEach { book ->
                    val isDefault = book.id == DEFAULT_ADDRESS_BOOK_ID
                    val count = contactCounts[book.id] ?: 0

                    Surface(
                        color = Background,
                        shape = RoundedCornerShape(10.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Line),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = book.name,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.Medium,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    if (isDefault) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Surface(
                                            color = Surface,
                                            shape = RoundedCornerShape(4.dp)
                                        ) {
                                            Text(
                                                text = "Default",
                                                color = TextMuted,
                                                fontSize = 10.sp,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "$count contact${if (count == 1) "" else "s"}",
                                    color = TextMuted,
                                    fontSize = 12.sp
                                )
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        editingBook = book
                                        renameText = book.name
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Default.Edit, contentDescription = "Rename", tint = TextMuted, modifier = Modifier.size(16.dp))
                                }

                                if (!isDefault) {
                                    IconButton(
                                        onClick = {
                                            deletingBook = book
                                            moveDestinationId = addressBooks.firstOrNull { it.id != book.id }?.id
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Danger, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", color = Accent)
            }
        }
    )

    // Rename Dialog
    editingBook?.let { book ->
        AlertDialog(
            onDismissRequest = { editingBook = null },
            containerColor = Panel,
            title = { Text("Rename address book", color = TextPrimary, fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = formTextFieldColors()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (renameText.isNotBlank()) {
                            onRenameBook(book.id, renameText.trim())
                            editingBook = null
                        }
                    },
                    enabled = renameText.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Save", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingBook = null }) {
                    Text("Cancel", color = TextMuted)
                }
            }
        )
    }

    // Delete confirmation dialog
    deletingBook?.let { book ->
        AlertDialog(
            onDismissRequest = { deletingBook = null },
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
                                    addressBooks.firstOrNull { it.id == moveDestinationId }?.name ?: "Delete contacts",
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
                                text = { Text("Delete contacts", color = Danger) },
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
                        deletingBook = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Danger, contentColor = androidx.compose.ui.graphics.Color.White),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Delete", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingBook = null }) {
                    Text("Cancel", color = TextMuted)
                }
            }
        )
    }
}
