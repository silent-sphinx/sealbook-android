package com.sealbook.app

import com.sealbook.app.data.model.*
import com.sealbook.app.data.note.NoteSerialization
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class NoteSerializationTest {

    @Test
    fun aNoteRoundTrips() {
        val draft = NoteDraft(
            title = "  Shopping  ",
            body = "- milk\n- bread",
            notebookId = "nb-1",
            parentId = "note-parent",
            pinned = true,
            createdAt = "2026-01-01T00:00:00Z",
        )
        val parsed = NoteSerialization.parseNote("n1", NoteSerialization.serializeNote(draft))

        assertEquals("Shopping", parsed.title)
        assertEquals("- milk\n- bread", parsed.body)
        assertEquals("nb-1", parsed.notebookId)
        assertEquals("note-parent", parsed.parentId)
        assertTrue(parsed.pinned)
        assertEquals("2026-01-01T00:00:00Z", parsed.createdAt)
        assertNotNull(parsed.updatedAt)
    }

    @Test
    fun tagsSurviveAnEditAndClearingThemRemovesTheKey() {
        val raw = NoteSerialization.serializeNote(NoteDraft(title = "a", tags = listOf(" Work ", "work", "home")))
        val note = NoteSerialization.parseNote("n1", raw)
        assertEquals(listOf("Work", "home"), note.tags)

        val moved = NoteSerialization.serializeNote(note.toDraft().copy(notebookId = "other"))
        assertEquals(listOf("Work", "home"), NoteSerialization.parseNote("n1", moved).tags)

        val cleared = NoteSerialization.serializeNote(note.toDraft().copy(tags = emptyList()))
        assertFalse(JSONObject(cleared).has("tags"))
    }

    @Test
    fun aDuplicateKeepsAllButTheNameAndTheDates() {
        val raw = """{"@type":"Note","version":1,"title":"Plan","body":"b","notebookId":"work","parentId":"p",""" +
            """"createdAt":"2020-01-01T00:00:00Z","updatedAt":"2020-01-02T00:00:00Z","tags":["work"],"pinned":true,""" +
            """"attachments":[{"id":"photo","filename":"a.png","mimeType":"image/png","byteSize":1,"adk":"key",""" +
            """"contentHash":"hash","chunkSize":1,"chunkCount":1}],"future":1}"""
        val original = NoteSerialization.parseNote("n1", raw)
        val now = "2026-01-01T00:00:00Z"
        val copy = NoteSerialization.parseNote("n2", NoteSerialization.serializeNote(original.toDuplicate(), now))

        assertEquals("Plan copy", copy.title)
        assertEquals(now, copy.createdAt)
        assertEquals(now, copy.updatedAt)
        assertEquals(1, original.attachments.size)
        assertEquals(
            original.copy(id = "n2", title = copy.title, createdAt = now, updatedAt = now, raw = copy.raw),
            copy,
        )
        assertEquals(1, JSONObject(copy.raw).getInt("future"))
    }

    @Test
    fun aSearchReachesTheTags() {
        val note = Note(id = "a", title = "Bread", tags = listOf("Recipes"))
        assertTrue(NoteSerialization.noteMatches(note, "recipe"))
        assertFalse(NoteSerialization.noteMatches(note, "work"))
    }

    @Test
    fun aTopLevelNoteOmitsTheParentRatherThanWritingNull() {
        val raw = NoteSerialization.serializeNote(NoteDraft(title = "Flat"))
        assertFalse(
            "a reader predating parentId must see the shape it expects",
            JSONObject(raw).has("parentId"),
        )
    }

    @Test
    fun theWebClientsPayloadParsesHere() {
        // Written by `serializeNote` in sealbook-web.
        val raw = """{"@type":"Note","version":"1.0","title":"Recipe",""" +
            """"body":"# Bread\n\nFlour.","notebookId":"00000000-0000-0000-0000-000000000002",""" +
            """"createdAt":"2026-10-06T09:00:00.000Z","updatedAt":"2026-10-06T09:30:00.000Z","pinned":true}"""
        val parsed = NoteSerialization.parseNote("n2", raw)

        assertEquals("Recipe", parsed.title)
        assertEquals("# Bread\n\nFlour.", parsed.body)
        assertEquals(DEFAULT_NOTEBOOK_ID, parsed.notebookId)
        assertTrue(parsed.pinned)
        assertNull(parsed.parentId)
    }

    @Test
    fun anEditKeepsAFieldThisBuildDoesNotKnow() {
        val raw = """{"@type":"Note","version":"1.0","title":"Kept","body":"x","colour":"red"}"""
        val note = NoteSerialization.parseNote("n3", raw)
        val next = NoteSerialization.serializeNote(note.toDraft().copy(title = "Renamed"))

        val out = JSONObject(next)
        assertEquals("Renamed", out.getString("title"))
        assertEquals("red", out.getString("colour"))
    }

    @Test
    fun anUnparsablePayloadStaysVisibleRatherThanTakingTheListDown() {
        val parsed = NoteSerialization.parseNote("n4", "{ this is not json")
        assertEquals("Unreadable note", parsed.title)
        assertEquals("{ this is not json", parsed.body)
        assertEquals(DEFAULT_NOTEBOOK_ID, parsed.notebookId)
    }

    @Test
    fun notesSortMostRecentlyEditedFirstAndIgnorePins() {
        val notes = listOf(
            Note(id = "a", title = "Older", updatedAt = "2026-01-01T00:00:00Z"),
            Note(id = "b", title = "Newer", updatedAt = "2026-02-01T00:00:00Z"),
            Note(id = "c", title = "Pinned", updatedAt = "2025-01-01T00:00:00Z", pinned = true),
        )
        assertEquals(listOf("b", "a", "c"), NoteSerialization.sortNotes(notes).map { it.id })
    }

    @Test
    fun notebooksSortWithTheDefaultFirst() {
        val books = listOf(
            Notebook(id = "z", name = "Archive"),
            Notebook(id = DEFAULT_NOTEBOOK_ID, name = "Default Notebook"),
            Notebook(id = "a", name = "work"),
        )
        assertEquals(
            listOf(DEFAULT_NOTEBOOK_ID, "z", "a"),
            NoteSerialization.sortNotebooks(books).map { it.id },
        )
    }

    @Test
    fun aPreviewDropsMarkersAndTruncatesOnAWordBoundary() {
        val preview = NoteSerialization.notePreview("# Title\n\nSome **bold** text here", max = 20)
        assertFalse(preview.contains("#"))
        assertFalse(preview.contains("*"))
        assertTrue(preview.startsWith("Title Some bold"))
    }

    @Test
    fun aNoteWithoutProseIsPreviewedByWhatItHolds() {
        fun preview(body: String) = NoteSerialization.notePreview(body)
        assertEquals("let a = 1; let b = 2;", preview("```rust\nlet a = 1;\n  let b = 2;\n```"))
        assertEquals("quoted", preview("> ```\n> quoted\n> ```"))
        assertEquals("code", preview("![](attachment:x)\n\n```\ncode\n```"))
        assertEquals("Photo", preview("![](attachment:x)"))
        assertEquals("Photo", preview("- ![](attachment:x)"))
        assertEquals("Table", preview("|  |  |\n| --- | --- |\n|  |  |"))
        assertEquals("Divider", preview("---"))
        assertEquals("Code block", preview("```\n```"))
        assertEquals("Prose", preview("Prose\n\n```\ncode\n```"))
        assertEquals("", preview(" \n\n"))
        val long = preview("```\n${"word ".repeat(300)}\n```")
        assertTrue(long, long.startsWith("word") && long.endsWith("word..."))
    }

    @Test
    fun theWordCountIgnoresMarkdownPunctuation() {
        assertEquals(3, NoteSerialization.noteWordCount("**one** two, three!"))
        assertEquals(0, NoteSerialization.noteWordCount("--- *** ###"))
        assertEquals(2, NoteSerialization.noteWordCount("| a | b |\n| --- | --- |\n<!-- sealbook:table h=1:72 bg=1.0:red -->"))
    }

    @Test
    fun aNoteThatWouldBeRefusedByTheServerIsCaughtFirst() {
        val small = NoteDraft(title = "Small", body = "x")
        assertTrue(NoteSerialization.noteFitsObjectLimit(small))

        val huge = NoteDraft(title = "Huge", body = "x".repeat(NoteSerialization.MAX_PADDED_OBJECT_SIZE))
        assertFalse(NoteSerialization.noteFitsObjectLimit(huge))
    }

    @Test
    fun aNotebookToneIsStableAndMatchesTheWebPalette() {
        val first = NoteSerialization.notebookTone(DEFAULT_NOTEBOOK_ID)
        assertEquals(first, NoteSerialization.notebookTone(DEFAULT_NOTEBOOK_ID))
        assertTrue(first in listOf(
            0xFF7AA2F7, 0xFF9ECE6A, 0xFFBB9AF7, 0xFFE0AF68,
            0xFF7DCFFF, 0xFFF7768E, 0xFFFF9E64, 0xFF73DACA,
        ))
    }

    @Test
    fun aNotebookRenameKeepsTheColourTheWebSet() {
        val stored = NoteSerialization.serializeNotebook("Work", color = "#123456")
        val notebook = NoteSerialization.parseNotebook("nb-1", stored)
        assertEquals("#123456", notebook.color)
        assertEquals(0xFF123456, NoteSerialization.notebookTone(notebook))

        val renamed = NoteSerialization.serializeNotebook("Home", notebook.raw, notebook.color)
        assertEquals("#123456", NoteSerialization.parseNotebook("nb-1", renamed).color)
    }
}
