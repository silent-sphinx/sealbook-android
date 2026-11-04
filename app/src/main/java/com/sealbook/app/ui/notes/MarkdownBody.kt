package com.sealbook.app.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.note.Markdown
import com.sealbook.app.data.note.PhotoPreview
import uniffi.sealbook_core.CoreNoteAttachment
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.sealbook.app.ui.theme.*

/**
 * A note body, rendered.
 *
 * The markdown is parsed to a tree and drawn as composables rather than being
 * turned into HTML: nothing in a note body is ever handed to a renderer that
 * could execute it, and a link is only ever a link because [Markdown.safeHref]
 * accepted its scheme.
 */
@Composable
fun MarkdownBody(
    source: String,
    modifier: Modifier = Modifier,
    attachments: List<CoreNoteAttachment> = emptyList(),
    onToggleTask: ((Int) -> Unit)? = null,
    onOpenPhoto: ((CoreNoteAttachment) -> Unit)? = null,
) {
    val blocks = remember(source) { Markdown.parse(source) }
    val actions = remember(attachments, onToggleTask, onOpenPhoto) {
        BodyActions(attachments.associateBy { it.id }, onToggleTask, onOpenPhoto)
    }
    CompositionLocalProvider(LocalBodyActions provides actions) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            blocks.forEach { MarkdownBlock(it) }
        }
    }
}

private class BodyActions(
    val attachments: Map<String, CoreNoteAttachment>,
    val onToggleTask: ((Int) -> Unit)?,
    val onOpenPhoto: ((CoreNoteAttachment) -> Unit)?,
)

private val LocalBodyActions = staticCompositionLocalOf { BodyActions(emptyMap(), null, null) }

@Composable
private fun MarkdownBlock(block: Markdown.Block) {
    when (block) {
        is Markdown.Block.Heading -> Text(
            text = inline(block.children),
            color = TextPrimary,
            fontSize = headingSize(block.level),
            fontWeight = FontWeight.SemiBold,
            lineHeight = headingSize(block.level) * 1.3f,
            modifier = Modifier.padding(top = if (block.level <= 2) 6.dp else 2.dp),
        )

        is Markdown.Block.Paragraph -> if (block.children.none { it is Markdown.Inline.Image }) {
            Text(
                text = inline(block.children),
                color = TextPrimary,
                fontSize = 15.sp,
                lineHeight = 23.sp,
            )
        } else {
            PhotoParagraph(block.children)
        }

        is Markdown.Block.Code -> Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(Surface)
                .border(1.dp, Line, RoundedCornerShape(8.dp)),
        ) {
            block.language?.let { language ->
                Text(
                    text = language,
                    color = TextMuted,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(start = 12.dp, top = 8.dp),
                )
            }
            // Scrolled rather than wrapped: a wrapped line of code reads as two
            // statements.
            Box(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                Text(
                    text = block.text,
                    color = TextPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        is Markdown.Block.Quote -> Row(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(AccentDim, RoundedCornerShape(2.dp)),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                block.blocks.forEach { MarkdownBlock(it) }
            }
        }

        is Markdown.Block.Bullets -> Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            block.items.forEachIndexed { index, item ->
                MarkdownListItem(item, block.ordered, block.start + index)
            }
        }

        is Markdown.Block.Table -> MarkdownTable(block)

        Markdown.Block.Rule -> HorizontalDivider(
            thickness = 1.dp,
            color = Line,
            modifier = Modifier.padding(vertical = 4.dp),
        )
    }
}

