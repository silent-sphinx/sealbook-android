package com.sealbook.app.ui.contacts

import android.content.Intent
import android.net.Uri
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import com.sealbook.app.data.model.*
import com.sealbook.app.ui.theme.*

@Composable
fun ContactDetailDialog(
    contact: Contact,
    addressBooks: List<AddressBook>,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val context = LocalContext.current

    val bookName = remember(contact.addressBookId, addressBooks) {
        addressBooks.find { it.id == contact.addressBookId }?.name ?: DEFAULT_ADDRESS_BOOK_NAME
    }

    fun socialUrl(platform: String, handle: String): String? {
        val value = handle.trim()
        if (value.startsWith("http://") || value.startsWith("https://")) return value
        val clean = value.removePrefix("@").trim()
        return when {
            platform.contains("github", ignoreCase = true) -> "https://github.com/$clean"
            platform.contains("twitter", ignoreCase = true) || platform.equals("x", ignoreCase = true) -> "https://x.com/$clean"
            platform.contains("linkedin", ignoreCase = true) -> "https://linkedin.com/in/$clean"
            platform.contains("instagram", ignoreCase = true) -> "https://instagram.com/$clean"
            platform.contains("bluesky", ignoreCase = true) || platform.contains("bsky", ignoreCase = true) -> "https://bsky.app/profile/$clean"
            platform.contains("telegram", ignoreCase = true) || platform.equals("tg", ignoreCase = true) -> "https://t.me/$clean"
            else -> null
        }
    }

    fun openExternal(uri: Uri) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Avatar badge
                ContactAvatar(
                    name = contact.name,
                    avatar = contact.avatar,
                    size = 56.dp,
                    showCameraBadge = true,
                    onClick = onEdit
                )

                Spacer(modifier = Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = contact.name,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.titleLarge
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!contact.nickname.isNullOrBlank()) {
                            Text(
                                text = "\"${contact.nickname}\"",
                                color = TextMuted,
                                style = MaterialTheme.typography.bodySmall
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        if (!contact.pronouns.isNullOrBlank()) {
                            Surface(
                                color = Surface,
                                shape = RoundedCornerShape(4.dp),
                                modifier = Modifier.padding(vertical = 2.dp)
                            ) {
                                Text(
                                    text = contact.pronouns,
                                    color = TextMuted,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = bookName,
                        color = AccentDim,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                // Action Buttons Row: Edit & Delete matching web
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onEdit,
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f).height(38.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp)
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Edit", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }

                    Button(
                        onClick = { showDeleteConfirm = true },
                        colors = ButtonDefaults.buttonColors(containerColor = Surface, contentColor = Danger),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f).height(38.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp)
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null, tint = Danger, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Delete", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }
                }

                // Emails
                if (contact.emails.isNotEmpty()) {
                    DetailSectionTitle("EMAILS")
                    contact.emails.forEach { e ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    context.startActivity(
                                        Intent(Intent.ACTION_SENDTO).apply {
                                            data = Uri.parse("mailto:${Uri.encode(e.value)}")
                                        }
                                    )
                                }
                                .padding(vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Email, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(e.value, color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                                val label = e.label ?: e.kind.name.lowercase().replaceFirstChar { it.uppercase() }
                                Text(label, color = TextMuted, fontSize = 11.sp)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                // Phones
                if (contact.phones.isNotEmpty()) {
                    DetailSectionTitle("PHONE NUMBERS")
                    contact.phones.forEach { p ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    context.startActivity(
                                        Intent(Intent.ACTION_DIAL).apply {
                                            data = Uri.parse("tel:${Uri.encode(p.value)}")
                                        }
                                    )
                                }
                                .padding(vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Phone, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(p.value, color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                                val label = p.label ?: p.kind.name.lowercase().replaceFirstChar { it.uppercase() }
                                Text(label, color = TextMuted, fontSize = 11.sp)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                // Work
                if (contact.work.isNotEmpty()) {
                    DetailSectionTitle("WORK")
                    contact.work.forEach { w ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
                            Icon(Icons.Default.Business, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                if (!w.title.isNullOrBlank()) "${w.title} at ${w.organization}" else w.organization,
                                color = TextPrimary,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                // Address
                contact.address?.let { addr ->
                    val lines = listOfNotNull(addr.street1, addr.street2, addr.locality, addr.region, addr.postcode, addr.country)
                    if (lines.isNotEmpty()) {
                        DetailSectionTitle("ADDRESS")
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier
                                .clickable {
                                    val query = lines.joinToString(", ")
                                    openExternal(Uri.parse("geo:0,0?q=${Uri.encode(query)}"))
                                }
                                .padding(vertical = 3.dp)
                        ) {
                            Icon(Icons.Default.Place, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp).padding(top = 2.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                lines.forEach { l ->
                                    Text(l, color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }

                // Dates
                if (contact.dates.isNotEmpty()) {
                    DetailSectionTitle("DATES & EVENTS")
                    contact.dates.forEach { d ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
                            Icon(Icons.Default.Event, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(d.date, color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                                val label = d.label ?: when (d.kind) {
                                    ContactDateKind.BIRTHDAY -> "Birthday"
                                    ContactDateKind.ANNIVERSARY -> "Anniversary"
                                    ContactDateKind.CUSTOM -> "Event"
                                }
                                Text(label, color = TextMuted, fontSize = 11.sp)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                // Socials
                if (contact.socials.isNotEmpty()) {
                    DetailSectionTitle("SOCIAL PROFILES")
                    contact.socials.forEach { s ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clickable {
                                    socialUrl(s.platform, s.handle)?.let { openExternal(Uri.parse(it)) }
                                }
                                .padding(vertical = 3.dp)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(s.handle, color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                                Text(s.platform.uppercase(), color = TextMuted, fontSize = 11.sp)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                // Notes
                if (!contact.notes.isNullOrBlank()) {
                    DetailSectionTitle("NOTES")
                    Surface(
                        color = Background,
                        shape = RoundedCornerShape(8.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Line),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    ) {
                        Text(
                            text = contact.notes,
                            color = TextPrimary,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                // The relationship sections, shown whenever the card has them:
                // hiding data the account is holding reads as having lost it.
                contact.profile?.let { profile ->
                    ContactProfileView(profile)
                    Spacer(modifier = Modifier.height(12.dp))
                }

            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = Accent)
            }
        }
    )

    // Delete Confirmation Dialog matching web DeleteContactModal.tsx
    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = Panel,
            title = {
                Text("Delete contact?", color = TextPrimary, fontWeight = FontWeight.SemiBold)
            },
            text = {
                Text(
                    "Are you sure you want to delete \"${contact.name}\"? This action cannot be undone and will remove the contact from your encrypted vault.",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Danger, contentColor = Color.White),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Delete", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel", color = TextMuted)
                }
            }
        )
    }
}

@Composable
private fun DetailSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall,
        color = TextMuted,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.sp,
        modifier = Modifier.padding(bottom = 4.dp)
    )
}
