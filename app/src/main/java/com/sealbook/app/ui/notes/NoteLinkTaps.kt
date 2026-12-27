package com.sealbook.app.ui.notes

import android.content.Intent
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.sealbook.app.data.note.NoteLinks
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.Danger
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.Radius
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary
import com.sealbook.app.ui.theme.Warning

/**
 * Opens a link in the text on a tap. The tap is taken from the field, so the
 * keyboard stays away. One where [editable] says the text is being edited, and
 * a long press anywhere, are left to place the cursor or select.
 */
internal fun Modifier.opensLinks(
    layout: () -> TextLayoutResult?,
    editable: (Int) -> Boolean,
    onOpen: (String) -> Unit,
): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val result = layout() ?: return@awaitEachGesture
        val at = result.characterAt(down.position) ?: return@awaitEachGesture
        if (editable(at)) return@awaitEachGesture
        val href = NoteLinks.hrefAt(result.layoutInput.text.text, at) ?: return@awaitEachGesture
        val up = waitForUpOrCancellation(pass = PointerEventPass.Initial) ?: return@awaitEachGesture
        if (up.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis) return@awaitEachGesture
        if ((up.position - down.position).getDistance() > viewConfiguration.touchSlop) return@awaitEachGesture
        up.consume()
        onOpen(href)
    }
}

/** The character drawn at [position], where the offset nearest it may be far away on the line. */
private fun TextLayoutResult.characterAt(position: Offset): Int? {
    val near = getOffsetForPosition(position)
    val text = layoutInput.text.indices
    // Hidden syntax has no width, so any amount of it can lie between the nearest offset and the character.
    fun drawn(offset: Int) = getBoundingBox(offset).width > 0
    return listOfNotNull((near..text.last).firstOrNull(::drawn), (near - 1 downTo 0).firstOrNull(::drawn))
        .firstOrNull { getBoundingBox(it).contains(position) }
}

/** Asks before a link leaves the app, naming where it really goes. */
@Composable
internal fun OpenLinkDialog(link: NoteLinks.Target.External, onFailed: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val warned = link.warnings.isNotEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = Radius.Lg,
        title = {
            Text(
                when {
                    warned -> "This link may not be what it seems"
                    link.email -> "Write an email?"
                    else -> "Open this link?"
                },
                color = TextPrimary,
                fontSize = FontSize.Title,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(link.host, color = TextPrimary, fontSize = FontSize.Body, fontWeight = FontWeight.SemiBold)
                Text(link.uri, color = TextMuted, fontSize = FontSize.Small, maxLines = 6, overflow = TextOverflow.Ellipsis)
                link.warnings.forEach { Text(it, color = Warning, fontSize = FontSize.Small) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    // No app for it, or one that will not be started from here.
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, link.uri.toUri())) }
                        .onFailure { onFailed() }
                },
            ) {
                Text(if (warned) "Open anyway" else "Open", color = if (warned) Danger else Accent)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) } },
    )
}
