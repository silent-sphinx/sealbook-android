package com.sealbook.app

import com.sealbook.app.data.note.Markdown
import com.sealbook.app.data.note.MarkdownEditing
import com.sealbook.app.data.note.NoteSegments
import com.sealbook.app.data.note.NoteSegments.Segment
import com.sealbook.app.data.note.NoteTables
import com.sealbook.app.data.note.NoteTables.Action
import com.sealbook.app.data.note.NoteTyping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteSegmentsTest {

    private val table = "| a | b |\n| --- | :-: |\n| 1 | 2 |"
    private val sidecar = "<!-- sealbook:table bg=1.0:amber h=1:44 -->"
    private val photo = "![cat.jpg](attachment:p1)"

    @Test
    fun aNoteWithoutATableIsOneSegment() {
        assertEquals(listOf(Segment.Text("just | a pipe\n---\ntext")), NoteSegments.split("just | a pipe\n---\ntext"))
        assertEquals(listOf(Segment.Text("")), NoteSegments.split(""))
    }

    @Test
    fun aTableSplitsTheTextAroundItAndJoinsBackExactly() {
        val body = "intro\n\n$table\n\nafter"
        val parts = NoteSegments.split(body)
        assertEquals(listOf(Segment.Text("intro\n"), Segment.Table(table), Segment.Text("\nafter")), parts)
        assertEquals(body, NoteSegments.join(parts))
    }

    @Test
    fun theLayoutCommentTravelsWithItsTable() {
        val body = "$table\n$sidecar\n\nnext"
        val parts = NoteSegments.split(body)
        assertEquals(Segment.Table("$table\n$sidecar"), parts[1])
        assertEquals(body, NoteSegments.join(parts))
    }

    @Test
    fun aTableAtEitherEndGetsAVirtualSegmentToTypeIn() {
        val parts = NoteSegments.split(table)
        assertEquals(listOf(Segment.Text("", true), Segment.Table(table), Segment.Text("", true)), parts)
        assertEquals(table, NoteSegments.join(parts))
    }

    @Test
    fun typingInAVirtualSegmentMakesItRealWithABlankLineBesideTheTable() {
        val parts = NoteSegments.split(table)
        val before = NoteSegments.replaceText(parts, 0, "hi")
        assertEquals("hi\n\n$table", before.body)
        assertEquals("hi\n", before.text)
        assertEquals(0, before.caretShift)

        val after = NoteSegments.replaceText(parts, 2, "hi")
        assertEquals("$table\n\nhi", after.body)
        assertEquals("\nhi", after.text)
        assertEquals(1, after.caretShift)

        assertEquals(table, NoteSegments.replaceText(parts, 0, "").body)
    }

    @Test
    fun textOnABlankLineThatKeptATableOrPhotoApartTakesAnotherForThat() {
        fun typed(body: String, index: Int, text: String) = NoteSegments.replaceText(NoteSegments.split(body), index, text)

        val between = typed("$table\n\n$table", 2, "hi")
        assertEquals("$table\n\nhi\n\n$table", between.body)
        assertEquals("\nhi\n", between.text)
        assertEquals(1, between.caretShift)

        assertEquals("$photo\n\nhi\n\n$photo", typed("$photo\n\n$photo", 2, "hi").body)
        assertEquals("one\n\ntwo\n\n$table", typed("one\n\n\n$table", 0, "one\n\ntwo").body)
        assertEquals("$table\n\na | b", typed("$table\n", 2, "a | b").body)

        assertEquals("# Title\n$table", typed("# Tile\n$table", 0, "# Title").body)
        assertEquals("$table\n\n$table", typed("$table\n\n$table", 2, "").body)
    }

    @Test
    fun theTextAfterATableIsNotParsedAsAnotherRow() {
        val after = NoteSegments.replaceText(NoteSegments.split(table), 2, "a | b").body
        val parts = NoteSegments.split(after)
        assertEquals(3, parts.size)
        assertTrue(parts[1] is Segment.Table)
    }

    @Test
    fun tablesInsideCodeFencesAndQuotesStayText() {
        val fenced = "```\n$table\n```"
        assertEquals(listOf(Segment.Text(fenced)), NoteSegments.split(fenced))
        val quoted = "> | a | b |\n> | --- | --- |"
        assertEquals(listOf(Segment.Text(quoted)), NoteSegments.split(quoted))
    }

    @Test
    fun aPhotoOnItsOwnLineSplitsTheTextAroundItAndJoinsBackExactly() {
        val body = "intro\n\n$photo\n\nafter"
        val parts = NoteSegments.split(body)
        assertEquals(listOf(Segment.Text("intro\n"), Segment.Photo(photo, "p1", "cat.jpg"), Segment.Text("\nafter")), parts)
        assertEquals(body, NoteSegments.join(parts))

        val inside = "above\n  $photo \nbelow"
        assertEquals(Segment.Photo("  $photo ", "p1", "cat.jpg"), NoteSegments.split(inside)[1])
        assertEquals(inside, NoteSegments.join(NoteSegments.split(inside)))
    }

    @Test
    fun aPhotoAtEitherEndGetsAVirtualSegmentToTypeIn() {
        val parts = NoteSegments.split(photo)
        assertEquals(listOf(Segment.Text("", true), Segment.Photo(photo, "p1", "cat.jpg"), Segment.Text("", true)), parts)
        assertEquals(photo, NoteSegments.join(parts))
        assertEquals("$photo\n\nhi", NoteSegments.replaceText(parts, 2, "hi").body)
    }

    @Test
    fun photosAndTablesKeepTheirOrder() {
        val body = "$photo\n![](attachment:p2)\n\n$table\n\n$photo"
        val parts = NoteSegments.split(body)
        assertEquals(
            listOf(
                Segment.Text("", true),
                Segment.Photo(photo, "p1", "cat.jpg"),
                Segment.Photo("![](attachment:p2)", "p2", ""),
                Segment.Text(""),
                Segment.Table(table),
                Segment.Text(""),
                Segment.Photo(photo, "p1", "cat.jpg"),
                Segment.Text("", true),
            ),
            parts,
        )
        assertEquals(body, NoteSegments.join(parts))
        assertEquals(7, NoteSegments.lineOffset(parts, 6))
    }

    @Test
    fun aPhotoAmongTextOrInAListQuoteOrFenceStaysText() {
        for (body in listOf(
            "see $photo here",
            "- $photo",
            "> $photo",
            "> quoted\n$photo",
            "```\n$photo\n```",
            "~~~~\n```\n$photo\n~~~~",
            "```\n$photo",
            "![web](https://example.com/a.png)",
            "![cat.jpg](attachment:)",
        )) {
            assertEquals(listOf(Segment.Text(body)), NoteSegments.split(body))
        }
    }

    @Test
    fun aPhotoAfterAFenceOrQuoteEndsIsDrawn() {
        assertEquals("p1", (NoteSegments.split("```\ncode\n```\n$photo")[1] as Segment.Photo).id)
        assertEquals("p1", (NoteSegments.split("> quoted\n\n$photo")[1] as Segment.Photo).id)
    }

    @Test
    fun removingAPhotoLeavesTheTextEitherSide() {
        val parts = NoteSegments.split("above\n$photo\nbelow")
        assertEquals("above\nbelow", NoteSegments.remove(parts, 1))
    }

    /** Where the editor puts the cursor once the table is there. */
    @Test
    fun aNewTableComesRightAfterTheTextItIsPutIn() {
        val empty = NoteTables.TEMPLATE
        for (body in listOf("", "one\n\ntwo\n\n", "$empty\n\none\n\n$empty", "$photo\n\n$photo", "one\n\n$photo\n\n- a\n- b")) {
            val segments = NoteSegments.split(body)
            segments.forEachIndexed { index, segment ->
                if (segment !is Segment.Text) return@forEachIndexed
                val place = if (segment.virtual) NoteTyping.Place() else NoteTyping.Place(index > 0, index < segments.lastIndex)
                for (offset in 0..segment.text.length) {
                    val cursor = MarkdownEditing.Edit(segment.text, offset, offset).let { NoteTyping.settle(it, it, place) }
                    val put = NoteSegments.replaceText(segments, index, MarkdownEditing.table(cursor).text)
                    assertEquals("$offset of $index in $body", empty, NoteSegments.split(put.body)[index + 1].text)
                }
            }
        }
    }

    @Test
    fun lineOffsetsAddressTheBody() {
        val parts = NoteSegments.split("intro\n\n$table\n\nafter\nmore")
        assertEquals(0, NoteSegments.lineOffset(parts, 0))
        assertEquals(2, NoteSegments.lineOffset(parts, 1))
        assertEquals(5, NoteSegments.lineOffset(parts, 2))
    }

    @Test
    fun editingACellRewritesOnlyItsRow() {
        val source = "| a | b |\n| --- | :-: |\n| 1 |  2  |\n| x | y |"
        val out = NoteTables.setCell(source, 1, 0, "one | two")
        assertEquals("| a | b |\n| --- | :-: |\n| one \\| two | 2 |\n| x | y |", out)
        assertEquals("one | two", NoteTables.read(out)!!.rows[0][0].raw)
        assertEquals(source, NoteTables.setCell(source, 1, 1, "2 "))
        assertEquals("| A | b |\n${source.lines()[1]}\n${source.lines()[2]}\n${source.lines()[3]}", NoteTables.setCell(source, 0, 0, "A"))
    }

    @Test
    fun aSpanningCellKeepsItsDoubledPipe() {
        val source = "| a | b | c |\n| --- | --- | --- |\n| wide || z |"
        val out = NoteTables.setCell(source, 1, 0, "wider")
        assertEquals("| a | b | c |\n| --- | --- | --- |\n| wider || z |", out)
    }

    @Test
    fun rowsAndColumnsAreAddedAtTheEndAndTheLayoutCommentIsKept() {
        val source = "$table\n$sidecar"
        val row = NoteTables.addRow(source)
        assertEquals("$table\n|  |  |\n$sidecar", row)

        val column = NoteTables.addColumn(source)
        assertEquals("| a | b |  |\n| --- | :---: | --- |\n| 1 | 2 |  |\n$sidecar", column)
        assertEquals(3, NoteTables.read(column)!!.columns)
    }

    @Test
    fun removingTheLastRowOrColumnDropsItsLayoutEntries() {
        val source = "| a | b |\n| --- | --- |\n| 1 | 2 |\n| 3 | 4 |\n<!-- sealbook:table h=1:40,2:50 bg=1.0:red,2.1:blue -->"
        val noRow = NoteTables.removeRow(source)
        assertEquals("| a | b |\n| --- | --- |\n| 1 | 2 |\n<!-- sealbook:table h=1:40 bg=1.0:red -->", noRow)
        assertEquals("| a | b |\n| --- | --- |\n| 1 | 2 |", NoteTables.removeRow("| a | b |\n| --- | --- |\n| 1 | 2 |"))

        val noColumn = NoteTables.removeColumn(source)
        assertEquals("| a |\n| --- |\n| 1 |\n| 3 |\n<!-- sealbook:table h=1:40,2:50 bg=1.0:red -->", noColumn)
        assertEquals(noColumn, NoteTables.removeColumn(noColumn))
    }

    @Test
    fun anEditedTableStillParsesAsOneTable() {
        var source = NoteTables.TEMPLATE
        source = NoteTables.addColumn(NoteTables.addRow(source))
        source = NoteTables.setCell(source, 0, 2, "Third")
        val parsed = Markdown.parse(source)
        assertEquals(1, parsed.size)
        assertEquals(3, (parsed[0] as Markdown.Block.Table).header.size)
    }

    @Test
    fun rowsAndColumnsInsertAtAPositionAndShiftTheLayout() {
        val source = "| a | b |\n| --- | --- |\n| 1 | 2 |\n| 3 | 4 |\n<!-- sealbook:table h=2:50 bg=2.1:blue -->"
        assertEquals(
            "| a | b |\n| --- | --- |\n| 1 | 2 |\n|  |  |\n| 3 | 4 |\n<!-- sealbook:table h=3:50 bg=3.1:blue -->",
            NoteTables.addRow(source, 2),
        )
        assertEquals(
            "| a |  | b |\n| --- | --- | --- |\n| 1 |  | 2 |\n| 3 |  | 4 |\n<!-- sealbook:table h=2:50 bg=2.2:blue -->",
            NoteTables.addColumn(source, 1),
        )
        assertEquals(
            "|  | a | b |\n| --- | --- | --- |\n|  | 1 | 2 |\n|  | 3 | 4 |\n<!-- sealbook:table h=2:50 bg=2.2:blue -->",
            NoteTables.addColumn(source, 0),
        )
    }

    @Test
    fun aColumnInsertedInsideASpanWidensIt() {
        val source = "| a | b | c |\n| --- | --- | --- |\n| wide || z |"
        assertEquals(
            "| a |  | b | c |\n| --- | --- | --- | --- |\n| wide ||| z |",
            NoteTables.addColumn(source, 1),
        )
    }

    @Test
    fun aChosenRowOrColumnIsRemovedAndTheLayoutFollows() {
        val source = "| a | b |\n| --- | --- |\n| 1 | 2 |\n| 3 | 4 |\n<!-- sealbook:table h=1:40,2:50 bg=1.0:red,2.1:blue -->"
        assertEquals(
            "| a | b |\n| --- | --- |\n| 3 | 4 |\n<!-- sealbook:table h=1:50 bg=1.1:blue -->",
            NoteTables.removeRow(source, 1),
        )
        assertEquals(
            "| b |\n| --- |\n| 2 |\n| 4 |\n<!-- sealbook:table h=1:40,2:50 bg=2.0:blue -->",
            NoteTables.removeColumn(source, 0),
        )
    }

    @Test
    fun fillsAndHeightsAreWrittenToTheLayoutCommentAndCleared() {
        val source = "| a | b |\n| --- | --- |\n| 1 | 2 |"
        val filled = NoteTables.setHeight(NoteTables.setFill(source, 1, 0, "red"), 1, 48)
        assertEquals("$source\n<!-- sealbook:table h=1:48 bg=1.0:red -->", filled)
        val cleared = NoteTables.setHeight(NoteTables.setFill(filled, 1, 0, null), 1, null)
        assertEquals(source, cleared)
    }

    @Test
    fun cellsMergeRightAndDownAndUnmerge() {
        val source = "| a | b | c |\n| --- | --- | --- |\n| 1 | 2 | 3 |\n| 4 | 5 | 6 |"
        val right = NoteTables.mergeRight(source, 1, 0)
        assertEquals("| a | b | c |\n| --- | --- | --- |\n| 1 || 3 |\n| 4 | 5 | 6 |", right)
        assertEquals("| a | b | c |\n| --- | --- | --- |\n| 1 |  | 3 |\n| 4 | 5 | 6 |", NoteTables.unmerge(right, 1, 0))

        val down = NoteTables.mergeDown(source, 1, 2)
        assertEquals(
            "| a | b | c |\n| --- | --- | --- |\n| 1 | 2 | 3 |\n| 4 | 5 |  |\n<!-- sealbook:table rs=1.2:2 -->",
            down,
        )
        assertEquals("| a | b | c |\n| --- | --- | --- |\n| 1 | 2 | 3 |\n| 4 | 5 |  |", NoteTables.unmerge(down, 1, 2))
        assertEquals(true, NoteTables.isMerged(down, 1, 2))
    }

    @Test
    fun aMergedCellGrowsAndShrinksWithTheRowsItReachesOver() {
        val lines = listOf("| a | b |", "| --- | --- |", "| tall | 1 |", "|  | 2 |", "|  | 3 |", "| c | 4 |")
        fun table(vararg rows: String, layout: String) = (rows.toList() + layout).joinToString("\n")
        val source = table(*lines.toTypedArray(), layout = "<!-- sealbook:table bg=1.0:red rs=1.0:3 -->")

        assertEquals(
            "a row added inside it",
            table(lines[0], lines[1], lines[2], "|  |  |", lines[3], lines[4], lines[5], layout = "<!-- sealbook:table bg=1.0:red rs=1.0:4 -->"),
            NoteTables.addRow(source, 2),
        )
        assertEquals(
            "a row added below it",
            table(lines[0], lines[1], lines[2], lines[3], lines[4], "|  |  |", lines[5], layout = "<!-- sealbook:table bg=1.0:red rs=1.0:3 -->"),
            NoteTables.addRow(source, 4),
        )
        assertEquals(
            "a row taken out of it",
            table(lines[0], lines[1], lines[2], lines[4], lines[5], layout = "<!-- sealbook:table bg=1.0:red rs=1.0:2 -->"),
            NoteTables.removeRow(source, 2),
        )
        assertEquals(
            "its first row",
            table(lines[0], lines[1], "| tall | 2 |", lines[4], lines[5], layout = "<!-- sealbook:table bg=1.0:red rs=1.0:2 -->"),
            NoteTables.removeRow(source, 1),
        )
        assertEquals(
            "all but one of its rows",
            table(lines[0], lines[1], "| tall | 3 |", lines[5], layout = "<!-- sealbook:table bg=1.0:red -->"),
            NoteTables.removeRow(NoteTables.removeRow(source, 1), 1),
        )
    }

    @Test
    fun aCellMergedBothWaysCoversAllThatIsUnderIt() {
        val source = "| a | b | c |\n| --- | --- | --- |\n| big || 1 |\n|  |  | 2 |\n<!-- sealbook:table bg=1.0:red rs=1.0:2 -->"
        fun drawn(table: String) = NoteTables.placed(NoteTables.read(table)!!).map { Triple(it.raw, it.rows, it.columns) }
        assertEquals(
            listOf(Triple("a", 0..0, 0..0), Triple("b", 0..0, 1..1), Triple("c", 0..0, 2..2), Triple("big", 1..2, 0..1), Triple("1", 1..1, 2..2), Triple("2", 2..2, 2..2)),
            drawn(source),
        )
        assertEquals(
            "| a | b | c |\n| --- | --- | --- |\n| big || 2 |\n<!-- sealbook:table bg=1.0:red -->",
            NoteTables.removeRow(source, 1),
        )
        assertEquals(
            "| b | c |\n| --- | --- |\n| big | 1 |\n|  | 2 |\n<!-- sealbook:table bg=1.0:red rs=1.0:2 -->",
            NoteTables.removeColumn(source, 0),
        )
    }

    @Test
    fun aColumnIsAlignedWithoutTouchingItsRows() {
        val source = "| a | b |\n|---|:-:|\n| 1 | 2 |"
        assertEquals("| a | b |\n| ---: | :---: |\n| 1 | 2 |", NoteTables.setAlign(source, 0..0, Markdown.Align.RIGHT))
        assertEquals("| a | b |\n| --- | --- |\n| 1 | 2 |", NoteTables.setAlign(source, 1..1, null))
        assertEquals("nothing to change", source, NoteTables.setAlign(source, 1..1, Markdown.Align.CENTER))
        assertEquals(
            "a header over two columns has one alignment",
            "| ab ||\n| :--- | :--- |\n| 1 | 2 |",
            NoteTables.setAlign("| ab ||\n| --- | --- |\n| 1 | 2 |", 1..1, Markdown.Align.LEFT),
        )
    }

    @Test
    fun theCursorStaysWithItsCellThroughEachTableAction() {
        val source = "| a | b |\n| --- | --- |\n| 1 | 2 |\n| 3 | 4 |"
        fun act(row: Int, index: Int, action: NoteTables.Action, table: String = source): Pair<String, String> {
            val (changed, cell) = NoteTables.act(table, NoteTables.stateAt(table, row, index)!!, action)
            return changed to "${cell.row}.${cell.index} ${cell.raw}".trim()
        }
        assertEquals("| a | b |\n| --- | --- |\n| 1 | 2 |\n|  |  |\n| 3 | 4 |" to "3.1 4", act(2, 1, Action.InsertRowAbove))
        assertEquals("| a | b |\n| --- | --- |\n| 1 | 2 |\n|  |  |\n| 3 | 4 |" to "1.0 1", act(1, 0, Action.InsertRowBelow))
        assertEquals("| a |  | b |\n| --- | --- | --- |\n| 1 |  | 2 |\n| 3 |  | 4 |" to "1.2 2", act(1, 1, Action.InsertColumnLeft))
        assertEquals("| a |  | b |\n| --- | --- | --- |\n| 1 |  | 2 |\n| 3 |  | 4 |" to "1.0 1", act(1, 0, Action.InsertColumnRight))
        assertEquals("| a | b |\n| --- | --- |\n| 1 | 2 |" to "1.1 2", act(2, 1, Action.DeleteRow))
        assertEquals("| a |\n| --- |\n| 1 |\n| 3 |" to "2.0 3", act(2, 1, Action.DeleteColumn))
        assertEquals("| a | b |\n| --- | --- |\n| 1 ||\n| 3 | 4 |" to "1.0 1", act(1, 0, Action.MergeRight))

        val merged = "| a | b |\n| --- | --- |\n| 1 | 2 |\n|  | 4 |\n| 5 | 6 |\n<!-- sealbook:table rs=1.0:2 -->"
        assertEquals("both its rows", "| a | b |\n| --- | --- |\n| 5 | 6 |" to "1.0 5", act(1, 0, Action.DeleteRow, merged))
        val tall = act(1, 0, Action.SetHeight(48), merged).first
        val split = "| a | b |\n| --- | --- |\n| 1 | 2 |\n|  | 4 |\n| 5 | 6 |\n<!-- sealbook:table h=1:48,2:48 -->"
        assertEquals(split to "1.0 1", act(1, 0, Action.Split, tall))
    }

    @Test
    fun whatATableCannotDoIsRefused() {
        fun refused(table: String, row: Int, index: Int) = NoteTables.stateAt(table, row, index)!!.refused
        val source = "| a | b |\n| --- | --- |\n| 1 | 2 |"
        assertEquals(setOf(Action.InsertRowAbove, Action.DeleteRow, Action.Split), refused(source, 0, 0))
        assertEquals(setOf(Action.DeleteRow, Action.MergeRight, Action.MergeDown, Action.Split), refused(source, 1, 1))
        val wide = NoteTables.mergeRight(source, 1, 0)
        assertEquals(setOf(Action.DeleteRow, Action.DeleteColumn, Action.MergeRight, Action.MergeDown), refused(wide, 1, 0))
        val state = NoteTables.stateAt(source, 0, 1)!!
        assertEquals("a refused one changes nothing", source to state.cell, NoteTables.act(source, state, Action.DeleteRow))
        assertEquals(null, NoteTables.stateAt(source, 5, 0))
    }

    @Test
    fun mergesAreRefusedWhereTheyWouldClash() {
        val source = "| a | b |\n| --- | --- |\n| 1 | 2 |"
        assertEquals(false, NoteTables.canMergeRight(source, 1, 1))
        assertEquals(false, NoteTables.canMergeDown(source, 1, 0))
        val down = NoteTables.mergeDown("$source\n| 3 | 4 |", 1, 0)
        assertEquals(false, NoteTables.canMergeRight(down, 1, 0))
        assertEquals(source, NoteTables.mergeRight(source, 1, 1))
    }
}
