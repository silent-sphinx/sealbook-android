package com.sealbook.app

import com.sealbook.app.data.model.*
import com.sealbook.app.data.note.NoteExport
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class NoteExportTest {

    private val notebooks = listOf(
        Notebook(id = DEFAULT_NOTEBOOK_ID, name = DEFAULT_NOTEBOOK_NAME),
        Notebook(id = "nb-work", name = "Work"),
    )

    private val notes = listOf(
        Note(
            id = "n1",
            title = "Shopping",
            body = "- milk\n- bread",
            notebookId = DEFAULT_NOTEBOOK_ID,
            pinned = true,
            tags = listOf("home", "to, buy"),
            createdAt = "2026-01-01T00:00:00Z",
            updatedAt = "2026-01-02T00:00:00Z",
        ),
        Note(
            id = "n2",
            title = "Standup",
            body = "Talk about the vault.",
            notebookId = "nb-work",
            updatedAt = "2026-01-03T00:00:00Z",
        ),
    )

    @Test
    fun aMarkdownBundleRoundTripsThroughTheImporter() {
        val bundle = NoteExport.serializeBundle(notes, notebooks)
        val result = NoteExport.parseImport("sealbook-notes.md", bundle, DEFAULT_NOTEBOOK_ID)

        assertEquals("Markdown", result.format)
        assertEquals(2, result.notes.size)
        val shopping = result.notes.first { it.title == "Shopping" }
        assertEquals("- milk\n- bread", shopping.body)
        assertTrue(shopping.pinned)
        assertEquals(listOf("home", "to, buy"), shopping.tags)
        assertEquals("2026-01-01T00:00:00Z", shopping.createdAt)
        assertTrue(result.skipped.isEmpty())
    }

    @Test
    fun theBundleCarriesTheMarkerTheWebClientLooksFor() {
        val bundle = NoteExport.serializeBundle(notes, notebooks)
        assertTrue(bundle.contains("---\nsealbook: note\n"))
        assertTrue(bundle.contains("notebook: \"Work\""))
    }

    @Test
    fun aPlainMarkdownFileImportsAsOneNoteWithItsHeadingAsTheTitle() {
        val result = NoteExport.parseImport("notes.md", "# Recipe\n\nFlour and water.", "nb-work")

        val note = result.notes.single()
        assertEquals("Recipe", note.title)
        assertEquals("Flour and water.", note.body)
        assertEquals("nb-work", note.notebookId)
    }

    @Test
    fun aPlainFileWithNoHeadingTakesItsNameFromTheFile() {
        val result = NoteExport.parseImport("Meeting Notes.md", "Just text.", DEFAULT_NOTEBOOK_ID)
        assertEquals("Meeting Notes", result.notes.single().title)
    }

    @Test
    fun aJsonBackupRoundTrips() {
        val json = NoteExport.serializeJson(notes, notebooks)
        val result = NoteExport.parseImport("backup.json", json, DEFAULT_NOTEBOOK_ID)

        assertEquals("JSON", result.format)
        assertEquals(2, result.notes.size)
        assertEquals(
            setOf("Shopping", "Standup"),
            result.notes.map { it.title }.toSet(),
        )
        assertEquals(listOf("home", "to, buy"), result.notes.first { it.title == "Shopping" }.tags)
    }

    @Test
    fun aBareJsonArrayOfNotesImports() {
        val result = NoteExport.parseImport(
            "notes.json",
            """[{"title":"One","body":"a"},{"title":"","body":""}]""",
            DEFAULT_NOTEBOOK_ID,
        )
        assertEquals("an entry with nothing in it is skipped", 1, result.notes.size)
        assertEquals("One", result.notes.single().title)
    }

    @Test
    fun theJsonBackupNamesTheNotebookForAReaderWithoutTheIds() {
        val root = JSONObject(NoteExport.serializeJson(notes, notebooks))
        val first = root.getJSONArray("notes").getJSONObject(0)
        assertTrue(first.has("notebook"))
        assertTrue(first.has("notebookId"))
    }

    @Test
    fun aNoteTooLargeForOneObjectIsReportedRatherThanLost() {
        val huge = "x".repeat(9 * 1024 * 1024)
        val result = NoteExport.parseImport("big.md", "# Big\n\n$huge", DEFAULT_NOTEBOOK_ID)

        assertTrue(result.notes.isEmpty())
        assertEquals(1, result.skipped.size)
        assertTrue(result.skipped.single().reason.contains("8 MB"))
    }

    @Test
    fun anEmptyFileImportsNothingRatherThanFailing() {
        val result = NoteExport.parseImport("empty.md", "   \n\n", DEFAULT_NOTEBOOK_ID)
        assertTrue(result.notes.isEmpty())
        assertTrue(result.skipped.isEmpty())
    }

    @Test
    fun anImportedTableWithALooseDelimiterIsRepaired() {
        val source = "| a | b | c |\n| --- |  |  |\n| 1 | 2 |"
        val note = NoteExport.parseImport("export.md", source, DEFAULT_NOTEBOOK_ID).notes.single()
        assertTrue("the delimiter row is rewritten so no cell is dropped", note.body.contains("| --- | --- | --- |"))
    }

    @Test
    fun aSingleNoteExportsAsItsOwnFile() {
        val data = NoteExport.generateSingle(notes[0])
        assertEquals("shopping.md", data.filename)
        assertTrue(data.data.startsWith("# Shopping"))
    }
}
