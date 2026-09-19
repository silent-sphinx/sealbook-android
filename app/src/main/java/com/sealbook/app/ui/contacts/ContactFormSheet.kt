package com.sealbook.app.ui.contacts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.sealbook.app.data.model.*
import com.sealbook.app.ui.theme.*
import java.io.ByteArrayOutputStream
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactFormDialog(
    initialDraft: ContactDraft = ContactDraft(),
    existingId: String? = null,
    addressBooks: List<AddressBook>,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onSave: (draft: ContactDraft, existingId: String?) -> Unit
) {
    val context = LocalContext.current

    var name by remember { mutableStateOf(initialDraft.name) }
    var nickname by remember { mutableStateOf(initialDraft.nickname ?: "") }
    var pronouns by remember { mutableStateOf(initialDraft.pronouns ?: "") }
    var avatar by remember { mutableStateOf(initialDraft.avatar) }
    var addressBookId by remember { mutableStateOf(initialDraft.addressBookId) }

    var emails by remember { mutableStateOf(initialDraft.emails.toMutableList()) }
    var phones by remember { mutableStateOf(initialDraft.phones.toMutableList()) }

    var org by remember { mutableStateOf(initialDraft.work.firstOrNull()?.organization ?: "") }
    var title by remember { mutableStateOf(initialDraft.work.firstOrNull()?.title ?: "") }

    var street1 by remember { mutableStateOf(initialDraft.address?.street1 ?: "") }
    var street2 by remember { mutableStateOf(initialDraft.address?.street2 ?: "") }
    var locality by remember { mutableStateOf(initialDraft.address?.locality ?: "") }
    var region by remember { mutableStateOf(initialDraft.address?.region ?: "") }
    var postcode by remember { mutableStateOf(initialDraft.address?.postcode ?: "") }
    var country by remember { mutableStateOf(initialDraft.address?.country ?: "") }

    var dates by remember { mutableStateOf(initialDraft.dates.toMutableList()) }
    var socials by remember { mutableStateOf(initialDraft.socials.toMutableList()) }
    var notes by remember { mutableStateOf(initialDraft.notes ?: "") }

    var showBookDropdown by remember { mutableStateOf(false) }
    var showWork by remember { mutableStateOf(initialDraft.work.isNotEmpty()) }
    var showAddress by remember {
        mutableStateOf(
            initialDraft.address?.let {
                listOf(it.street1, it.street2, it.locality, it.region, it.postcode, it.country)
                    .any { value -> !value.isNullOrBlank() }
            } == true
        )
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            val b64 = uriToOptimizedBase64(context, uri)
            if (b64 != null) {
                avatar = b64
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        containerColor = Panel,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (existingId != null) "Edit contact" else "New contact",
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.titleLarge
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                // Avatar Picker Section matching web
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)
                ) {
                    ContactAvatar(
                        name = name.ifBlank { "New Contact" },
                        avatar = avatar,
                        size = 72.dp,
                        showCameraBadge = true,
                        onClick = { photoPickerLauncher.launch("image/*") }
                    )

                    Spacer(modifier = Modifier.width(16.dp))

                    Column {
                        Button(
                            onClick = { photoPickerLauncher.launch("image/*") },
                            colors = ButtonDefaults.buttonColors(containerColor = Surface, contentColor = TextPrimary),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (avatar != null) "Change photo" else "Add photo", fontSize = 13.sp)
                        }
                        if (avatar != null) {
                            Spacer(modifier = Modifier.height(4.dp))
                            TextButton(
                                onClick = { avatar = null },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                Text("Remove", color = Danger, fontSize = 12.sp)
                            }
                        }
                    }
                }

                // Name, Nickname, Pronouns
                FormSectionTitle("BASIC INFO")
                InputField(label = "Full Name *", value = name, onValueChange = { name = it })
                InputField(label = "Nickname", value = nickname, onValueChange = { nickname = it })
                InputField(label = "Pronouns", value = pronouns, onValueChange = { pronouns = it }, placeholder = "e.g. they/them")

                // Address Book Selector
                Spacer(modifier = Modifier.height(10.dp))
                Text("Address Book", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                Spacer(modifier = Modifier.height(4.dp))
                Box {
                    val currentBookName = addressBooks.find { it.id == addressBookId }?.name ?: DEFAULT_ADDRESS_BOOK_NAME
                    OutlinedCard(
                        onClick = { showBookDropdown = true },
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.outlinedCardColors(containerColor = Background),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Line)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(currentBookName, color = TextPrimary, fontSize = 14.sp)
                            Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = TextMuted)
                        }
                    }
                    DropdownMenu(
                        expanded = showBookDropdown,
                        onDismissRequest = { showBookDropdown = false },
                        modifier = Modifier.background(Panel).border(1.dp, Line, RoundedCornerShape(8.dp))
                    ) {
                        addressBooks.forEach { b ->
                            DropdownMenuItem(
                                text = { Text(b.name, color = TextPrimary) },
                                onClick = {
                                    addressBookId = b.id
                                    showBookDropdown = false
                                }
                            )
                        }
                    }
                }

                // Emails Section
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FormSectionTitle("EMAIL ADDRESSES")
                    TextButton(onClick = { emails = (emails + ContactChannel(kind = ChannelKind.HOME)).toMutableList() }) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add new email", color = Accent, fontSize = 13.sp)
                    }
                }
                emails.forEachIndexed { index, ch ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = ch.value,
                            onValueChange = { newVal ->
                                val updated = emails.toMutableList()
                                updated[index] = ch.copy(value = newVal)
                                emails = updated
                            },
                            placeholder = { Text("email@example.com", color = TextMuted, fontSize = 13.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f),
                            colors = formTextFieldColors()
                        )
                        IconButton(onClick = {
                            val updated = emails.toMutableList()
                            updated.removeAt(index)
                            emails = updated
                        }) {
                            Icon(Icons.Default.Close, contentDescription = "Delete", tint = TextMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                // Phones Section
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FormSectionTitle("PHONE NUMBERS")
                    TextButton(onClick = { phones = (phones + ContactChannel(kind = ChannelKind.MOBILE)).toMutableList() }) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add new phone", color = Accent, fontSize = 13.sp)
                    }
                }
                phones.forEachIndexed { index, ch ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = ch.value,
                            onValueChange = { newVal ->
                                val updated = phones.toMutableList()
                                updated[index] = ch.copy(value = newVal)
                                phones = updated
                            },
                            placeholder = { Text("+1 555 123 4567", color = TextMuted, fontSize = 13.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f),
                            colors = formTextFieldColors()
                        )
                        IconButton(onClick = {
                            val updated = phones.toMutableList()
                            updated.removeAt(index)
                            phones = updated
                        }) {
                            Icon(Icons.Default.Close, contentDescription = "Delete", tint = TextMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                // Work Section
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FormSectionTitle("WORK")
                    if (!showWork) {
                        TextButton(onClick = { showWork = true }) {
                            Icon(Icons.Default.Add, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Add new workplace", color = Accent, fontSize = 13.sp)
                        }
                    }
                }
                if (showWork) {
                    InputField(label = "Organization / Company", value = org, onValueChange = { org = it })
                    InputField(label = "Job Title", value = title, onValueChange = { title = it })
                }

                // Physical Address
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FormSectionTitle("POSTAL ADDRESS")
                    TextButton(
                        onClick = {
                            if (showAddress) {
                                street1 = ""
                                street2 = ""
                                locality = ""
                                region = ""
                                postcode = ""
                                country = ""
                                showAddress = false
                            } else {
                                showAddress = true
                            }
                        }
                    ) {
                        if (!showAddress) {
                            Icon(Icons.Default.Add, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Add new address", color = Accent, fontSize = 13.sp)
                        } else {
                            Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = TextMuted, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Clear address", color = TextMuted, fontSize = 13.sp)
                        }
                    }
                }
                if (showAddress) {
                    InputField(label = "Street 1", value = street1, onValueChange = { street1 = it })
                    InputField(label = "Street 2", value = street2, onValueChange = { street2 = it })
                    InputField(label = "City / Locality", value = locality, onValueChange = { locality = it })
                    InputField(label = "State / Region", value = region, onValueChange = { region = it })
                    InputField(label = "Postal Code", value = postcode, onValueChange = { postcode = it })
                    InputField(label = "Country", value = country, onValueChange = { country = it })
                }

                // Dates Section
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FormSectionTitle("DATES")
                    TextButton(onClick = { dates = (dates + ContactDate(kind = ContactDateKind.BIRTHDAY)).toMutableList() }) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add new date", color = Accent, fontSize = 13.sp)
                    }
                }
                dates.forEachIndexed { index, d ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = d.date,
                            onValueChange = { newVal ->
                                val updated = dates.toMutableList()
                                updated[index] = d.copy(date = newVal)
                                dates = updated
                            },
                            placeholder = { Text("YYYY-MM-DD", color = TextMuted, fontSize = 13.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f),
                            colors = formTextFieldColors()
                        )
                        IconButton(onClick = {
                            val updated = dates.toMutableList()
                            updated.removeAt(index)
                            dates = updated
                        }) {
                            Icon(Icons.Default.Close, contentDescription = "Delete", tint = TextMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                // Socials Section
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FormSectionTitle("SOCIAL PROFILES")
                    TextButton(onClick = { socials = (socials + ContactSocial(platform = "x", handle = "")).toMutableList() }) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add new social", color = Accent, fontSize = 13.sp)
                    }
                }
                socials.forEachIndexed { index, s ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = s.platform,
                            onValueChange = { newVal ->
                                val updated = socials.toMutableList()
                                updated[index] = s.copy(platform = newVal)
                                socials = updated
                            },
                            placeholder = { Text("Platform (e.g. x)", color = TextMuted, fontSize = 12.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(0.4f),
                            colors = formTextFieldColors()
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        OutlinedTextField(
                            value = s.handle,
                            onValueChange = { newVal ->
                                val updated = socials.toMutableList()
                                updated[index] = s.copy(handle = newVal)
                                socials = updated
                            },
                            placeholder = { Text("@username", color = TextMuted, fontSize = 12.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(0.6f),
                            colors = formTextFieldColors()
                        )
                        IconButton(onClick = {
                            val updated = socials.toMutableList()
                            updated.removeAt(index)
                            socials = updated
                        }) {
                            Icon(Icons.Default.Close, contentDescription = "Delete", tint = TextMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                // Notes Section
                Spacer(modifier = Modifier.height(16.dp))
                FormSectionTitle("NOTES")
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    minLines = 3,
                    maxLines = 6,
                    placeholder = { Text("Add notes…", color = TextMuted, fontSize = 13.sp) },
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = formTextFieldColors()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val workList = if (org.isNotBlank() || title.isNotBlank()) {
                        listOf(ContactWork(organization = org.trim(), title = title.trim().ifBlank { null }))
                    } else emptyList()

                    val addressObj = if (street1.isNotBlank() || street2.isNotBlank() || locality.isNotBlank() ||
                        region.isNotBlank() || postcode.isNotBlank() || country.isNotBlank()
                    ) {
                        ContactAddress(
                            street1 = street1.trim().ifBlank { null },
                            street2 = street2.trim().ifBlank { null },
                            locality = locality.trim().ifBlank { null },
                            region = region.trim().ifBlank { null },
                            postcode = postcode.trim().ifBlank { null },
                            country = country.trim().ifBlank { null }
                        )
                    } else null

                    val draft = ContactDraft(
                        name = name.trim(),
                        nickname = nickname.trim().ifBlank { null },
                        pronouns = pronouns.trim().ifBlank { null },
                        emails = emails.filter { it.value.isNotBlank() },
                        phones = phones.filter { it.value.isNotBlank() },
                        address = addressObj,
                        work = workList,
                        dates = dates.filter { it.date.isNotBlank() },
                        socials = socials.filter { it.handle.isNotBlank() },
                        notes = notes.trim().ifBlank { null },
                        avatar = avatar?.trim()?.ifBlank { null },
                        addressBookId = addressBookId,
                        createdAt = initialDraft.createdAt,
                    )
                    onSave(draft, existingId)
                },
                enabled = name.isNotBlank() && !isLoading,
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                shape = RoundedCornerShape(8.dp)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Background, strokeWidth = 2.dp)
                } else {
                    Text(if (existingId != null) "Update contact" else "Save contact", fontWeight = FontWeight.SemiBold)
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

@Composable
private fun FormSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall,
        color = TextMuted,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.sp,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
    )
}

@Composable
private fun InputField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String? = null
) {
    Text(text = label, style = MaterialTheme.typography.bodySmall, color = TextMuted)
    Spacer(modifier = Modifier.height(4.dp))
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = placeholder?.let { { Text(it, color = TextMuted, fontSize = 13.sp) } },
        singleLine = true,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        colors = formTextFieldColors()
    )
}

@Composable
fun formTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = AccentDim,
    unfocusedBorderColor = Line,
    focusedContainerColor = Background,
    unfocusedContainerColor = Background,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary
)
