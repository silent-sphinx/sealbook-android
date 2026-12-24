package com.sealbook.app.ui.notes

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatIndentDecrease
import androidx.compose.material.icons.automirrored.filled.FormatIndentIncrease
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.FormatStrikethrough
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Title
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sealbook.app.data.api.AttachmentClient
import com.sealbook.app.data.note.MarkdownEditing.LinePrefix
import com.sealbook.app.data.note.PhotoPreview
import com.sealbook.app.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.sealbook_core.CoreNoteAttachment

/**
 * The formatting row above the keyboard. With text selected it offers the inline
 * marks, as the web's selection bubble does; otherwise the block actions, which
 * the slash menu also reaches.
 */
@Composable
internal fun FormatToolbar(
    uploadingPhoto: Boolean,
    hasSelection: Boolean,
    inList: Boolean,
    onHeading: () -> Unit,
    onWrap: (String) -> Unit,
    onPrefix: (LinePrefix) -> Unit,
    onIndent: (deeper: Boolean) -> Unit,
    onCodeBlock: () -> Unit,
    onLink: () -> Unit,
    onTable: () -> Unit,
    onPhoto: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (hasSelection) {
            ToolButton(Icons.Default.FormatBold, "Bold") { onWrap("**") }
            ToolButton(Icons.Default.FormatItalic, "Italic") { onWrap("*") }
            ToolButton(Icons.Default.FormatStrikethrough, "Strikethrough") { onWrap("~~") }
            ToolButton(Icons.Default.Code, "Inline code") { onWrap("`") }
            ToolButton(Icons.Default.Link, "Link", onLink)
            if (inList) IndentButtons(onIndent)
        } else {
            ToolButton(Icons.Default.Title, "Heading", onHeading)
            ToolButton(Icons.AutoMirrored.Filled.FormatListBulleted, "Bulleted list") { onPrefix(LinePrefix.BULLET) }
            ToolButton(Icons.Default.FormatListNumbered, "Numbered list") { onPrefix(LinePrefix.NUMBERED) }
            ToolButton(Icons.Default.CheckBox, "Task list") { onPrefix(LinePrefix.TASK) }
            if (inList) IndentButtons(onIndent)
            ToolButton(Icons.Default.FormatQuote, "Quote") { onPrefix(LinePrefix.QUOTE) }
            ToolButton(Icons.Default.DataObject, "Code block", onCodeBlock)
            ToolButton(Icons.Default.Link, "Link", onLink)
            ToolButton(Icons.Default.TableChart, "Table", onTable)
            if (uploadingPhoto) {
                Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                }
            } else {
                ToolButton(Icons.Default.AddPhotoAlternate, "Add photo", onPhoto)
            }
        }
    }
}

@Composable
private fun IndentButtons(onIndent: (deeper: Boolean) -> Unit) {
    ToolButton(Icons.AutoMirrored.Filled.FormatIndentDecrease, "Move item out") { onIndent(false) }
    ToolButton(Icons.AutoMirrored.Filled.FormatIndentIncrease, "Move item in") { onIndent(true) }
}

@Composable
private fun ToolButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(icon, contentDescription = label, tint = TextMuted, modifier = Modifier.size(20.dp))
    }
}

/** A photo at full size, downloaded and checked when opened. */
@Composable
internal fun PhotoViewer(
    attachment: CoreNoteAttachment,
    load: suspend (CoreNoteAttachment) -> ByteArray,
    onDismiss: () -> Unit,
) {
    var bitmap by remember(attachment.id) { mutableStateOf<ImageBitmap?>(null) }
    var failure by remember(attachment.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(attachment.id) {
        try {
            val bytes = load(attachment)
            bitmap = withContext(Dispatchers.Default) { PhotoPreview.decodeFull(bytes)?.asImageBitmap() }
            if (bitmap == null) failure = "This photo could not be decoded on this device."
        } catch (t: Throwable) {
            failure = t.message ?: "The photo could not be downloaded."
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            val shown = bitmap
            when {
                shown != null -> Image(
                    bitmap = shown,
                    contentDescription = attachment.filename,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
                failure != null -> Text(
                    failure.orEmpty(),
                    color = TextMuted,
                    fontSize = FontSize.Body,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                )
                else -> CircularProgressIndicator(color = Accent, modifier = Modifier.align(Alignment.Center))
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    attachment.filename,
                    color = Color.White,
                    fontSize = FontSize.Body,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close photo", tint = Color.White)
                }
            }
        }
    }
}

/** [bytes] is null when the file is over the upload ceiling and was not read. */
internal class PickedFile(val bytes: ByteArray?, val name: String, val mime: String)

/** Reads a picked photo, refusing one over the upload ceiling before it is held in memory. */
internal fun readPicked(context: Context, uri: Uri): PickedFile? {
    val resolver = context.contentResolver
    var name = "photo"
    var size = -1L
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            cursor.getString(0)?.let { name = it }
            if (!cursor.isNull(1)) size = cursor.getLong(1)
        }
    }
    if (size > AttachmentClient.MAX_SIZE) return PickedFile(null, name, "")
    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
    return PickedFile(bytes, name, resolver.getType(uri) ?: "application/octet-stream")
}
