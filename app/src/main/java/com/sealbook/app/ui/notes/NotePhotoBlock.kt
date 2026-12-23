package com.sealbook.app.ui.notes

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.note.PhotoPreview
import com.sealbook.app.ui.components.SealbookMenuItem
import com.sealbook.app.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.sealbook_core.CoreNoteAttachment
import kotlin.math.max
import kotlin.math.roundToInt

/** Larger than this and a photo keeps its preview until it is opened, as reading it takes several times its size in memory. */
private const val MAX_INLINE_BYTES = 16uL * 1024uL * 1024uL

/** Long enough that a photo flung past is not downloaded. */
private const val SETTLED_MS = 150L

private const val MIN_WIDTH = 48f

private enum class PhotoSize(val label: String, val width: UInt?) {
    SMALL("Small", 160u),
    MEDIUM("Medium", 320u),
    ORIGINAL("Original size", null),
}

/**
 * A photo in the note, at the width saved with it.
 *
 * The preview sealed inside the note shows at once and stays if the photo cannot
 * be had. The photo itself is read only while this is on screen, as the note's
 * column lays out every block it has.
 *
 * [attachment] is null when the note holds no entry for the photo it names.
 */
@Composable
internal fun NotePhotoBlock(
    alt: String,
    attachment: CoreNoteAttachment?,
    palette: MarkdownPalette,
    load: suspend (CoreNoteAttachment) -> ByteArray,
    onOpen: (CoreNoteAttachment) -> Unit,
    onResize: (UInt?) -> Unit,
    onRemove: () -> Unit,
    readOnly: Boolean = false,
) {
    val density = LocalDensity.current
    var onScreen by remember { mutableStateOf(false) }
    val tooLarge = attachment != null && attachment.byteSize > MAX_INLINE_BYTES
    val preview by produceState<Bitmap?>(null, attachment?.thumbnail) {
        value = withContext(Dispatchers.Default) { PhotoPreview.decodeDataUrl(attachment?.thumbnail) }
    }
    var full by remember(attachment?.id) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(attachment?.id) { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .onVisibilityChanged(minDurationMs = SETTLED_MS, minFractionVisible = 0.01f) { onScreen = it },
    ) {
        val shown = full ?: preview
        val pixelWidth = attachment?.width?.toFloat() ?: shown?.width?.toFloat()
        val pixelHeight = attachment?.height?.toFloat() ?: shown?.height?.toFloat()
        val ratio = if (pixelWidth != null && pixelHeight != null && pixelWidth > 0 && pixelHeight > 0) {
            pixelWidth / pixelHeight
        } else {
            null
        }
        val width = (attachment?.displayWidth?.toFloat() ?: pixelWidth ?: maxWidth.value)
            .coerceAtMost(maxWidth.value)
            .coerceAtLeast(MIN_WIDTH)
            .dp
        val edge = with(density) { max(width.toPx(), if (ratio == null) 0f else width.toPx() / ratio) }.roundToInt()

        LaunchedEffect(attachment?.id, onScreen, edge) {
            if (attachment == null || tooLarge) return@LaunchedEffect
            if (!onScreen) {
                full = null
                return@LaunchedEffect
            }
            try {
                val bytes = load(attachment)
                full = withContext(Dispatchers.Default) { PhotoPreview.decodeFull(bytes, edge.coerceIn(1, 2048)) }
                failed = full == null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // The preview, or the words in its place, say it did not load; opening it gives the reason.
                failed = true
            }
        }

        val open = if (attachment == null) {
            Modifier
        } else {
            Modifier.clickable(onClickLabel = "Open photo") { onOpen(attachment) }
        }
        Box {
            if (shown != null || ratio != null && !failed && !tooLarge) {
                val frame = Modifier.width(width).then(if (ratio != null) Modifier.aspectRatio(ratio) else Modifier)
                Box(modifier = frame.clip(Radius.Md).background(palette.surface).then(open), contentAlignment = Alignment.Center) {
                    if (shown != null) {
                        Image(
                            bitmap = remember(shown) { shown.asImageBitmap() },
                            contentDescription = alt.ifBlank { attachment?.filename ?: "Photo" },
                            contentScale = ContentScale.FillWidth,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Text("Loading photo...", color = TextMuted, fontSize = FontSize.Caption)
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .widthIn(max = 320.dp)
                        .fillMaxWidth()
                        .height(96.dp)
                        .clip(Radius.Md)
                        .border(1.dp, palette.line, Radius.Md)
                        .then(open)
                        .padding(horizontal = 48.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.Default.Image, contentDescription = null, tint = TextMuted, modifier = Modifier.size(IconSize.Md))
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = when {
                            attachment == null || failed -> alt.ifBlank { "Photo unavailable" }
                            tooLarge -> "Tap to open ${alt.ifBlank { "photo" }}"
                            else -> "Loading photo..."
                        },
                        color = TextMuted,
                        fontSize = FontSize.Caption,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!readOnly) PhotoMenu(
                size = attachment?.displayWidth,
                resizable = attachment != null,
                onResize = onResize,
                onRemove = onRemove,
                modifier = Modifier.align(Alignment.TopEnd),
            )
        }
    }
}

@Composable
private fun PhotoMenu(
    size: UInt?,
    resizable: Boolean,
    onResize: (UInt?) -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        IconButton(onClick = { expanded = true }) {
            Box(
                modifier = Modifier.size(28.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.MoreVert, contentDescription = "Photo options", tint = Color.White, modifier = Modifier.size(IconSize.Sm))
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, containerColor = Elevated) {
            if (resizable) {
                PhotoSize.entries.forEach { choice ->
                    SealbookMenuItem(choice.label, checked = choice.width == size) {
                        expanded = false
                        onResize(choice.width)
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = SealbookTheme.colors.divider)
            }
            SealbookMenuItem("Remove photo", icon = Icons.Default.Delete) {
                expanded = false
                onRemove()
            }
        }
    }
}
