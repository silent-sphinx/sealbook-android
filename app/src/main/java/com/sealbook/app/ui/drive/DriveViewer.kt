package com.sealbook.app.ui.drive

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sealbook.app.data.api.AttachmentClient
import com.sealbook.app.data.drive.DriveFileNames
import com.sealbook.app.data.drive.DrivePreview
import com.sealbook.app.data.drive.PreviewKind
import com.sealbook.app.data.model.DriveFile
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.note.PhotoPreview
import com.sealbook.app.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

private sealed interface Viewed {
    data object Loading : Viewed
    class Picture(val image: ImageBitmap) : Viewed
    class Words(val text: String, val truncated: Boolean) : Viewed
    class Failed(val message: String) : Viewed
}

/** A decompression bomb is refused by its declared size, before any pixel is decoded. */
private const val MAX_PIXELS = 100_000_000L

/**
 * An image or a text file shown inside the app. Nothing is written to disk: a
 * picture is fetched whole and checked against its hash, a text file is read
 * only as far as its first [DrivePreview.TEXT_LIMIT] bytes, and both are held in
 * memory until the viewer closes.
 */
@Composable
fun DriveViewer(
    session: Session,
    file: DriveFile,
    kind: PreviewKind,
    onSave: () -> Unit,
    onOpenElsewhere: () -> Unit,
    onDismiss: () -> Unit,
) {
    val viewed by produceState<Viewed>(Viewed.Loading, file.id) {
        value = withContext(Dispatchers.IO) { load(session, file, kind) }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // A picture sits on black, as photo viewers do; a text file reads as a page of the app.
        val page = viewed is Viewed.Words
        val ink = if (page) TextPrimary else Color.White
        Box(modifier = Modifier.fillMaxSize().background(if (page) Background else Color.Black)) {
            when (val shown = viewed) {
                Viewed.Loading -> CircularProgressIndicator(
                    color = Color.White.copy(alpha = 0.8f), strokeWidth = 2.dp,
                    modifier = Modifier.align(Alignment.Center).size(28.dp),
                )
                is Viewed.Picture -> ZoomableImage(shown.image, DriveFileNames.forDisplay(file.name))
                is Viewed.Words -> TextPage(shown)
                is Viewed.Failed -> Text(
                    shown.message,
                    color = Color.White.copy(alpha = 0.6f), fontSize = FontSize.Body, textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (page) Background else Color.Black.copy(alpha = 0.55f))
                    .statusBarsPadding(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close", tint = ink)
                    }
                    Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                        Text(
                            DriveFileNames.forDisplay(file.name),
                            color = ink, fontSize = FontSize.Small, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(formatSize(file.size), color = ink.copy(alpha = 0.6f), fontSize = FontSize.Label, maxLines = 1)
                    }
                    IconButton(onClick = onOpenElsewhere) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open with another app", tint = ink.copy(alpha = 0.75f), modifier = Modifier.size(IconSize.Md))
                    }
                    IconButton(onClick = onSave) {
                        Icon(Icons.Default.Download, contentDescription = "Save a copy", tint = ink.copy(alpha = 0.75f), modifier = Modifier.size(IconSize.Md))
                    }
                }
                if (page) HorizontalDivider(thickness = 1.dp, color = SealbookTheme.colors.divider)
            }
        }
    }
}

@Composable
private fun ZoomableImage(image: ImageBitmap, description: String) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Image(
        bitmap = image,
        contentDescription = description,
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 6f)
                    offset = if (scale == 1f) Offset.Zero else offset + pan
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    scale = if (scale > 1f) 1f else 2.5f
                    offset = Offset.Zero
                })
            }
            .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
    )
}

@Composable
private fun TextPage(words: Viewed.Words) {
    Column(modifier = Modifier.fillMaxSize().statusBarsPadding().padding(top = 56.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp)) {
        if (words.truncated) {
            Text(
                "Showing the start of this file. Save a copy to read the rest.",
                color = TextMuted, fontSize = FontSize.Caption,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        SelectionContainer {
            Text(words.text, color = TextPrimary, fontSize = FontSize.Small, lineHeight = 20.sp, fontFamily = FontFamily.Monospace)
        }
    }
}

private suspend fun load(session: Session, file: DriveFile, kind: PreviewKind): Viewed {
    val attachment = file.file ?: return Viewed.Failed("This file has no content.")
    return try {
        val client = AttachmentClient(session)
        when (kind) {
            PreviewKind.IMAGE -> {
                val bytes = ByteArrayOutputStream(attachment.byteSize.toInt()).also { client.downloadFile(attachment, it) }.toByteArray()
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth.toLong() * bounds.outHeight > MAX_PIXELS) {
                    return Viewed.Failed("This picture is too large to show here. Save a copy to see it.")
                }
                PhotoPreview.decodeFull(bytes)?.let { Viewed.Picture(it.asImageBitmap()) }
                    ?: Viewed.Failed("This picture could not be shown on this device. Open it with another app.")
            }
            PreviewKind.TEXT -> {
                val prefix = client.readPrefix(attachment, DrivePreview.TEXT_LIMIT)
                DrivePreview.textOf(prefix.bytes, prefix.truncated)?.let { Viewed.Words(it, prefix.truncated) }
                    ?: Viewed.Failed("This file is not plain text. Open it with another app.")
            }
            PreviewKind.EXTERNAL -> Viewed.Failed("This file cannot be previewed.")
        }
    } catch (t: kotlinx.coroutines.CancellationException) {
        throw t
    } catch (t: Throwable) {
        Viewed.Failed(t.message ?: "The file could not be downloaded.")
    }
}
