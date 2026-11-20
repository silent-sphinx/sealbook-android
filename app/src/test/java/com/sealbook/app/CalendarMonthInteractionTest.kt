package com.sealbook.app

import androidx.compose.ui.unit.dp
import com.sealbook.app.data.calendar.EventSpans
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.ui.calendar.MonthTap
import com.sealbook.app.ui.calendar.allDayOccurrences
import com.sealbook.app.ui.calendar.dayPreviewEvents
import com.sealbook.app.ui.calendar.monthBubblePlacement
import com.sealbook.app.ui.calendar.monthTapAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CalendarMonthInteractionTest {

    private val utc = ZoneId.of("UTC")
    private val day = LocalDate.of(2026, 11, 20)

    private val allDay = CalendarEvent(id = "review", title = "Project review", start = "2026-11-20")
    private val trip = CalendarEvent(id = "trip", title = "Trip", start = "2026-11-19", end = "2026-11-22")
    private val party = CalendarEvent(
        id = "party",
        title = "Party",
        start = "2026-11-20T20:15:00Z",
        end = "2026-11-20T23:30:00Z",
    )
    private val call = CalendarEvent(
        id = "call",
        title = "Call",
        start = "2026-11-20T09:00:00Z",
        end = "2026-11-20T09:30:00Z",
    )

    private fun spansOf(vararg events: CalendarEvent) =
        events.associate { it.id to EventSpans.of(it, utc)!! }

    @Test
    fun theAllDayStripLeavesTimedEventsToTheTimeline() {
        val spans = spansOf(allDay, trip, party, call)
        val shown = allDayOccurrences(listOf(party, allDay, call, trip), spans)
        assertEquals(listOf("review", "trip"), shown.map { it.id })
    }

    @Test
    fun aFirstTapPreviewsADayThatHasSomethingOnIt() {
        assertEquals(MonthTap.PREVIEW, monthTapAction(day, previewed = null, hasItems = true))
        assertEquals(MonthTap.PREVIEW, monthTapAction(day, previewed = day.minusDays(1), hasItems = true))
    }

    @Test
    fun tappingThePreviewedDayAgainOpensIt() {
        assertEquals(MonthTap.OPEN_DAY, monthTapAction(day, previewed = day, hasItems = true))
    }

    @Test
    fun anEmptyDayOpensStraightAway() {
        assertEquals(MonthTap.OPEN_DAY, monthTapAction(day, previewed = null, hasItems = false))
    }

    @Test
    fun thePreviewListsAllDayEventsFirstThenByStartTime() {
        val spans = spansOf(allDay, trip, party, call)
        val listed = dayPreviewEvents(listOf(party, null, call, allDay, trip), spans)
        assertEquals(listOf("review", "trip", "call", "party"), listed.map { it.id })
    }

    @Test
    fun theBubbleOpensBelowATopRowAndAboveABottomRow() {
        val top = monthBubblePlacement(row = 0, rows = 5, column = 3, rowPitch = 100.dp, gridWidth = 700.dp, bubbleWidth = 240.dp)
        assertTrue(top.below)
        assertEquals(100.dp, top.regionTop)
        assertEquals(400.dp, top.regionHeight)

        val bottom = monthBubblePlacement(row = 4, rows = 5, column = 3, rowPitch = 100.dp, gridWidth = 700.dp, bubbleWidth = 240.dp)
        assertFalse(bottom.below)
        assertEquals(0.dp, bottom.regionTop)
        assertEquals(400.dp, bottom.regionHeight)
    }

    @Test
    fun theBubbleNeverCoversTheTappedRow() {
        for (rows in 4..6) {
            for (row in 0 until rows) {
                val placement = monthBubblePlacement(row, rows, 0, 100.dp, 700.dp, 240.dp)
                val regionEnd = placement.regionTop + placement.regionHeight
                val rowTop = 100.dp * row
                val rowEnd = rowTop + 100.dp
                assertTrue("$row of $rows", regionEnd <= rowTop || placement.regionTop >= rowEnd)
            }
        }
    }

    @Test
    fun theBubbleCentresOnItsColumnButStaysOnScreen() {
        val middle = monthBubblePlacement(row = 0, rows = 5, column = 3, rowPitch = 100.dp, gridWidth = 700.dp, bubbleWidth = 240.dp)
        assertEquals(230.dp, middle.left)

        val first = monthBubblePlacement(row = 0, rows = 5, column = 0, rowPitch = 100.dp, gridWidth = 700.dp, bubbleWidth = 240.dp)
        assertEquals(8.dp, first.left)

        val last = monthBubblePlacement(row = 0, rows = 5, column = 6, rowPitch = 100.dp, gridWidth = 700.dp, bubbleWidth = 240.dp)
        assertEquals(452.dp, last.left)
    }
}
