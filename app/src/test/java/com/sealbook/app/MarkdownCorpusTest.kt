package com.sealbook.app

import com.sealbook.app.data.note.Markdown
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class MarkdownCorpusTest {
    private fun plain(value: Any?): Any? = when (value) {
        is JSONObject -> value.keys().asSequence().associateWith { plain(value.get(it)) }
        is JSONArray -> (0 until value.length()).map { plain(value.get(it)) }
        JSONObject.NULL -> null
        else -> value
    }

    private fun inline(node: Markdown.Inline): Map<String, Any?> = when (node) {
        is Markdown.Inline.Text -> mapOf("kind" to "text", "text" to node.text)
        is Markdown.Inline.Strong -> mapOf("kind" to "strong", "children" to node.children.map(::inline))
        is Markdown.Inline.Em -> mapOf("kind" to "em", "children" to node.children.map(::inline))
        is Markdown.Inline.Strike -> mapOf("kind" to "strike", "children" to node.children.map(::inline))
        is Markdown.Inline.Code -> mapOf("kind" to "code", "text" to node.text)
        Markdown.Inline.Break -> mapOf("kind" to "break")
        is Markdown.Inline.Link -> mapOf(
            "kind" to "link", "href" to node.href, "children" to node.children.map(::inline),
        )
        is Markdown.Inline.Image -> mapOf("kind" to "image", "attachmentId" to node.attachmentId, "alt" to node.alt)
    }

    private fun cell(cell: Markdown.TableCell): Map<String, Any?> = mapOf(
        "children" to cell.children.map(::inline), "raw" to cell.raw, "span" to cell.span,
    )

    private fun item(item: Markdown.ListItem): Map<String, Any?> = mapOf(
        "children" to item.children.map(::inline),
        "task" to item.task,
        "checked" to item.checked,
        "line" to null,
        "blocks" to item.blocks.map(::block),
    )

    private fun block(block: Markdown.Block): Map<String, Any?> = when (block) {
        is Markdown.Block.Heading -> mapOf(
            "kind" to "heading", "level" to block.level, "children" to block.children.map(::inline),
        )
        is Markdown.Block.Paragraph -> mapOf("kind" to "paragraph", "children" to block.children.map(::inline))
        is Markdown.Block.Bullets -> mapOf(
            "kind" to "list", "ordered" to block.ordered, "start" to block.start,
            "items" to block.items.map(::item),
        )
        is Markdown.Block.Quote -> mapOf("kind" to "quote", "blocks" to block.blocks.map(::block))
        is Markdown.Block.Code -> mapOf("kind" to "code", "language" to block.language, "text" to block.text)
        is Markdown.Block.Table -> mapOf(
            "kind" to "table",
            "align" to block.align.map { it?.name?.lowercase() },
            "header" to block.header.map(::cell),
            "rows" to block.rows.map { row -> row.map(::cell) },
            "layout" to mapOf(
                "heights" to block.layout.heights.mapKeys { it.key.toString() },
                "fills" to block.layout.fills,
                "rowspans" to block.layout.rowspans,
                "widths" to block.layout.widths.mapKeys { it.key.toString() },
            ),
            "line" to null,
        )
        Markdown.Block.Rule -> mapOf("kind" to "rule")
    }

    @Test
    fun every_case_parses_to_the_recorded_tree() {
        val cases = JSONObject(SharedFixtures.read("notes/markdown.json")).getJSONArray("cases")
        val failures = mutableListOf<String>()
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val input = case.getString("input")
            val want = plain(case.getJSONArray("blocks"))
            val got = Markdown.parse(input).map(::block)
            if (want != got) failures.add("#$i ${input.take(60).replace("\n", "\\n")}")
        }
        assertEquals("cases that differ from the recorded tree", emptyList<String>(), failures)
    }
}