@Composable
private fun MarkdownListItem(item: Markdown.ListItem, ordered: Boolean, number: Int) {
    Column {
        Row(verticalAlignment = Alignment.Top) {
            val marker = when {
                item.task -> if (item.checked) "☑" else "☐"
                ordered -> "$number."
                else -> "•"
            }
            val toggle = LocalBodyActions.current.onToggleTask?.takeIf { item.task }
            val line = item.line
            Text(
                text = marker,
                color = if (item.task && item.checked) Accent else TextMuted,
                fontSize = 15.sp,
                lineHeight = 23.sp,
                modifier = Modifier
                    .width(if (ordered) 26.dp else if (toggle != null) 24.dp else 18.dp)
                    .then(
                        if (toggle != null && line != null) {
                            Modifier.clickable(onClickLabel = if (item.checked) "Mark not done" else "Mark done") { toggle(line) }
                        } else {
                            Modifier
                        },
                    ),
            )
            Text(
                text = inline(item.children),
                color = TextPrimary,
                fontSize = 15.sp,
                lineHeight = 23.sp,
                textDecoration = if (item.task && item.checked) TextDecoration.LineThrough else null,
                modifier = Modifier.weight(1f),
            )
        }
        if (item.blocks.isNotEmpty()) {
            Column(
                modifier = Modifier.padding(start = 18.dp, top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item.blocks.forEach { MarkdownBlock(it) }
            }
        }
    }
}

/**
 * The named cell fills the sidecar may carry, as tints that read against
 * [Panel]. A fixed palette rather than free colour, which is why the sidecar
 * stores a name: an arbitrary value would be an unchecked string on its way
 * into a draw call.
 */
private fun fillColor(name: String?): Color? = when (name) {
    "grey" -> Color(0xFF2E2E2E)
    "red" -> Color(0x33F7768E)
    "amber" -> Color(0x33E0AF68)
    "green" -> Color(0x339ECE6A)
    "blue" -> Color(0x337AA2F7)
    "purple" -> Color(0x33BB9AF7)
    else -> null
}

/**
 * A pipe table.
 *
 * A rowspan in the sidecar is read but not drawn: the covered position is an
 * ordinary empty cell in the source, so ignoring the span leaves a well-formed
 * grid rather than a hole, which is the same way a reader without the sidecar
 * sees it.
 */
@Composable
private fun MarkdownTable(table: Markdown.Block.Table) {
    val columns = table.align.size
    if (columns == 0) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, Line, RoundedCornerShape(8.dp)),
    ) {
        MarkdownTableRow(
            cells = table.header,
            align = table.align,
            rowIndex = 0,
            layout = table.layout,
            header = true,
        )
        table.rows.forEachIndexed { index, row ->
            HorizontalDivider(thickness = 1.dp, color = Line)
            MarkdownTableRow(
                cells = row,
                align = table.align,
                rowIndex = index + 1,
                layout = table.layout,
                header = false,
            )
        }
    }
}

@Composable
private fun MarkdownTableRow(
    cells: List<Markdown.TableCell>,
    align: List<Markdown.Align?>,
    rowIndex: Int,
    layout: Markdown.TableLayout,
    header: Boolean,
) {
    val height = layout.heights[rowIndex]
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (height != null) Modifier.height(height.dp) else Modifier)
            .background(if (header) Surface else Color.Transparent),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        var column = 0
        cells.forEachIndexed { index, cell ->
            val at = column
            val fill = fillColor(layout.fills["$rowIndex.$at"])
            if (index > 0) {
                Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(Line))
            }
            Text(
                text = inline(cell.children),
                color = if (header) TextPrimary else TextPrimary,
                fontSize = 13.sp,
                fontWeight = if (header) FontWeight.SemiBold else FontWeight.Normal,
                textAlign = when (align.getOrNull(at)) {
                    Markdown.Align.CENTER -> TextAlign.Center
                    Markdown.Align.RIGHT -> TextAlign.End
                    else -> TextAlign.Start
                },
                modifier = Modifier
                    .weight(cell.span.toFloat())
                    .then(if (fill != null) Modifier.background(fill) else Modifier)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            )
            column += cell.span
        }
    }
}

