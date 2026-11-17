package com.sealbook.app

import com.sealbook.app.data.ArchiveRules
import com.sealbook.app.data.ArchiveState
import org.junit.Assert.assertEquals
import org.junit.Test

class ArchiveRulesTest {
    private data class Item(val id: String, val parentId: String? = null, val archived: Boolean = false)

    private fun states(vararg items: Item) =
        ArchiveRules.states(items.toList(), { it.id }, { it.parentId }, { it.archived })

    @Test
    fun anArchivedCollectionTakesItsSubtreeAway() {
        val result = states(
            Item("a"),
            Item("b", "a", archived = true),
            Item("c", "b"),
            Item("d", "a"),
        )
        assertEquals(ArchiveState.LIVE, result["a"])
        assertEquals(ArchiveState.ARCHIVED, result["b"])
        assertEquals(ArchiveState.NESTED, result["c"])
        assertEquals(ArchiveState.LIVE, result["d"])
    }

    @Test
    fun anArchivedChildUnderAnArchivedParentIsNested() {
        val result = states(Item("a", archived = true), Item("b", "a", archived = true))
        assertEquals(ArchiveState.ARCHIVED, result["a"])
        assertEquals(ArchiveState.NESTED, result["b"])
    }

    @Test
    fun awayHoldsEveryOneNotLive() {
        val away = ArchiveRules.away(
            listOf(Item("a"), Item("b", "a", true), Item("c", "b")),
            { it.id }, { it.parentId }, { it.archived },
        )
        assertEquals(setOf("b", "c"), away)
    }

    @Test
    fun aParentCycleEnds() {
        val result = states(Item("a", "b"), Item("b", "a"))
        assertEquals(ArchiveState.LIVE, result["a"])
    }
}
