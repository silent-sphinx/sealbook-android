package com.sealbook.app.ui.contacts

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.model.*
import com.sealbook.app.ui.theme.*

/**
 * One contact, open as its own screen.
 *
 * The web client shows this in a modal, but a phone has the whole screen to
 * spend and a card with a profile, several address blocks and a notes field
 * outgrows a dialog quickly. It swaps in over the list the way the note editor
 * does, rather than navigating a route, so the list's scroll and filter survive
 * the trip; the system back and the header arrow both lead back to it.
 */
@Composable
fun ContactDetailScreen(
    contact: Contact,
    addressBooks: List<AddressBook>,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onArchive: (() -> Unit)? = null,
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val context = LocalContext.current

    BackHandler(onBack = onBack)

    val bookName = remember(contact.addressBookId, addressBooks, contact.archived) {
        val book = addressBooks.find { it.id == contact.addressBookId }?.name ?: DEFAULT_ADDRESS_BOOK_NAME
        if (contact.archived) "Archived · $book" else book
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

    Scaffold(
        containerColor = Background,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(Background).statusBarsPadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to contacts",
                            tint = TextPrimary,
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    if (onArchive != null) {
                        IconButton(onClick = onArchive, modifier = Modifier.size(38.dp)) {
                            Icon(
                                if (contact.archived) Icons.Default.Unarchive else Icons.Default.Archive,
                                contentDescription = if (contact.archived) "Restore contact" else "Archive contact",
                                tint = TextMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    IconButton(onClick = onEdit, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit contact", tint = Accent, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = { showDeleteConfirm = true }, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete contact", tint = Danger, modifier = Modifier.size(18.dp))
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = Line)
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            // Identity block: the avatar is tappable into edit, as it is on web.
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ContactAvatar(
                    name = contact.name,
                    avatar = contact.avatar,
                    size = 72.dp,
                    showCameraBadge = true,
                    onClick = onEdit,
                )

                Spacer(modifier = Modifier.width(16.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = contact.displayName(),
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!contact.nickname.isNullOrBlank()) {
                            Text(
                                text = "\"${contact.nickname}\"",
                                color = TextMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        if (!contact.pronouns.isNullOrBlank()) {
                            Surface(
                                color = Surface,
                                shape = RoundedCornerShape(4.dp),
                                modifier = Modifier.padding(vertical = 2.dp),
                            ) {
                                Text(
                                    text = contact.pronouns,
                                    color = TextMuted,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    Text(
                        text = bookName,
                        color = AccentDim,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    )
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
                Spacer(modifier = Modifier.height(16.dp))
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
                Spacer(modifier = Modifier.height(16.dp))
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
                Spacer(modifier = Modifier.height(16.dp))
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
                    Spacer(modifier = Modifier.height(16.dp))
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
                Spacer(modifier = Modifier.height(16.dp))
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
                Spacer(modifier = Modifier.height(16.dp))
            }

            // Notes
            if (!contact.notes.isNullOrBlank()) {
                DetailSectionTitle("NOTES")
                Surface(
                    color = Panel,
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
                Spacer(modifier = Modifier.height(16.dp))
            }

            // The relationship sections, shown whenever the card has them:
            // hiding data the account is holding reads as having lost it.
            contact.profile?.let { profile ->
                ContactProfileView(profile)
                Spacer(modifier = Modifier.height(16.dp))
            }

            Spacer(modifier = Modifier.navigationBarsPadding())
        }
    }

    // Delete confirmation matching web DeleteContactModal.tsx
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
