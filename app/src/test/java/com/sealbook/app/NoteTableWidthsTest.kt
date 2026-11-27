package com.sealbook.app

import com.sealbook.app.data.note.NoteTables
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.roundToInt

class NoteTableWidthsTest {

    private val table = "| a | b | c |\n| --- | --- | --- |\n| 1 | 2 | 3 |\n"
    private val sized = table + "<!-- sealbook:table w=0:600,1:300,2:100 -->"

    private fun comment(source: String) = source.substringAfterLast("\n")

    private fun fit(shares: Map<Int, Int>, columns: Int, available: Float) =
        NoteTables.fitColumns(shares, columns, available).map { it.roundToInt() }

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
        assertEquals(List(6) { 55 }, fit(emptyMap(), 6, 330f))
        assertEquals(List(10) { 48 }, fit(mapOf(0 to 500), 10, 330f))
    }
}
