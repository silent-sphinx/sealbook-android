package com.sealbook.app.ui.notes

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatIndentDecrease
import androidx.compose.material.icons.automirrored.filled.FormatIndentIncrease
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatStrikethrough
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sealbook.app.data.api.AttachmentClient
import com.sealbook.app.data.note.MarkdownEditing
import com.sealbook.app.data.note.NoteMarks
import com.sealbook.app.data.note.NoteTables
import com.sealbook.app.data.note.PhotoPreview
import com.sealbook.app.ui.components.CappedFontScale
import com.sealbook.app.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.sealbook_core.CoreNoteAttachment

/**
 * The formatting row above the keyboard, which holds what suits the cursor: the
 * marks for words that are selected, the table's menus in a cell, and otherwise the
 * line's own style. What the cursor is in already is lit, and switches off again.
 */
@Composable
internal fun NoteBar(
    formats: MarkdownEditing.Formats,
    selecting: Boolean,
    /** The cell the cursor is in, or null outside a table. */
    table: NoteTables.State?,
    uploadingPhoto: Boolean,
    menus: BarMenus,
    onMark: (NoteMarks.Mark) -> Unit,
    onBlock: (NoteBlock) -> Unit,
    /** Restyles the line, or makes it ordinary text when that is its style. */
    onStyle: (NoteBlock) -> Unit,
    onIndent: (deeper: Boolean) -> Unit,
    onTable: (NoteTables.Action) -> Unit,
    onDeleteTable: () -> Unit,
    /** Null while nothing is being typed. */
    onDone: (() -> Unit)?,
) {
    CappedFontScale {
        Row(modifier = Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    selecting -> {
                        MarkButton(Icons.Default.FormatBold, "Bold", NoteMarks.Mark.BOLD, formats, onMark)
                        MarkButton(Icons.Default.FormatItalic, "Italic", NoteMarks.Mark.ITALIC, formats, onMark)
                        MarkButton(Icons.Default.FormatStrikethrough, "Strikethrough", NoteMarks.Mark.STRIKE, formats, onMark)
                        MarkButton(Icons.Default.Code, "Inline code", NoteMarks.Mark.CODE, formats, onMark)
                        ToolSwitch(Icons.Default.Link, "Link", formats.link) { onBlock(NoteBlock.LINK) }
                        if (formats.inList) IndentButtons(onIndent)
                    }
                    table != null -> TableTools(table, menus, onTable, onDeleteTable)
                    else -> {
                        // As wide whatever it holds, so that the buttons after it never move.
                        Row(modifier = Modifier.width(96.dp)) {
                            when {
                                formats.inList -> IndentButtons(onIndent)
                                formats.link -> {
                                    StyleMenu(formats, menus, onStyle, compact = true)
                                    ToolSwitch(Icons.Default.Link, "Link", lit = true) { onBlock(NoteBlock.LINK) }
                                }
                                else -> StyleMenu(formats, menus, onStyle, compact = false)
                            }
                        }
                        for (list in listOf(NoteBlock.BULLETS, NoteBlock.NUMBERS, NoteBlock.TASKS)) {
                            ToolSwitch(list.icon!!, list.label, lit = formats.line == list.line) { onBlock(list) }
                        }
                        InsertMenu(uploadingPhoto, menus, onBlock)
                    }
                }
            }
            if (onDone != null) {
                BarButton(
                    onClick = onDone,
                    fill = SealbookTheme.colors.accentSoft,
                    margin = PaddingValues(start = 3.dp, end = 2.dp),
                    padding = PaddingValues(horizontal = 12.dp),
                ) {
                    Text("Done", color = Accent, fontSize = FontSize.Small, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun StyleMenu(
    formats: MarkdownEditing.Formats,
    menus: BarMenus,
    onStyle: (NoteBlock) -> Unit,
    compact: Boolean,
) {
    val lit = formats.line != null
    MenuAnchor(
        own = BarMenu.STYLE,
        menus = menus,
        width = 200.dp,
        button = { toggle ->
            BarButton(
                onClick = toggle,
                fill = litFill(lit, off = SealbookTheme.colors.hover),
                role = Role.DropdownList,
                margin = PaddingValues(horizontal = 4.dp),
                width = if (compact) 40.dp else 84.dp,
            ) {
                val style = NoteBlock.STYLES.firstOrNull { it.line == formats.line }?.label ?: "Heading"
                Text(
                    "Aa",
                    color = if (lit) Accent else TextPrimary,
                    fontSize = FontSize.Body,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clearAndSetSemantics {
                        contentDescription = "Text style"
                        stateDescription = style
                    },
                )
                if (!compact) {
                    Icon(
                        Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = if (lit) Accent else TextMuted,
                        modifier = Modifier.padding(start = 4.dp).size(IconSize.Sm),
                    )
                }
            }
        },
    ) {
        for (style in NoteBlock.STYLES) {
            val current = style.line == formats.line
            MenuRow(
                Modifier.selectable(selected = current, role = Role.RadioButton) {
                    menus.close()
                    onStyle(style)
                },
            ) {
                Text(
                    style.label,
                    color = TextPrimary,
                    fontSize = when (style) {
                        NoteBlock.HEADING1 -> FontSize.Large
                        NoteBlock.HEADING2 -> FontSize.Headline
                        NoteBlock.CODE -> FontSize.Small
                        else -> FontSize.Body
                    },
                    fontWeight = if (style.name.startsWith("HEADING")) FontWeight.SemiBold else FontWeight.Normal,
                    fontFamily = if (style == NoteBlock.CODE) JetBrainsMono else null,
                    modifier = Modifier.weight(1f),
                )
                if (current) Icon(Icons.Default.Check, contentDescription = null, tint = Accent, modifier = Modifier.size(IconSize.Sm))
            }
        }
    }
}

@Composable
private fun InsertMenu(uploadingPhoto: Boolean, menus: BarMenus, onBlock: (NoteBlock) -> Unit) {
    MenuAnchor(
        own = BarMenu.BLOCKS,
        menus = menus,
        width = 280.dp,
        button = { toggle ->
            Box(contentAlignment = Alignment.Center) {
                ToolButton(Icons.Default.Add, "Insert", lit = menus.open == BarMenu.BLOCKS, role = Role.DropdownList, onClick = toggle)
                if (uploadingPhoto) CircularProgressIndicator(color = Accent, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
            }
        },
    ) {
        for (block in NoteBlock.INSERTS) {
            BlockAction(block, enabled = block != NoteBlock.PHOTO || !uploadingPhoto) {
                menus.close()
                onBlock(block)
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
private fun MarkButton(
    icon: ImageVector,
    label: String,
    mark: NoteMarks.Mark,
    formats: MarkdownEditing.Formats,
    onMark: (NoteMarks.Mark) -> Unit,
) = ToolSwitch(icon, label, lit = mark in formats.marks) { onMark(mark) }

/** A [ToolButton] whose [lit] is what it switches, which TalkBack then says. */
@Composable
private fun ToolSwitch(icon: ImageVector, label: String, lit: Boolean, onClick: () -> Unit) =
    ToolButton(icon, label, lit, Role.Checkbox, onClick)

@Composable
internal fun ToolButton(icon: ImageVector, label: String, lit: Boolean = false, role: Role = Role.Button, onClick: () -> Unit) {
    BarButton(
        onClick = onClick,
        fill = litFill(lit),
        checked = lit.takeIf { role == Role.Checkbox },
        role = role,
        margin = PaddingValues(horizontal = 6.dp),
        width = BAR_BUTTON,
    ) {
        Icon(icon, contentDescription = label, tint = if (lit) Accent else TextMuted, modifier = Modifier.size(IconSize.Md))
    }
}

/** How high the bar's buttons are drawn, in the full touch target each takes up. */
private val BAR_BUTTON = 36.dp

@Composable
internal fun BarButton(
    onClick: () -> Unit,
    fill: Color,
    margin: PaddingValues,
    padding: PaddingValues = PaddingValues(),
    width: Dp = Dp.Unspecified,
    role: Role = Role.Button,
    /** Whether it is switched on, or null for one that is no switch. */
    checked: Boolean? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val presses = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .height(Control.TouchTarget)
            .then(
                if (checked == null) {
                    Modifier.clickable(presses, indication = null, role = role, onClick = onClick)
                } else {
                    Modifier.toggleable(checked, presses, indication = null, role = role) { onClick() }
                },
            )
            .padding(margin),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .height(BAR_BUTTON)
                .clip(Radius.Md)
                .background(fill)
                .indication(presses, ripple())
                .width(width)
                .padding(padding),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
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
