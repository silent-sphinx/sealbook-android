package com.sealbook.app.ui.notes

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.HorizontalRule
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.ui.graphics.vector.ImageVector
import com.sealbook.app.data.note.MarkdownEditing
import com.sealbook.app.data.note.MarkdownEditing.LinePrefix
import com.sealbook.app.data.note.MarkdownHighlight.Kind

/**
 * What a line can become or have put in after it, worded as in desktop's block
 * menu. [line] is the style it gives a line, for those that are one, and one
 * without an [icon] shows its [glyph].
 */
internal enum class NoteBlock(
    val label: String,
    val hint: String,
    val icon: ImageVector? = null,
    val glyph: String = "",
    val line: Kind? = null,
) {
    TEXT("Text", "Plain paragraph", Icons.AutoMirrored.Filled.Notes),
    HEADING1("Heading 1", "Level 1 section title", glyph = "H1", line = Kind.HEADING1),
    HEADING2("Heading 2", "Level 2 section title", glyph = "H2", line = Kind.HEADING2),
    HEADING3("Heading 3", "Level 3 section title", glyph = "H3", line = Kind.HEADING3),
    BULLETS("Bulleted list", "An unordered list", Icons.AutoMirrored.Filled.FormatListBulleted, line = Kind.BULLET),
    NUMBERS("Numbered list", "A list that counts", Icons.Default.FormatListNumbered, line = Kind.ORDERED),
    TASKS("Task list", "Checkboxes you can tick", Icons.Default.Checklist, line = Kind.TASK_LEAD),
    QUOTE("Quote", "Set text apart", Icons.Default.FormatQuote, line = Kind.QUOTE),
    CODE("Code block", "Monospaced text", Icons.Default.DataObject, line = Kind.CODE_BLOCK),
    TABLE("Table", "Two columns to start", Icons.Default.TableChart),
    DIVIDER("Divider", "A horizontal rule", Icons.Default.HorizontalRule),
    LINK("Link", "To a web address or another note", Icons.Default.Link),
    PHOTO("Photo", "Attach an image", Icons.Default.AddPhotoAlternate),
    ;

    /** The edit this block makes at the cursor; links and photos are picked instead. */
    fun apply(edit: MarkdownEditing.Edit): MarkdownEditing.Edit = when (this) {
        TEXT, LINK, PHOTO -> edit
        HEADING1 -> MarkdownEditing.setHeading(edit, 1)
        HEADING2 -> MarkdownEditing.setHeading(edit, 2)
        HEADING3 -> MarkdownEditing.setHeading(edit, 3)
        BULLETS -> MarkdownEditing.linePrefix(edit, LinePrefix.BULLET)
        NUMBERS -> MarkdownEditing.linePrefix(edit, LinePrefix.NUMBERED)
        TASKS -> MarkdownEditing.linePrefix(edit, LinePrefix.TASK)
        QUOTE -> MarkdownEditing.linePrefix(edit, LinePrefix.QUOTE)
        CODE -> MarkdownEditing.codeBlock(edit)
        TABLE -> MarkdownEditing.table(edit)
        DIVIDER -> MarkdownEditing.rule(edit)
    }

    companion object {
        /** What the Aa menu turns a line into. */
        val STYLES = listOf(TEXT, HEADING1, HEADING2, HEADING3, QUOTE, CODE)

        /** What the + menu holds: the blocks with no button of their own on the bar. */
        val INSERTS = listOf(QUOTE, CODE, TABLE, DIVIDER, LINK, PHOTO)

        /** Those the text typed after a `/` leaves. */
        fun matching(query: String) = entries.filter { it.label.contains(query.trim(), ignoreCase = true) }
    }
}
