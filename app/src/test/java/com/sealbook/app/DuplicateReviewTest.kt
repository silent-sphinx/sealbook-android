package com.sealbook.app

import com.sealbook.app.data.contact.DuplicateReview
import com.sealbook.app.data.model.AddressBook
import com.sealbook.app.data.model.Contact
import com.sealbook.app.data.model.ContactChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.sealbook_core.CoreDuplicatePair
import uniffi.sealbook_core.CoreDuplicateStrength

/** The review's own rules. Core finds the pairs; none of this needs the native library. */
class DuplicateReviewTest {

    private fun contact(
        id: String,
        name: String,
        emails: List<String> = emptyList(),
        phones: List<String> = emptyList(),
        readable: Boolean = true,
    ) = Contact(
        id = id,
        name = name,
        emails = emails.map { ContactChannel(value = it) },
        phones = phones.map { ContactChannel(value = it) },
        readable = readable,
    )

    private fun pair(
        first: String,
        second: String,
        email: Boolean = false,
        phone: Boolean = false,
        name: Boolean = false,
    ) = CoreDuplicatePair(
        firstId = first,
        secondId = second,
        strength = if (email) CoreDuplicateStrength.LIKELY else CoreDuplicateStrength.POSSIBLE,
        sharedEmail = email,
        sharedPhone = phone,
        sameName = name,
    )

    private val ada1 = contact("ada1", "Ada Lovelace", emails = listOf("ada@example.com"))
    private val ada2 = contact("ada2", "A. Lovelace", emails = listOf("ada@example.com"), phones = listOf("07700 900123"))
    private val bo1 = contact("bo1", "Bo Peep", phones = listOf("07911 123456"))
    private val bo2 = contact("bo2", "Bo Peep")
    private val cards = listOf(ada1, ada2, bo1, bo2)
    private val pairs = listOf(pair("ada2", "ada1", email = true), pair("bo1", "bo2", name = true))

    @Test
    fun `the pairs are stepped through with their place and the reason they were offered`() {
        val review = DuplicateReview.of(pairs, emptySet(), cards)!!

        assertEquals(1 to 2, review.position)
        assertEquals("Same email.", review.reason)
        assertTrue(review.canStep)
    }

    @Test
    fun `no pair is no review`() {
        assertNull(DuplicateReview.of(emptyList(), emptySet(), cards))
    }

    @Test
    fun `a pair ruled out is left out of the next review`() {
        val apart = setOf(DuplicateReview.keyOf(pairs[0]))
        val review = DuplicateReview.of(pairs, apart, cards)!!

        assertEquals(1 to 1, review.position)
        assertEquals("Same name.", review.reason)
        assertFalse(review.canStep)
        assertNull(DuplicateReview.of(pairs, apart + DuplicateReview.keyOf(pairs[1]), cards))
    }

    @Test
    fun `a pair is ruled out whichever way round its ids are named`() {
        assertEquals(DuplicateReview.keyOf(pair("a", "b")), DuplicateReview.keyOf(pair("b", "a")))
    }

    @Test
    fun `skipping goes round and discarding the last pair leaves nothing`() {
        val review = DuplicateReview.of(pairs, emptySet(), cards)!!

        val second = review.skipped(cards)
        assertEquals(2 to 2, second.position)
        assertEquals(1 to 2, second.skipped(cards).position)

        val one = review.discarded(cards)!!
        assertEquals(1 to 1, one.position)
        assertNull(one.discarded(cards))
    }

    @Test
    fun `the fuller card is kept until the person picks the other`() {
        val review = DuplicateReview.of(pairs, emptySet(), cards)!!

        // "A. Lovelace" holds an email and a number, "Ada Lovelace" one email.
        assertEquals("ada2" to "ada1", review.keepAndDrop())
        val sides = review.sides(cards, emptyList())
        assertEquals(listOf(true, false), sides.map { it.keep })

        val other = review.withKeep(false)
        assertEquals("ada1" to "ada2", other.keepAndDrop())
        assertEquals(listOf(false, true), other.sides(cards, emptyList()).map { it.keep })
    }

    @Test
    fun `a merge drops every pair that names the trashed card`() {
        val trio = listOf(contact("a", "A", emails = listOf("x@x.com")), contact("b", "B"), contact("c", "C"))
        val review = DuplicateReview.of(listOf(pair("a", "b", email = true), pair("a", "c", email = true), pair("b", "c")), emptySet(), trio)!!

        val after = review.merged("b", trio)!!
        assertEquals(1 to 1, after.position)
        assertEquals("a" to "c", after.pair!!.let { it.firstId to it.secondId })
        assertNull(after.merged("c", trio))
    }

    @Test
    fun `a pair whose card is gone or unreadable is dropped until one stands`() {
        val review = DuplicateReview.of(pairs, emptySet(), cards)!!

        val withoutAda = cards.filter { it.id != "ada1" }
        val stood = review.withoutStale(withoutAda)!!
        assertEquals(1 to 1, stood.position)
        assertEquals("Same name.", stood.reason)

        assertNull(stood.withoutStale(withoutAda.filter { it.id != "bo2" }))

        // A card written by a newer build cannot be merged here, so its pair cannot stand either.
        val unreadable = withoutAda.map { if (it.id == "bo1") it.copy(readable = false) else it }
        assertNull(review.withoutStale(unreadable))
    }

    @Test
    fun `the reason lists everything the two share`() {
        val review = DuplicateReview(listOf(pair("a", "b", email = true, phone = true, name = true)))
        assertEquals("Same email, phone number and name.", review.reason)
        assertEquals("Same email and phone number.", DuplicateReview(listOf(pair("a", "b", email = true, phone = true))).reason)
    }

    @Test
    fun `a side names its book and lists a few values and counts the rest`() {
        val many = contact("m", "Many", emails = listOf("a@x.com", "b@x.com", "c@x.com"), phones = listOf("1", "2", "3"))
        val lines = DuplicateReview.detailOf(many)
        assertEquals(DuplicateReview.SHOWN_CHANNELS + 1, lines.size)
        assertEquals("and 2 more", lines.last())
        assertEquals(listOf("a@x.com"), DuplicateReview.detailOf(contact("o", "One", emails = listOf("a@x.com"))))

        val book = AddressBook(id = "personal", name = "Personal")
        val filed = cards.map { it.copy(addressBookId = "personal") }
        val review = DuplicateReview.of(pairs, emptySet(), filed)!!
        assertEquals(listOf("Personal", "Personal"), review.sides(filed, listOf(book)).map { it.bookName })
    }
}
