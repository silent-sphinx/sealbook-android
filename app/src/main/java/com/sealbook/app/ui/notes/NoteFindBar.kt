package com.sealbook.app.ui.notes

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.sealbook.app.ui.components.SearchField
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.Faint
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.Space
import com.sealbook.app.ui.theme.TextMuted
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

/** The matches in one run of text or one cell. [jump] changes each time [current] should be scrolled to. */
internal data class FoundHere(
    val ranges: List<IntRange> = emptyList(),
    val current: IntRange? = null,
    val jump: Int = 0,
)

/** Finds text in the open note. [current] counts from 0. */
@Composable
internal fun NoteFindBar(
    query: String,
    current: Int,
    count: Int,
    onQueryChange: (String) -> Unit,
    onStep: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = Space.Lg, end = 4.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SearchField(
            query = query,
            onQueryChange = onQueryChange,
            placeholder = "Find in note",
            modifier = Modifier.weight(1f).focusRequester(focus),
            onSearch = { onStep(1) },
        )
        if (query.isNotEmpty()) {
            Text(
                text = if (count == 0) "No matches" else "${current + 1} of $count",
                color = TextMuted,
                fontSize = FontSize.Caption,
                maxLines = 1,
                modifier = Modifier.padding(start = Space.Sm).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        val tint = if (count > 0) TextMuted else Faint
        IconButton(onClick = { onStep(-1) }, enabled = count > 0) {
            Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Previous match", tint = tint)
        }
        IconButton(onClick = { onStep(1) }, enabled = count > 0) {
            Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Next match", tint = tint)
        }
        IconButton(onClick = onClose) {
            Icon(Icons.Default.Close, contentDescription = "Close find", tint = TextMuted)
        }
    }
}

/** Replaces what the find bar above it found. [status] says how the last replacement went. */
@Composable
internal fun NoteReplaceBar(
    replacement: String,
    enabled: Boolean,
    status: String?,
    onReplacementChange: (String) -> Unit,
    onReplace: () -> Unit,
    onReplaceAll: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(start = Space.Lg, end = 4.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SearchField(
                query = replacement,
                onQueryChange = onReplacementChange,
                placeholder = "Replace with",
                modifier = Modifier.weight(1f),
                icon = Icons.Default.FindReplace,
                clearLabel = "Clear replacement",
            )
            val color = if (enabled) Accent else Faint
            TextButton(onClick = onReplace, enabled = enabled) { Text("Replace", color = color, fontSize = FontSize.Small) }
            TextButton(onClick = onReplaceAll, enabled = enabled) { Text("All", color = color, fontSize = FontSize.Small) }
        }
        status?.let {
            Text(
                text = it,
                color = TextMuted,
                fontSize = FontSize.Caption,
                modifier = Modifier.padding(top = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/** Scrolls to the current match, unless the text is being typed in, where the cursor leads. */
@Composable
internal fun RevealMatch(
    found: FoundHere,
    focused: Boolean,
    layout: () -> TextLayoutResult?,
    visibility: BringIntoViewRequester,
) {
    LaunchedEffect(found.jump, found.current != null) {
        val match = found.current ?: return@LaunchedEffect
        if (focused) return@LaunchedEffect
        val result = snapshotFlow(layout).filterNotNull().first()
        if (match.last >= result.layoutInput.text.length) return@LaunchedEffect
        val first = result.getBoundingBox(match.first)
        val last = result.getBoundingBox(match.last)
        visibility.bringIntoView(
            Rect(first.left, first.top - first.height, maxOf(first.right, last.right), last.bottom + last.height),
        )
    }
}
