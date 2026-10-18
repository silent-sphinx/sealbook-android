package com.sealbook.app.ui.contacts

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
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
import androidx.compose.ui.window.Dialog
import com.sealbook.app.data.contact.ContactProfileSerialization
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
                .verticalScroll(rememberScrollState()),
        ) {
            // Identity block
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ContactAvatar(
                    name = contact.name,
                    avatar = contact.avatar,
                    size = 56.dp,
                    showCameraBadge = true,
                    onClick = onEdit,
                )

                Spacer(modifier = Modifier.width(16.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = contact.displayName(),
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 20.sp,
                            letterSpacing = (-0.3).sp,
                        )
                        if (!contact.pronouns.isNullOrBlank()) {
                            Text(
                                text = contact.pronouns,
                                color = TextMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Surface)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 2.dp),
                    ) {
                        if (!contact.nickname.isNullOrBlank()) {
                            Text(
                                text = "\"${contact.nickname}\"",
                                color = TextMuted,
                                fontSize = 12.sp,
                            )
                        }
                        Text(
                            text = bookName,
                            color = TextMuted,
                            fontSize = 12.sp,
                        )
                    }
                }
            }

            HorizontalDivider(thickness = 1.dp, color = Line)

            // Emails
            if (contact.emails.isNotEmpty()) {
                DetailSection("Emails") {
                    contact.emails.forEach { e ->
                        val label = e.label?.ifBlank { null } ?: when (e.kind) {
                            ChannelKind.WORK -> "Work"
                            ChannelKind.HOME -> "Home"
                            ChannelKind.MOBILE -> "Mobile"
                            ChannelKind.CUSTOM -> "Custom"
                        }
                        DetailRow(
                            label = label,
                            value = e.value,
                            trailingIcon = {
                                Icon(Icons.Default.Email, contentDescription = null, tint = TextMuted.copy(alpha = 0.4f), modifier = Modifier.size(16.dp))
                            },
                            onClick = {
                                context.startActivity(
                                    Intent(Intent.ACTION_SENDTO).apply {
                                        data = Uri.parse("mailto:${Uri.encode(e.value)}")
                                    }
                                )
                            },
                        )
                    }
                }
            }

            // Phones
            if (contact.phones.isNotEmpty()) {
                DetailSection("Phones") {
                    contact.phones.forEach { p ->
                        val label = p.label?.ifBlank { null } ?: when (p.kind) {
                            ChannelKind.WORK -> "Work"
                            ChannelKind.HOME -> "Home"
                            ChannelKind.MOBILE -> "Mobile"
                            ChannelKind.CUSTOM -> "Custom"
                        }
                        DetailRow(
                            label = label,
                            value = p.value,
                            trailingIcon = {
                                Icon(Icons.Default.Phone, contentDescription = null, tint = TextMuted.copy(alpha = 0.4f), modifier = Modifier.size(16.dp))
                            },
                            onClick = {
                                context.startActivity(
                                    Intent(Intent.ACTION_DIAL).apply {
                                        data = Uri.parse("tel:${Uri.encode(p.value)}")
                                    }
                                )
                            },
                        )
                    }
                }
            }

            // Dates
            if (contact.dates.isNotEmpty()) {
                DetailSection("Dates") {
                    contact.dates.forEach { d ->
                        val label = d.label?.ifBlank { null } ?: when (d.kind) {
                            ContactDateKind.BIRTHDAY -> "Birthday"
                            ContactDateKind.ANNIVERSARY -> "Anniversary"
                            ContactDateKind.CUSTOM -> "Event"
                        }
                        DetailRow(
                            label = label,
                            value = ContactProfileSerialization.formatPartialDate(d.date),
                            trailingIcon = {
                                Icon(Icons.Default.Event, contentDescription = null, tint = TextMuted.copy(alpha = 0.3f), modifier = Modifier.size(16.dp))
                            },
                        )
                    }
                }
            }

            // Social profiles
            if (contact.socials.isNotEmpty()) {
                DetailSection("Social Profiles") {
                    contact.socials.forEach { s ->
                        val url = socialUrl(s.platform, s.handle)
                        DetailRow(
                            label = s.platform,
                            value = s.handle,
                            trailingIcon = if (url != null) {
                                {
                                    Icon(Icons.Default.OpenInNew, contentDescription = null, tint = TextMuted.copy(alpha = 0.4f), modifier = Modifier.size(14.dp))
                                }
                            } else null,
                            onClick = url?.let { { openExternal(Uri.parse(it)) } },
                        )
                    }
                }
            }

            // Work
            if (contact.work.isNotEmpty()) {
                DetailSection("Work") {
                    contact.work.forEach { w ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                        ) {
                            Text(w.organization, color = TextPrimary, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                            if (!w.title.isNullOrBlank()) {
                                Text(w.title, color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = Line.copy(alpha = 0.6f))
                    }
                }
            }

            // Address
            contact.address?.let { addr ->
                val lines = listOfNotNull(addr.street1, addr.street2, addr.locality, addr.region, addr.postcode, addr.country)
                if (lines.isNotEmpty()) {
                    DetailSection("Address") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val query = lines.joinToString(", ")
                                    openExternal(Uri.parse("geo:0,0?q=${Uri.encode(query)}"))
                                }
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                lines.forEach { line ->
                                    Text(line, color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp)
                                }
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(Icons.Default.Place, contentDescription = null, tint = TextMuted.copy(alpha = 0.4f), modifier = Modifier.size(16.dp).padding(top = 2.dp))
                        }
                        HorizontalDivider(thickness = 1.dp, color = Line.copy(alpha = 0.6f))
                    }
                }
            }

            // Notes
            if (!contact.notes.isNullOrBlank()) {
                DetailSection("Notes") {
                    Text(
                        text = contact.notes,
                        color = TextPrimary,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                    HorizontalDivider(thickness = 1.dp, color = Line.copy(alpha = 0.6f))
                }
            }

            // Attachment thumbnails
            if (contact.attachments.isNotEmpty()) {
                ContactAttachmentsSection(contact.attachments)
            }

            // Relationship sections
            contact.profile?.let { profile ->
                ContactProfileView(profile)
            }

            // Timestamps
            val createdAt = contact.createdAt
            val updatedAt = contact.updatedAt?.takeIf { it != createdAt }
            if (createdAt != null || updatedAt != null) {
                HorizontalDivider(thickness = 1.dp, color = Line.copy(alpha = 0.5f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    if (createdAt != null) {
                        Column {
                            Text("Created", color = TextMuted.copy(alpha = 0.7f), fontSize = 10.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.5.sp)
                            Text(formatTimestamp(createdAt), color = TextMuted, fontSize = 11.sp)
                        }
                    }
                    if (updatedAt != null) {
                        Column {
                            Text("Modified", color = TextMuted.copy(alpha = 0.7f), fontSize = 10.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.5.sp)
                            Text(formatTimestamp(updatedAt), color = TextMuted, fontSize = 11.sp)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.navigationBarsPadding())
        }
    }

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
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Danger, contentColor = Color.White),
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text("Delete", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel", color = TextMuted)
                }
            },
        )
    }
}

