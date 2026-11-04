package com.sealbook.app.data.calendar

import com.sealbook.app.data.model.Contact

/** A contact as the participant picker needs it. */
data class ParticipantContact(val id: String, val name: String, val email: String?)

/** The web's `ParticipantPicker` matching: contacts by name or email, not already added. */
object Participants {
    private const val LIMIT = 6

    fun from(contacts: List<Contact>): List<ParticipantContact> =
        contacts
            .filter { !it.archived && it.name.isNotBlank() }
            .map { c ->
                ParticipantContact(c.id, c.name.trim(), c.email ?: c.emails.firstOrNull()?.value?.takeIf { it.isNotBlank() })
            }
            .sortedBy { it.name.lowercase() }

    fun suggestions(query: String, contacts: List<ParticipantContact>, participants: List<String>): List<ParticipantContact> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        return contacts
            .filter { (it.name.lowercase().contains(q) || it.email.orEmpty().lowercase().contains(q)) && it.name !in participants }
            .take(LIMIT)
    }

    fun add(participants: List<String>, name: String): List<String> {
        val trimmed = name.trim()
        return if (trimmed.isEmpty() || trimmed in participants) participants else participants + trimmed
    }
}
