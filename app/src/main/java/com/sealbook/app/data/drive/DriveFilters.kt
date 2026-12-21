package com.sealbook.app.data.drive

import com.sealbook.app.data.model.DRIVE_FOLDER_KIND
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime

/** One choice that narrows a drive search. The choices are desktop's. */
sealed interface DriveFilter {
    val label: String
}

/** [kind] is what core's `file_kind_label` says of the files it keeps. */
enum class DriveKindFilter(override val label: String, val kind: String) : DriveFilter {
    FOLDERS("Folders", DRIVE_FOLDER_KIND),
    IMAGES("Images", "Image"),
    VIDEOS("Videos", "Video"),
    AUDIO("Audio", "Audio"),
    PDFS("PDFs", "PDF"),
    DOCUMENTS("Documents", "Document"),
    SPREADSHEETS("Spreadsheets", "Spreadsheet"),
    PRESENTATIONS("Presentations", "Presentation"),
    TEXT("Text files", "Text"),
    ARCHIVES("Archives", "Archive"),
    OTHER("Other files", "File"),
}

enum class DriveDateFilter(override val label: String) : DriveFilter {
    TODAY("Today"),
    LAST_7_DAYS("Last 7 days"),
    LAST_30_DAYS("Last 30 days"),
    THIS_YEAR("This year"),
    LAST_YEAR("Last year"),
    OLDER("Older");

    /** From when, and until when, in the zone of [now]. Null is no limit. */
    internal fun span(now: ZonedDateTime): Pair<Instant?, Instant?> {
        // A day may start later than midnight where the clocks change then.
        fun start(day: LocalDate) = day.atStartOfDay(now.zone).toInstant()
        fun year(back: Int) = start(LocalDate.of(now.year - back, 1, 1))
        val today = now.toLocalDate()
        return when (this) {
            TODAY -> start(today) to null
            LAST_7_DAYS -> start(today.minusDays(7)) to null
            LAST_30_DAYS -> start(today.minusDays(30)) to null
            THIS_YEAR -> year(0) to null
            LAST_YEAR -> year(1) to year(0)
            OLDER -> null to year(1)
        }
    }
}

private const val MB = 1_000_000L

enum class DriveSizeFilter(override val label: String, val bytes: LongRange) : DriveFilter {
    UNDER_1_MB("Under 1 MB", 0L until MB),
    TO_10_MB("1 to 10 MB", MB until 10 * MB),
    TO_100_MB("10 to 100 MB", 10 * MB until 100 * MB),
    TO_1_GB("100 MB to 1 GB", 100 * MB until 1000 * MB),
    OVER_1_GB("Over 1 GB", 1000 * MB..Long.MAX_VALUE),
}

data class DriveFilters(
    val kind: DriveKindFilter? = null,
    val date: DriveDateFilter? = null,
    val size: DriveSizeFilter? = null,
) {
    val picked: List<DriveFilter> get() = listOfNotNull(kind, date, size)

    /** With [filter] picked, or dropped if it was picked already. */
    fun toggle(filter: DriveFilter): DriveFilters = when (filter) {
        is DriveKindFilter -> copy(kind = filter.takeIf { it != kind })
        is DriveDateFilter -> copy(date = filter.takeIf { it != date })
        is DriveSizeFilter -> copy(size = filter.takeIf { it != size })
    }

    /** What decides whether an item is kept. A folder has no size, and an item with no date matches no date. */
    fun test(now: ZonedDateTime): (itemKind: String, changed: Instant?, bytes: Long?) -> Boolean {
        val span = date?.span(now)
        return { itemKind, changed, bytes ->
            (kind == null || kind.kind == itemKind) &&
                (span == null || changed != null && within(changed, span)) &&
                (size == null || bytes != null && bytes in size.bytes)
        }
    }

    private fun within(at: Instant, span: Pair<Instant?, Instant?>): Boolean =
        (span.first?.let { at >= it } ?: true) && (span.second?.let { at < it } ?: true)
}