@Composable
private fun DetailSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Surface.copy(alpha = 0.8f))
                .padding(horizontal = 20.dp, vertical = 6.dp),
        ) {
            Text(
                text = title.uppercase(),
                color = TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.5.sp,
            )
        }
        HorizontalDivider(thickness = 1.dp, color = Line.copy(alpha = 0.6f))
        content()
    }
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
    trailingIcon: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val modifier = if (onClick != null) {
        Modifier.fillMaxWidth().clickable(onClick = onClick)
    } else {
        Modifier.fillMaxWidth()
    }
    Row(
        modifier = modifier.padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label.uppercase(),
            color = TextMuted.copy(alpha = 0.7f),
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.8.sp,
            modifier = Modifier.width(72.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            color = TextPrimary,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            modifier = Modifier.weight(1f),
        )
        if (trailingIcon != null) {
            Spacer(modifier = Modifier.width(8.dp))
            trailingIcon()
        }
    }
    HorizontalDivider(thickness = 1.dp, color = Line.copy(alpha = 0.6f))
}

private fun formatTimestamp(iso: String): String {
    return try {
        val instant = java.time.Instant.parse(iso)
        val zdt = instant.atZone(java.time.ZoneId.systemDefault())
        val formatter = java.time.format.DateTimeFormatter.ofLocalizedDateTime(
            java.time.format.FormatStyle.MEDIUM,
            java.time.format.FormatStyle.SHORT,
        )
        zdt.format(formatter)
    } catch (_: Exception) {
        iso
    }
}

@Composable
private fun ContactAttachmentsSection(attachments: List<ContactAttachment>) {
    var lightboxIndex by remember { mutableStateOf<Int?>(null) }

    DetailSection("Photos & Attachments") {
        // Fixed-height grid: 4 columns, each cell square
        val cellSize = 72.dp
        val columns = 4
        val rows = (attachments.size + columns - 1) / columns
        val gridHeight = cellSize * rows + 4.dp * (rows - 1).coerceAtLeast(0)
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp)
                .height(gridHeight),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            userScrollEnabled = false,
        ) {
            itemsIndexed(attachments) { index, attachment ->
                val bitmap = rememberAvatarBitmap(attachment.thumbnail)
                Box(
                    modifier = Modifier
                        .size(cellSize)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Surface)
                        .clickable { lightboxIndex = index },
                    contentAlignment = Alignment.Center,
                ) {
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = attachment.filename,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    } else {
                        Icon(
                            Icons.Default.Image,
                            contentDescription = null,
                            tint = TextMuted.copy(alpha = 0.4f),
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = Line.copy(alpha = 0.6f))
    }

    val idx = lightboxIndex
    if (idx != null) {
        var current by remember(idx) { mutableStateOf(idx) }
        Dialog(onDismissRequest = { lightboxIndex = null }) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.95f), RoundedCornerShape(12.dp))
                    .padding(8.dp),
            ) {
                val bmp = rememberAvatarBitmap(attachments[current].thumbnail)
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = attachments[current].filename,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp)),
                        contentScale = ContentScale.FillWidth,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(attachments[current].filename, color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
                    }
                }
                if (attachments.size > 1) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        IconButton(
                            onClick = { current = (current - 1 + attachments.size) % attachments.size },
                            enabled = true,
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Previous", tint = Color.White)
                        }
                        IconButton(
                            onClick = { current = (current + 1) % attachments.size },
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Next", tint = Color.White)
                        }
                    }
                }
            }
        }
    }
}
