package com.sealbook.app.ui.contacts

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sealbook.app.data.model.ContactAttachment
import com.sealbook.app.data.note.PhotoPreview
import com.sealbook.app.ui.components.ButtonTone
import com.sealbook.app.ui.notes.readPicked
import com.sealbook.app.ui.components.ConfirmDialog
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.PickedAttachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.sealbook.app.ui.components.LocalFilePicks
import com.sealbook.app.ui.components.OnFilesPicked
import com.sealbook.app.ui.components.PickSlot

/**
 * The contact's photos and files, as the web's `ContactAttachmentsSection`:
 * a grid of thumbnails, a full-screen viewer that downloads the original, and
 * add and delete that write straight to the vault rather than through the form.
 */
@Composable
internal fun ContactAttachmentsSection(
    contactId: String,
    attachments: List<ContactAttachment>,
    readOnly: Boolean,
    uploading: Boolean,
    deletingId: String?,
    onAdd: (List<PickedAttachment>) -> Unit,
    onDelete: (String) -> Unit,
    load: suspend (ContactAttachment) -> ByteArray,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var menuOpen by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<Int?>(null) }
    val busy = uploading || deletingId != null

    fun accept(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            val picked = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    readPicked(context, uri)?.let { PickedAttachment(it.bytes, it.name, it.mime) }
                }
            }
            onAdd(picked)
        }
    }

    val picks = LocalFilePicks.current
    OnFilesPicked(PickSlot.CONTACT_FILES, ready = picks.waiting(PickSlot.CONTACT_FILES)?.first() == contactId) { uris, _ ->
        accept(uris)
    }

    if (readOnly && attachments.isEmpty()) return

    DetailSection(
        title = "Photos and attachments",
        action = if (readOnly) null else {
            {
                Box {
                    IconButton(onClick = { menuOpen = true }, enabled = !busy) {
                        Icon(Icons.Default.Add, contentDescription = "Add attachments", tint = TextMuted, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = Elevated) {
                        DropdownMenuItem(
                            text = { Text("Photos", color = TextPrimary, fontSize = FontSize.Body) },
                            onClick = {
                                menuOpen = false
                                picks.pick(PickSlot.CONTACT_FILES, listOf(contactId)) {
                                    photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Files", color = TextPrimary, fontSize = FontSize.Body) },
                            onClick = {
                                menuOpen = false
                                picks.pick(PickSlot.CONTACT_FILES, listOf(contactId)) { contents.launch("*/*") }
                            },
                        )
                    }
                }
            }
        },
    ) {
        if (attachments.isEmpty() && !uploading) {
            Text(
                "Add photos or files",
                color = Accent,
                fontSize = FontSize.Body,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { menuOpen = true }
                    .padding(horizontal = CARD_PADDING, vertical = 12.dp),
            )
        } else {
            val columns = 4
            val cells = attachments.size + if (uploading) 1 else 0
            val rows = (cells + columns - 1) / columns
            BoxWithConstraints(modifier = Modifier.fillMaxWidth().padding(horizontal = CARD_PADDING, vertical = 10.dp)) {
                val gap = 6.dp
                val cell = (maxWidth - gap * (columns - 1)) / columns
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier.fillMaxWidth().height(cell * rows + gap * (rows - 1).coerceAtLeast(0)),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    verticalArrangement = Arrangement.spacedBy(gap),
                    userScrollEnabled = false,
                ) {
                    itemsIndexed(attachments, key = { _, a -> a.id }) { index, attachment ->
                        AttachmentTile(attachment, Modifier.size(cell)) { viewing = index }
                    }
                    if (uploading) {
                        item(key = "uploading") {
                            Box(
                                modifier = Modifier
                                    .size(cell)
                                    .clip(Radius.Md)
                                    .border(1.dp, DividerStrong, Radius.Md)
                                    .background(Surface.copy(alpha = 0.5f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(color = Accent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    LaunchedEffect(attachments.isEmpty()) {
        if (attachments.isEmpty()) viewing = null
    }
    viewing?.takeIf { attachments.isNotEmpty() }?.let { start ->
        AttachmentViewer(
            attachments = attachments,
            initialPage = start.coerceAtMost(attachments.lastIndex),
            readOnly = readOnly,
            deletingId = deletingId,
            onDelete = onDelete,
            load = load,
            onDismiss = { viewing = null },
        )
    }
}

@Composable
private fun AttachmentTile(attachment: ContactAttachment, modifier: Modifier, onClick: () -> Unit) {
    val bitmap = remember(attachment.thumbnail) { PhotoPreview.decodeDataUrl(attachment.thumbnail)?.asImageBitmap() }
    Box(
        modifier = modifier
            .clip(Radius.Md)
            .border(1.dp, DividerStrong, Radius.Md)
            .background(Surface)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        when {
            bitmap != null -> Image(
                bitmap = bitmap,
                contentDescription = attachment.filename,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            attachment.isImage -> Icon(Icons.Default.Image, contentDescription = attachment.filename, tint = TextMuted.copy(alpha = 0.5f), modifier = Modifier.size(24.dp))
            else -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(6.dp)) {
                Icon(Icons.AutoMirrored.Filled.InsertDriveFile, contentDescription = null, tint = TextMuted.copy(alpha = 0.6f), modifier = Modifier.size(22.dp))
                Text(
                    attachment.filename,
                    color = TextMuted.copy(alpha = 0.7f),
                    fontSize = FontSize.Caption,
                    lineHeight = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/** Swipes between the contact's attachments, each downloaded and checked when shown. */
@Composable
private fun AttachmentViewer(
    attachments: List<ContactAttachment>,
    initialPage: Int,
    readOnly: Boolean,
    deletingId: String?,
    onDelete: (String) -> Unit,
    load: suspend (ContactAttachment) -> ByteArray,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(initialPage = initialPage) { attachments.size }
    val current = attachments.getOrNull(pager.currentPage.coerceAtMost(attachments.lastIndex))
    var confirming by remember { mutableStateOf<ContactAttachment?>(null) }
    var saving by remember { mutableStateOf<ContactAttachment?>(null) }
    var saveError by remember { mutableStateOf<String?>(null) }

    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val attachment = saving
        saving = null
        if (uri == null || attachment == null) return@rememberLauncherForActivityResult
        scope.launch {
            saveError = runCatching {
                val bytes = load(attachment)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                        ?: error("The file could not be written.")
                }
            }.exceptionOrNull()?.let { it.message ?: "The file could not be saved." }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(
                state = pager,
                key = { attachments[it].id },
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                AttachmentPage(attachments[page], load)
            }

            Column(modifier = Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.5f)).statusBarsPadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        current?.filename.orEmpty(),
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = FontSize.Body,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(start = 8.dp),
                    )
                    IconButton(
                        onClick = {
                            current?.let {
                                saving = it
                                saver.launch(it.filename)
                            }
                        },
                    ) {
                        Icon(Icons.Default.Download, contentDescription = "Save to device", tint = Color.White.copy(alpha = 0.8f))
                    }
                    if (!readOnly) {
                        IconButton(onClick = { confirming = current }, enabled = deletingId == null) {
                            if (deletingId != null && deletingId == current?.id) {
                                CircularProgressIndicator(color = Danger, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                            } else {
                                Icon(Icons.Default.Delete, contentDescription = "Delete attachment", tint = Danger.copy(alpha = 0.85f))
                            }
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                    }
                }
                saveError?.let {
                    Text(it, color = Danger, fontSize = FontSize.Caption, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                }
            }

            if (attachments.size > 1) {
                Row(
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    attachments.indices.forEach { i ->
                        val selected = i == pager.currentPage
                        Box(
                            modifier = Modifier
                                .height(6.dp)
                                .width(if (selected) 16.dp else 6.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = if (selected) 1f else 0.4f))
                                .clickable { scope.launch { pager.animateScrollToPage(i) } },
                        )
                    }
                }
            }
        }

        confirming?.let { attachment ->
            ConfirmDialog(
                heading = "Delete “${attachment.filename}”?",
                body = "The file is removed from this contact and deleted from your encrypted vault on every paired device. This cannot be undone.",
                confirmLabel = "Delete",
                tone = ButtonTone.Danger,
                onConfirm = {
                    confirming = null
                    onDelete(attachment.id)
                },
                onDismiss = { confirming = null },
            )
        }
    }
}

@Composable
private fun AttachmentPage(attachment: ContactAttachment, load: suspend (ContactAttachment) -> ByteArray) {
    val thumbnail = remember(attachment.thumbnail) { PhotoPreview.decodeDataUrl(attachment.thumbnail)?.asImageBitmap() }
    var full by remember(attachment.id) { mutableStateOf<ImageBitmap?>(null) }
    var loaded by remember(attachment.id) { mutableStateOf(false) }
    var failure by remember(attachment.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(attachment.id) {
        try {
            val bytes = load(attachment)
            if (attachment.isImage) {
                full = withContext(Dispatchers.Default) { PhotoPreview.decodeFull(bytes)?.asImageBitmap() }
                if (full == null) failure = "This photo could not be decoded on this device."
            }
            loaded = true
        } catch (t: Throwable) {
            failure = t.message ?: "The attachment could not be downloaded."
        }
    }

    Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
        val shown = full ?: thumbnail?.takeIf { attachment.isImage && failure == null }
        when {
            shown != null -> {
                Image(
                    bitmap = shown,
                    contentDescription = attachment.filename,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
                if (full == null) {
                    CircularProgressIndicator(color = Color.White.copy(alpha = 0.8f), strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                }
            }
            failure != null -> Text(failure.orEmpty(), color = Color.White.copy(alpha = 0.6f), fontSize = FontSize.Body, textAlign = TextAlign.Center)
            !loaded -> CircularProgressIndicator(color = Color.White.copy(alpha = 0.8f), strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
            else -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.AutoMirrored.Filled.InsertDriveFile, contentDescription = null, tint = Color.White.copy(alpha = 0.4f), modifier = Modifier.size(64.dp))
                Text(attachment.filename, color = Color.White.copy(alpha = 0.75f), fontSize = FontSize.Body, textAlign = TextAlign.Center)
                Text(
                    "${attachment.mimeType} · ${formatBytes(attachment.byteSize)}",
                    color = Color.White.copy(alpha = 0.45f),
                    fontSize = FontSize.Caption,
                )
            }
        }
    }
}

private val ContactAttachment.isImage: Boolean get() = mimeType.startsWith("image/")

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    bytes >= 1024 -> "${bytes / 1024} KB"
    else -> "$bytes B"
}
