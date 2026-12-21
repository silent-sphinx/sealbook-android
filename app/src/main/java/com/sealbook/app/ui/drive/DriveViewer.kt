package com.sealbook.app.ui.drive

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

private sealed interface Viewed {
    /** [arrived] is how much of the file is here, or null when it comes in one piece. */
    class Loading(val arrived: Float? = null) : Viewed
    class Picture(val image: ImageBitmap) : Viewed
    class Words(val text: String, val truncated: Boolean) : Viewed
    class Failed(val message: String) : Viewed
}

/** A decompression bomb is refused by its declared size, before any pixel is decoded. */
private const val MAX_PIXELS = 100_000_000L

/** How long a file swiped to rests before it is fetched, so that one swiped past is not. */
private const val STEP_REST_MS = 150L

/**
 * Images and text files shown inside the app, with a swipe between them. Nothing
 * decrypted is written to disk: a picture is fetched whole and checked against
 * its hash, a text file is read only as far as its first [DrivePreview.TEXT_LIMIT]
 * bytes, and both are held in memory only while they are on screen.
 */
@Composable
fun DriveViewer(
    session: Session,
    files: List<DriveFile>,
    first: DriveFile,
    onSave: (DriveFile) -> Unit,
    onOpenElsewhere: (DriveFile) -> Unit,
    onDismiss: () -> Unit,
) {
    val start = files.indexOfFirst { it.id == first.id }.coerceAtLeast(0)
    val pager = rememberPagerState(initialPage = start) { files.size }
    val shown = remember { mutableStateMapOf<String, Viewed>() }
    var zoomed by remember { mutableStateOf(false) }
    val file = files[pager.currentPage]

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // A picture sits on black, as photo viewers do; a text file reads as a page of the app.
        val page = shown[file.id] is Viewed.Words
        val ink = if (page) TextPrimary else Color.White
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(state = pager, userScrollEnabled = !zoomed, key = { files[it].id }) { index ->
                ViewerPage(
                    session = session,
                    file = files[index],
                    settled = pager.settledPage == index,
                    viewed = shown[files[index].id] ?: Viewed.Loading(),
                    rest = if (index == start) 0 else STEP_REST_MS,
                    onViewed = { viewed -> if (viewed == null) shown.remove(files[index].id) else shown[files[index].id] = viewed },
                    onZoomed = { zoomed = it },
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
                        val place = if (files.size > 1) " · ${pager.currentPage + 1} of ${files.size}" else ""
                        Text(formatSize(file.size) + place, color = ink.copy(alpha = 0.6f), fontSize = FontSize.Label, maxLines = 1)
                    }
                    IconButton(onClick = { onOpenElsewhere(file) }) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open with another app", tint = ink.copy(alpha = 0.75f), modifier = Modifier.size(IconSize.Md))
                    }
                    IconButton(onClick = { onSave(file) }) {
                        Icon(Icons.Default.Download, contentDescription = "Save a copy", tint = ink.copy(alpha = 0.75f), modifier = Modifier.size(IconSize.Md))
                    }
                }
                if (page) HorizontalDivider(thickness = 1.dp, color = SealbookTheme.colors.divider)
            }
        }
    }
}

/** One file of the viewer. It is fetched once the swipe has [settled] on it, and let go once it is off screen. */
@Composable
private fun ViewerPage(
    session: Session,
    file: DriveFile,
    settled: Boolean,
    viewed: Viewed,
    rest: Long,
    onViewed: (Viewed?) -> Unit,
    onZoomed: (Boolean) -> Unit,
) {
    LaunchedEffect(settled) {
        if (!settled || viewed !is Viewed.Loading) return@LaunchedEffect
        delay(rest)
        onViewed(withContext(Dispatchers.IO) { load(session, file) { onViewed(Viewed.Loading(it)) } })
    }
    DisposableEffect(Unit) { onDispose { onViewed(null) } }

    Box(Modifier.fillMaxSize().background(if (viewed is Viewed.Words) Background else Color.Black)) {
        when (viewed) {
            is Viewed.Loading -> Arriving(viewed.arrived, Modifier.align(Alignment.Center))
            is Viewed.Picture -> ZoomableImage(viewed.image, DriveFileNames.forDisplay(file.name), onZoomed)
            is Viewed.Words -> TextPage(viewed)
            is Viewed.Failed -> Text(
                viewed.message,
                color = Color.White.copy(alpha = 0.6f), fontSize = FontSize.Body, textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
            )
        }
    }
}

@Composable
private fun Arriving(arrived: Float?, modifier: Modifier) {
    val ink = Color.White.copy(alpha = 0.8f)
    if (arrived == null) {
        CircularProgressIndicator(color = ink, strokeWidth = 2.dp, modifier = modifier.size(28.dp))
        return
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(
            progress = { arrived }, color = ink, trackColor = Color.White.copy(alpha = 0.2f), strokeWidth = 2.dp,
            modifier = Modifier.size(28.dp),
        )
        Text("${(arrived * 100).toInt()}%", color = ink, fontSize = FontSize.Caption, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun ZoomableImage(image: ImageBitmap, description: String, onZoomed: (Boolean) -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val zoomed = scale > 1f
    LaunchedEffect(zoomed) { onZoomed(zoomed) }
    Image(
        bitmap = image,
        contentDescription = description,
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var moved = Offset.Zero
                    do {
                        val event = awaitPointerEvent()
                        val pan = event.calculatePan()
                        moved += pan
                        val pinching = event.changes.count { it.pressed } > 1
                        // One finger on a picture that is not zoomed in belongs to the swipe, and a still one to a double tap.
                        if (pinching || (scale > 1f && moved.getDistance() > viewConfiguration.touchSlop)) {
                            scale = (scale * event.calculateZoom()).coerceIn(1f, 6f)
                            offset = if (scale == 1f) Offset.Zero else offset + pan
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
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

private suspend fun load(session: Session, file: DriveFile, onArrived: (Float) -> Unit): Viewed {
    val attachment = file.file ?: return Viewed.Failed("This file has no content.")
    return try {
        val client = AttachmentClient(session)
        when (DrivePreview.kindOf(file.name, file.size)) {
            PreviewKind.IMAGE -> {
                val held = ByteArrayOutputStream(attachment.byteSize.toInt())
                client.downloadFile(attachment, held) { done, total -> if (total > 1) onArrived(done.toFloat() / total) }
                val bytes = held.toByteArray()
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
