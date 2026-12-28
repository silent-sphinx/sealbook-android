package com.sealbook.app

import com.sealbook.app.data.note.NoteTables
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.roundToInt

class NoteTableWidthsTest {

    private val table = "| a | b | c |\n| --- | --- | --- |\n| 1 | 2 | 3 |\n"
    private val sized = table + "<!-- sealbook:table w=0:600,1:300,2:100 -->"

    private fun comment(source: String) = source.substringAfterLast("\n")

    private fun fit(shares: Map<Int, Int>, columns: Int, available: Float) = fit(shares, List(columns) { 64f }, available)

    private fun fit(shares: Map<Int, Int>, minimums: List<Float>, available: Float) =
        NoteTables.fitColumns(shares, minimums, available).map { it.roundToInt() }

    @Test
    fun aNewColumnLeavesEachWidthWithItsColumn() {
        assertEquals("<!-- sealbook:table w=0:600,2:300,3:100 -->", comment(NoteTables.addColumn(sized, 1)))
        assertEquals("<!-- sealbook:table w=0:600,1:300,2:100 -->", comment(NoteTables.addColumn(sized)))
    }

    @Test
    fun aRemovedColumnTakesItsWidthWithIt() {
        assertEquals("<!-- sealbook:table w=0:600,1:100 -->", comment(NoteTables.removeColumn(sized, 1)))
    }

    @Test
    fun rowAndCellChangesKeepTheWidths() {
        val grown = NoteTables.addRow(sized, 1)
        assertEquals("<!-- sealbook:table w=0:600,1:300,2:100 -->", comment(grown))
        assertEquals("<!-- sealbook:table w=0:600,1:300,2:100 -->", comment(NoteTables.removeRow(grown, 1)))
        assertEquals("<!-- sealbook:table w=0:600,1:300,2:100 -->", comment(NoteTables.setCell(sized, 1, 0, "x")))
        assertEquals(
            "<!-- sealbook:table bg=1.0:red w=0:600,1:300,2:100 -->",
            comment(NoteTables.setFill(sized, 1, 0, "red")),
        )
    }

    @Test
    fun columnsAreSizedByTheirShares() {
        assertEquals(listOf(420, 140, 140), fit(mapOf(0 to 600, 1 to 200, 2 to 200), 3, 700f))
        assertEquals(listOf(300, 100, 200), fit(mapOf(0 to 300, 1 to 100), 3, 600f))
    }

    @Test
    fun narrowColumnsAreHeldAtTheMinimum() {
        assertEquals(listOf(202, 64, 64), fit(mapOf(0 to 900, 1 to 50, 2 to 50), 3, 330f))
        assertEquals(listOf(145, 127, 64, 64), fit(mapOf(0 to 500, 1 to 440, 2 to 30, 3 to 30), 4, 400f))
    }

    @Test
    fun aTableWithoutWidthsKeepsEqualColumns() {
        assertEquals(listOf(110, 110, 110), fit(emptyMap(), 3, 330f))
        assertEquals(List(5) { 66 }, fit(emptyMap(), 5, 330f))
    }

    @Test
    fun aColumnWithALongWordTakesTheRoomItNeedsFromTheOthers() {
        assertEquals(listOf(90, 150, 90), fit(emptyMap(), listOf(64f, 150f, 64f), 330f))
        assertEquals("with none to spare", listOf(130, 136, 64), fit(mapOf(0 to 900), listOf(130f, 136f, 64f), 330f))
    }

    @Test
    fun aColumnIsReadableButNeverFillsTheScreen() {
        assertEquals(listOf(64f, 120f, 140f), listOf(20f, 120f, 500f).map { NoteTables.columnWidth(0, it) })
        assertEquals(listOf(64f, 120f, 200f), listOf(20f, 120f, 500f).map { NoteTables.columnWidth(3, it) })
    }

    @Test
    fun aCellIsBroughtOutFromUnderTheFirstColumnAndTheEdge() {
        fun see(from: Int, to: Int, scrolled: Int) = NoteTables.scrollToSee(from, to, scrolled, view = 360, pinned = 100)
        assertEquals("already in view", 50, see(200, 300, 50))
        assertEquals("under the first column", 100, see(200, 300, 150))
        assertEquals("past the edge", 140, see(400, 500, 50))
        assertEquals("wider than the room, from its start", 300, see(400, 700, 50))
        assertEquals("the second column goes back to the start", 0, see(100, 200, 80))
    }
}
