package com.sealbook.app.data.contact

import com.sealbook.app.data.model.AddressBook
import com.sealbook.app.data.model.Contact
import uniffi.sealbook_core.CoreDuplicatePair

/** Two cards that may be one person, as the person ruled them out: by id, the smaller first. */
typealias ApartPair = Pair<String, String>

/** What one card of the open pair shows. */
data class MergeSide(
    val contact: Contact,
    val bookName: String,
    /** Emails then numbers, with the rest counted. */
    val detail: List<String>,
    /** Whether a merge keeps this card and trashes the other. */
    val keep: Boolean,
)

/**
 * The pairs being stepped through, and the one on show.
 *
 * Finding the pairs and joining the cards are core's rules, shared with every
 * client. This holds what the screen adds: stepping through the pairs,
 * remembering the ones the person ruled out, and the words on each side. It is
 * plain data, so none of it needs the native library. The pairs ruled out
 * outlive any one review, so the host keeps them and passes them to [of].
 *
 * Every step answers a new review, or null once no pair is left.
 */
data class DuplicateReview(
    val pairs: List<CoreDuplicatePair>,
    val at: Int = 0,
    val keepFirst: Boolean = true,
) {
    val pair: CoreDuplicatePair? get() = pairs.getOrNull(at)

    /** The open pair's place in the list, from 1. */
    val position: Pair<Int, Int> get() = (at + 1) to pairs.size

    val canStep: Boolean get() = pairs.size > 1

    /** The card a merge keeps and the one it trashes. */
    fun keepAndDrop(): Pair<String, String>? {
        val open = pair ?: return null
        return if (keepFirst) open.firstId to open.secondId else open.secondId to open.firstId
    }

    fun withKeep(first: Boolean): DuplicateReview = copy(keepFirst = first)

    /** Moves on to the next pair, round to the first after the last. */
    fun skipped(contacts: List<Contact>): DuplicateReview =
        copy(at = (at + 1) % pairs.size).settled(contacts)

    /** Drops the open pair. The host remembers it as ruled out, by [keyOf], or leaves it for one that no longer holds. */
    fun discarded(contacts: List<Contact>): DuplicateReview? {
        val rest = pairs.filterIndexed { index, _ -> index != at }
        if (rest.isEmpty()) return null
        return copy(pairs = rest, at = at.coerceAtMost(rest.lastIndex)).settled(contacts)
    }

    /** [gone] went into the trash, so no pair that names it stands. */
    fun merged(gone: String, contacts: List<Contact>): DuplicateReview? {
        val rest = pairs.filter { it.firstId != gone && it.secondId != gone }
        if (rest.isEmpty()) return null
        return copy(pairs = rest, at = at.coerceAtMost(rest.lastIndex)).settled(contacts)
    }

    /** Drops the pairs whose cards have gone, until the open one stands. */
    fun withoutStale(contacts: List<Contact>): DuplicateReview? {
        var review: DuplicateReview = this
        while (review.sides(contacts, emptyList()).isEmpty()) {
            review = review.discarded(contacts) ?: return null
        }
        return review.settled(contacts)
    }

    /** Both cards of the open pair, the kept one marked. Empty when either is gone. */
    fun sides(contacts: List<Contact>, books: List<AddressBook>): List<MergeSide> {
        val open = pair ?: return emptyList()
        val sides = listOf(open.firstId to keepFirst, open.secondId to !keepFirst).mapNotNull { (id, keep) ->
            val contact = contacts.firstOrNull { it.id == id && it.readable } ?: return@mapNotNull null
            MergeSide(
                contact = contact,
                bookName = books.firstOrNull { it.id == contact.addressBookId }?.name.orEmpty(),
                detail = detailOf(contact),
                keep = keep,
            )
        }
        return if (sides.size == 2) sides else emptyList()
    }

    /** Why the open pair is offered, in words. */
    val reason: String
        get() {
            val open = pair ?: return ""
            val shared = listOfNotNull(
                "email".takeIf { open.sharedEmail },
                "phone number".takeIf { open.sharedPhone },
                "name".takeIf { open.sameName },
            )
            return when (shared.size) {
                0 -> ""
                1 -> "Same ${shared.first()}."
                else -> "Same ${shared.dropLast(1).joinToString(", ")} and ${shared.last()}."
            }
        }

    /**
     * Picks which card of the open pair a merge keeps: the fuller one, so the
     * card that wins a disagreement is the one with more to lose.
     */
    private fun settled(contacts: List<Contact>): DuplicateReview {
        val open = pair ?: return this
        val first = contacts.firstOrNull { it.id == open.firstId } ?: return this
        val second = contacts.firstOrNull { it.id == open.secondId } ?: return this
        return copy(keepFirst = fullness(first) >= fullness(second))
    }

    companion object {
        /** Lines of email and phone a side lists before it counts the rest. */
        const val SHOWN_CHANNELS = 4

        /** Every pair core found bar those ruled out, or null when none is left. */
        fun of(
            pairs: List<CoreDuplicatePair>,
            apart: Set<ApartPair>,
            contacts: List<Contact>,
        ): DuplicateReview? {
            val open = pairs.filter { keyOf(it) !in apart }
            if (open.isEmpty()) return null
            return DuplicateReview(pairs = open).withoutStale(contacts)
        }

        fun keyOf(pair: CoreDuplicatePair): ApartPair =
            if (pair.firstId <= pair.secondId) pair.firstId to pair.secondId else pair.secondId to pair.firstId

        /** How much a card holds, so a merge can keep the one that has more. */
        fun fullness(card: Contact): Int =
            card.emails.size + card.phones.size + card.addresses.size + card.work.size +
                card.dates.size + card.socials.size + card.attachments.size +
                (if (card.avatar != null) 1 else 0) +
                (if (!card.notes.isNullOrBlank()) 1 else 0) +
                (if (card.profile != null) 1 else 0)

        fun detailOf(card: Contact): List<String> {
            val values = (card.emails + card.phones).map { it.value.trim() }.filter { it.isNotEmpty() }
            val lines = values.take(SHOWN_CHANNELS)
            return if (values.size > SHOWN_CHANNELS) lines + "and ${values.size - SHOWN_CHANNELS} more" else lines
        }
    }
}
