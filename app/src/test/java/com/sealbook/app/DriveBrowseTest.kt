package com.sealbook.app

import com.sealbook.app.data.drive.DriveDateFilter
import com.sealbook.app.data.drive.DriveFilters
import com.sealbook.app.data.drive.DriveKindFilter
import com.sealbook.app.data.drive.DriveQuery
import com.sealbook.app.data.drive.DriveSerialization
import com.sealbook.app.data.drive.DriveSizeFilter
import com.sealbook.app.data.drive.DriveTree
import com.sealbook.app.data.drive.list
import com.sealbook.app.data.model.DEFAULT_DRIVE_FOLDER_ID
import com.sealbook.app.data.model.DriveFile
import com.sealbook.app.data.model.DriveFolder
import com.sealbook.app.data.model.DriveSort
import com.sealbook.app.data.offline.HeldFiles
import com.sealbook.app.ui.drive.DriveFacts
import com.sealbook.app.ui.drive.formatSize
import com.sealbook.app.viewmodel.DriveUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.sealbook_core.CoreNoteAttachment
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale

/** The browsing rules, with the cases desktop's `model_tests.rs` and `filters.rs` hold them to. */
class DriveBrowseTest {

    private val now = ZonedDateTime.parse("2026-07-10T12:00:00+01:00[Europe/London]")

    private fun file(
        name: String,
        folder: String = DEFAULT_DRIVE_FOLDER_ID,
        size: Long = 1,
        changed: String = "2026-07-01T10:00:00Z",
        width: UInt? = null,
    ) = DriveFile(
        id = name, name = name, folderId = folder, preview = null, updatedAt = changed,
        file = CoreNoteAttachment(
            id = "blob", filename = name, mimeType = "", byteSize = size.toULong(), width = width, height = width,
            adk = "", contentHash = "", chunkSize = 1u, chunkCount = 1u, displayWidth = null, thumbnail = null, extra = "{}",
        ),
    )

    private fun folder(id: String, parent: String? = null, name: String = id, color: String? = null, changed: String? = null) =
        DriveFolder(id, name, parent, color, updatedAt = changed)

    private fun DriveTree.names(query: DriveQuery) = list(query, now).let { found -> found.folders.map { it.name } + found.files.map { it.name } }

    @Test
    fun everyOrderCanBeReversedAndTiesGoByName() {
        val early = "2026-01-01T10:00:00Z"
        val late = "2026-07-01T10:00:00Z"
        val tree = DriveTree(
            listOf(folder("Folder 10", changed = early), folder("Folder 2", changed = late)),
            listOf(file("b10.txt", size = 10, changed = early), file("b2.txt", size = 10), file("a.png", size = 5_000)),
        )
        mapOf(
            DriveSort.NAME to listOf("Folder 2", "Folder 10", "a.png", "b2.txt", "b10.txt"),
            DriveSort.NAME_DESC to listOf("Folder 10", "Folder 2", "b10.txt", "b2.txt", "a.png"),
            DriveSort.NEWEST to listOf("Folder 2", "Folder 10", "a.png", "b2.txt", "b10.txt"),
            DriveSort.OLDEST to listOf("Folder 10", "Folder 2", "b10.txt", "a.png", "b2.txt"),
            DriveSort.LARGEST to listOf("Folder 2", "Folder 10", "a.png", "b2.txt", "b10.txt"),
            DriveSort.SMALLEST to listOf("Folder 2", "Folder 10", "b2.txt", "b10.txt", "a.png"),
            DriveSort.KIND to listOf("Folder 2", "Folder 10", "a.png", "b2.txt", "b10.txt"),
            DriveSort.KIND_DESC to listOf("Folder 2", "Folder 10", "b2.txt", "b10.txt", "a.png"),
        ).forEach { (sort, expected) -> assertEquals(sort.key, expected, tree.names(DriveQuery(sort = sort))) }
    }

    @Test
    fun aSortStoredBeforeOrdersCouldBeReversedIsStillRead() {
        assertEquals(DriveSort.NAME, DriveSort.fromKey("name"))
        assertEquals(DriveSort.NEWEST, DriveSort.fromKey("modified"))
        assertEquals(DriveSort.LARGEST, DriveSort.fromKey("size"))
        assertEquals(DriveSort.NAME, DriveSort.fromKey(null))
        DriveSort.entries.forEach { assertEquals(it, DriveSort.fromKey(it.key)) }
    }