/** A paragraph holding photos: text runs between them stay text, each photo is drawn whole. */
@Composable
private fun PhotoParagraph(children: List<Markdown.Inline>) {
    val actions = LocalBodyActions.current
    val runs = remember(children) {
        val out = mutableListOf<Any>()
        var text = mutableListOf<Markdown.Inline>()
        for (node in children) {
            if (node is Markdown.Inline.Image) {
                if (text.any { it !is Markdown.Inline.Break && !(it is Markdown.Inline.Text && it.text.isBlank()) }) out.add(text)
                text = mutableListOf()
                out += node
            } else {
                text += node
            }
        }
        if (text.any { it !is Markdown.Inline.Break && !(it is Markdown.Inline.Text && it.text.isBlank()) }) out.add(text)
        out
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        runs.forEach { run ->
            if (run is Markdown.Inline.Image) {
                NotePhoto(run, actions.attachments[run.attachmentId], actions.onOpenPhoto)
            } else {
                @Suppress("UNCHECKED_CAST")
                Text(text = inline(run as List<Markdown.Inline>), color = TextPrimary, fontSize = 15.sp, lineHeight = 23.sp)
            }
        }
    }
}

/**
 * A note photo, drawn from the preview the note carries; the full photo is
 * fetched only when tapped. An id the note does not list shows its alt text.
 */
@Composable
private fun NotePhoto(
    image: Markdown.Inline.Image,
    attachment: CoreNoteAttachment?,
    onOpen: ((CoreNoteAttachment) -> Unit)?,
) {
    val bitmap = remember(attachment?.id, attachment?.thumbnail) {
        PhotoPreview.decodeDataUrl(attachment?.thumbnail)?.asImageBitmap()
    }
    val shape = RoundedCornerShape(8.dp)
    val label = image.alt.ifBlank { attachment?.filename ?: "Photo" }
    val width = attachment?.width?.toFloat()
    val height = attachment?.height?.toFloat()
    val ratio = if (width != null && height != null && width > 0f && height > 0f) width / height
        else bitmap?.let { it.width.toFloat() / it.height } ?: (4f / 3f)
    Box(
        modifier = Modifier
            .then(attachment?.displayWidth?.let { Modifier.widthIn(max = it.toInt().dp) } ?: Modifier)
            .fillMaxWidth()
            .aspectRatio(ratio)
            .clip(shape)
            .background(Surface)
            .border(1.dp, Line, shape)
            .then(if (attachment != null && onOpen != null) Modifier.clickable { onOpen(attachment) } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(bitmap = bitmap, contentDescription = label, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text(
                text = if (attachment == null) "Photo not found: $label" else "$label, tap to load",
                color = TextMuted,
                fontSize = 12.sp,
                modifier = Modifier.padding(12.dp),
            )
        }
    }
}

private fun headingSize(level: Int) = when (level) {
    1 -> 22.sp
    2 -> 19.sp
    3 -> 17.sp
    else -> 15.sp
}

/**
 * An inline tree as one styled string.
 *
 * A link carries a [LinkAnnotation.Url], so tapping it opens the target the
 * parser already vetted rather than anything taken from the text.
 */
@Composable
private fun inline(nodes: List<Markdown.Inline>): AnnotatedString {
    val accent = Accent
    return remember(nodes, accent) {
        buildAnnotatedString { appendInline(nodes, accent) }
    }
}

private fun androidx.compose.ui.text.AnnotatedString.Builder.appendInline(
    nodes: List<Markdown.Inline>,
    accent: Color,
) {
    for (node in nodes) {
        when (node) {
            is Markdown.Inline.Text -> append(node.text)

            is Markdown.Inline.Break -> append('\n')

            is Markdown.Inline.Code -> withStyle(
                SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, background = Surface)
            ) { append(node.text) }

            is Markdown.Inline.Strong -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                appendInline(node.children, accent)
            }

            is Markdown.Inline.Em -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                appendInline(node.children, accent)
            }

            is Markdown.Inline.Strike -> withStyle(
                SpanStyle(textDecoration = TextDecoration.LineThrough)
            ) { appendInline(node.children, accent) }

            is Markdown.Inline.Image -> withStyle(SpanStyle(color = TextMuted)) {
                append(node.alt.ifBlank { "Photo" })
            }

            is Markdown.Inline.Link -> withLink(
                LinkAnnotation.Url(
                    url = node.href,
                    styles = TextLinkStyles(
                        style = SpanStyle(color = accent, textDecoration = TextDecoration.Underline)
                    ),
                )
            ) { appendInline(node.children, accent) }
        }
    }
}
