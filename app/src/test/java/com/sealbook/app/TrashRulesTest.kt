package com.sealbook.app

import com.sealbook.app.data.TrashRules
import com.sealbook.app.data.TrashTab
import com.sealbook.app.data.model.NOTEBOOK_CONTENT_TYPE
import com.sealbook.app.data.model.NOTE_CONTENT_TYPE
import com.sealbook.app.data.model.VaultObject
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TrashRulesTest {

    private val stamp = "2026-11-01T00:00:00Z"
    private val stampSecs = 1_793_491_200L
    private val defaultNotebook = "00000000-0000-0000-0000-000000000002"

    private fun notebook(id: String, trashed: Boolean = false) = VaultObject(
        id,
        NOTEBOOK_CONTENT_TYPE,
        JSONObject().put("@type", "Notebook").put("version", "1.0").put("name", id)
            .apply { if (trashed) put("trashedAt", stamp) }.toString(),
    )

    private fun note(id: String, notebookId: String, parentId: String? = null, trashed: Boolean = false) = VaultObject(
        id,
        NOTE_CONTENT_TYPE,
        JSONObject().put("@type", "Note").put("version", "1.0").put("title", id).put("notebookId", notebookId)
            .apply { parentId?.let { put("parentId", it) } }
            .apply { if (trashed) put("trashedAt", stamp) }.toString(),
    )

    @Test
    fun `nothing stamped leaves the listing as it was`() {
        val objects = listOf(notebook("book"), note("a", "book"))
        val (live, trash) = TrashRules.split(objects)
        assertSame(objects, live)
        assertTrue(trash.objects.isEmpty())
    }

    @Test
    fun `a trashed notebook takes its notes, and the notes under them, out of the listing`() {
        val (live, trash) = TrashRules.split(
            listOf(
                notebook("book", trashed = true),
                note("a", "book"),
                note("b", "book", parentId = "a"),
                notebook("other"),
                note("c", "other"),
            )
        )
        assertEquals(listOf("other", "c"), live.map { it.id })
        assertEquals(listOf("book", "a", "b"), trash.objects.map { it.id })

        val entries = TrashRules.entries(trash, TrashTab.NOTES, stampSecs)
        assertEquals(listOf("book"), entries.map { it.root.id })
        assertEquals("book", entries[0].title)
        assertEquals(2u, entries[0].root.contained)
        assertEquals(30L, entries[0].root.daysLeft)
        assertTrue(TrashRules.entries(trash, TrashTab.TASKS, stampSecs).isEmpty())
    }

    @Test
    fun `a trash write keeps the payload and refuses a default container`() {
        val write = TrashRules.trashWrites(listOf(note("a", "book")), stamp).single()
        val payload = JSONObject(write.payload)
        assertEquals(stamp, payload.getString("trashedAt"))
        assertEquals("a", payload.getString("title"))
        assertFalse(write.tombstone)
        assertThrows(IllegalArgumentException::class.java) {
            TrashRules.trashWrites(listOf(notebook(defaultNotebook)))
        }
    }

    @Test
    fun `restoring a note whose notebook is still trashed brings it back in the default one`() {
        val (_, trash) = TrashRules.split(listOf(notebook("book", trashed = true), note("a", "book", trashed = true)))
        val payload = JSONObject(TrashRules.restoreWrite(trash, "a").payload)
        assertFalse(payload.has("trashedAt"))
        assertEquals(defaultNotebook, payload.getString("notebookId"))
    }

    @Test
    fun `a purge tombstones everything inside, innermost first`() {
        val (_, trash) = TrashRules.split(
            listOf(notebook("book", trashed = true), note("a", "book"), note("b", "book", parentId = "a"))
        )
        val writes = TrashRules.purgeWrites(trash, listOf("book"))
        assertEquals(listOf("b", "a", "book"), writes.map { it.id })
        assertTrue(writes.all { it.tombstone && it.payload.isEmpty() })
        assertEquals(listOf(NOTE_CONTENT_TYPE, NOTE_CONTENT_TYPE, NOTEBOOK_CONTENT_TYPE), writes.map { it.contentType })
    }

    @Test
    fun `the sync's hidden set covers a contact's trashed book`() {
        val hidden = TrashRules.hidden(listOf(notebook("book", trashed = true), note("a", "book"), note("c", "x")))
        assertEquals(setOf("book", "a"), hidden)
    }
}