    @Test
    fun aSearchSpansFoldersOrKeepsToTheOpenOneAndSaysWhereEachMatchIs() {
        val inner = file("receipt-inner.pdf", "b")
        val tree = DriveTree(
            listOf(folder("a", name = "Taxes"), folder("b", "a", "Receipts 2026"), folder("c", name = "Receipts old")),
            listOf(inner, file("receipt-here.pdf", "a"), file("receipt-top.pdf")),
        )
        assertEquals("Drive / Taxes / Receipts 2026", tree.placeText(tree.folderOf(inner)))
        assertEquals(
            listOf("Receipts 2026", "receipt-here.pdf", "receipt-inner.pdf"),
            tree.names(DriveQuery("a", " RECEIPT ", onlyHere = true)),
        )
        assertEquals(5, tree.names(DriveQuery("a", "receipt")).size)
        // At the top the open folder is all of the drive.
        assertEquals(5, tree.names(DriveQuery(null, "receipt", onlyHere = true)).size)
        // The folder in view does not find itself.
        assertEquals(emptyList<String>(), tree.names(DriveQuery("a", "taxes", onlyHere = true)))
    }

    @Test
    fun filtersNarrowASearchAndFindThingsWithoutOne() {
        val tree = DriveTree(
            listOf(folder("a", name = "Photos", changed = "2026-07-01T10:00:00Z")),
            listOf(file("cat.png", "a", 2_000_000), file("dog.png", "a", 10), file("cat.pdf", size = 2_000_000)),
        )
        val images = DriveFilters(kind = DriveKindFilter.IMAGES)
        assertEquals(listOf("cat.png", "dog.png"), tree.names(DriveQuery(filters = images)))
        assertEquals(listOf("cat.png"), tree.names(DriveQuery(text = "cat", filters = images)))
        assertEquals(listOf("cat.png"), tree.names(DriveQuery(filters = images.toggle(DriveSizeFilter.TO_10_MB))))
        assertEquals(listOf("Photos"), tree.names(DriveQuery(filters = DriveFilters(DriveKindFilter.FOLDERS))))
        assertEquals(DriveFilters(), images.toggle(DriveKindFilter.IMAGES))
    }

    private fun dated(filter: DriveDateFilter, stamp: String) =
        DriveFilters(date = filter).test(now)("PDF", Instant.parse(stamp), 1)

    @Test
    fun daysStartAtMidnightWhereThePersonIs() {
        // Midnight on the 10th in London is 23:00 on the 9th in UTC.
        assertTrue(dated(DriveDateFilter.TODAY, "2026-07-09T23:00:00Z"))
        assertFalse(dated(DriveDateFilter.TODAY, "2026-07-09T22:59:59Z"))
        assertTrue(dated(DriveDateFilter.LAST_7_DAYS, "2026-07-02T23:00:00Z"))
        assertFalse(dated(DriveDateFilter.LAST_7_DAYS, "2026-07-02T22:59:59Z"))
        assertTrue(dated(DriveDateFilter.LAST_30_DAYS, "2026-06-10T09:00:00Z"))
        assertFalse(dated(DriveDateFilter.LAST_30_DAYS, "2026-06-09T09:00:00Z"))
    }

    @Test
    fun everyDateIsInOneOfThisYearLastYearAndOlderAndAnUnknownOneInNone() {
        val years = listOf(DriveDateFilter.THIS_YEAR, DriveDateFilter.LAST_YEAR, DriveDateFilter.OLDER)
        mapOf(
            "2026-01-01T00:00:00Z" to DriveDateFilter.THIS_YEAR,
            "2025-12-31T23:59:59Z" to DriveDateFilter.LAST_YEAR,
            "2025-01-01T00:00:00Z" to DriveDateFilter.LAST_YEAR,
            "2024-12-31T23:59:59Z" to DriveDateFilter.OLDER,
        ).forEach { (stamp, filter) -> assertEquals(stamp, listOf(filter), years.filter { dated(it, stamp) }) }
        DriveDateFilter.entries.forEach { assertFalse(DriveFilters(date = it).test(now)("PDF", null, 1)) }
    }

    @Test
    fun everySizeIsInOneChoiceAndAFolderInNone() {
        mapOf(
            0L to DriveSizeFilter.UNDER_1_MB, 999_999L to DriveSizeFilter.UNDER_1_MB, 1_000_000L to DriveSizeFilter.TO_10_MB,
            10_000_000L to DriveSizeFilter.TO_100_MB, 100_000_000L to DriveSizeFilter.TO_1_GB, 1_000_000_000L to DriveSizeFilter.OVER_1_GB,
        ).forEach { (size, expected) ->
            assertEquals(listOf(expected), DriveSizeFilter.entries.filter { DriveFilters(size = it).test(now)("PDF", null, size) })
        }
        DriveSizeFilter.entries.forEach { assertFalse(DriveFilters(size = it).test(now)("Folder", null, null)) }
    }

    @Test
    fun everyKindAFileCanHaveIsAChoice() {
        mapOf(
            "a.png" to DriveKindFilter.IMAGES, "a.mp4" to DriveKindFilter.VIDEOS, "a.mp3" to DriveKindFilter.AUDIO,
            "a.pdf" to DriveKindFilter.PDFS, "a.docx" to DriveKindFilter.DOCUMENTS, "a.csv" to DriveKindFilter.SPREADSHEETS,
            "a.key" to DriveKindFilter.PRESENTATIONS, "a.md" to DriveKindFilter.TEXT, "a.zip" to DriveKindFilter.ARCHIVES,
            "a.bin" to DriveKindFilter.OTHER, "a" to DriveKindFilter.OTHER,
        ).forEach { (name, expected) -> assertEquals(name, expected, DriveKindFilter.entries.single { it.kind == file(name).kind }) }
    }

    @Test
    fun aNestedFolderTakesItsTopLevelFoldersColour() {
        val tree = DriveTree(
            listOf(folder("a", color = "#7aa2f7"), folder("b", "a", color = "#ffffff"), folder("c"), folder("d", "gone", color = "#e0af68")),
        )
        assertEquals("#7aa2f7", tree.toneOf("a"))
        assertEquals("#7aa2f7", tree.toneOf("b"))
        assertNull(tree.toneOf("c"))
        assertEquals("#e0af68", tree.toneOf("d"))
    }

    @Test
    fun aRemovedColourStaysRemovedWhenWritten() {
        val coloured = DriveSerialization.parseFolder("a", DriveSerialization.serializeFolder("A", null, color = "#7aa2f7"))
        assertEquals("#7aa2f7", coloured.color)
        val plain = DriveSerialization.parseFolder("a", DriveSerialization.serializeFolder("A", null, coloured, color = null))
        assertNull(plain.color)
    }

    @Test
    fun sizesReadAsDecimalUnits() = inEnglish {
        assertEquals("0 B", formatSize(0))
        assertEquals("999 B", formatSize(999))
        assertEquals("1.5 KB", formatSize(1_500))
        assertEquals("250 MB", formatSize(250_000_000))
        assertEquals("4.3 GB", formatSize(4_294_967_296))
    }

    @Test
    fun aFilesPropertiesGiveItsKindSizeAndPlace() = inEnglish {
        val report = file("report.png", "b", 2_400_000, width = 40u)
        val facts = DriveFacts.of(DriveTree(listOf(folder("a", name = "A"), folder("b", "a", "B")), listOf(report)), report, ZoneOffset.UTC).toMap()
        assertEquals("Image", facts["Kind"])
        assertEquals("2.4 MB (2,400,000 bytes)", facts["Size"])
        assertEquals("40 × 40", facts["Dimensions"])
        assertEquals("Drive / A / B", facts["Where"])
        assertTrue("Modified" in facts && "Added" !in facts && "Offline" !in facts)
        val here = DriveFacts.of(DriveTree(emptyList(), listOf(report)), setOf(report.id), held = HeldFiles(mapOf("blob" to 1))).toMap()
        assertEquals("Available", here["Offline"])
    }

    @Test
    fun aFoldersPropertiesCountEverythingInsideItAndSayWhereItsColourIsFrom() = inEnglish {
        val top = folder("a", name = "A", color = "#7AA2F7")
        val inner = folder("b", "a", "B")
        val tree = DriveTree(listOf(top, inner), listOf(file("f.txt", "a", 100), file("g.txt", "b", 200)))
        val facts = DriveFacts.of(tree, top).toMap()
        assertEquals("2 items", facts["Contains"])
        assertEquals("2 files, 300 B", facts["Total"])
        assertEquals("Drive", facts["Where"])
        assertEquals("Blue", facts["Colour"])
        assertEquals("From A", DriveFacts.of(tree, inner).toMap()["Colour"])
    }

    @Test
    fun theScreensListsFollowItsFields() {
        val tree = DriveTree(listOf(folder("a", name = "Docs")), listOf(file("x.txt", "a"), file("y.txt")))
        val state = DriveUiState(tree = tree, currentFolderId = "a").listed()
        assertEquals(listOf("Docs"), state.path.map { it.name })
        assertEquals(listOf("x.txt"), state.listing.files.map { it.name })
        assertEquals(listOf("y.txt"), state.copy(searchQuery = "y").listed().listing.files.map { it.name })
    }

    private fun inEnglish(check: () -> Unit) {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.UK)
        try {
            check()
        } finally {
            Locale.setDefault(before)
        }
    }
}
