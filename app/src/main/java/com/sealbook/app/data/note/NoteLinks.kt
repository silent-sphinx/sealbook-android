package com.sealbook.app.data.note

import com.sealbook.app.data.model.Note
import java.net.IDN
import java.net.URI

/** The links in a note's source, and where following one goes. */
object NoteLinks {

    sealed interface Target {
        /** Another note in this vault. */
        data class ToNote(val id: String) : Target

        /**
         * Somewhere outside the app. [uri] is exactly what is handed to the
         * system, and [host] the site or address it reaches, both in ASCII so
         * that a letter which imitates another cannot pass for it.
         */
        data class External(
            val uri: String,
            val host: String,
            val email: Boolean = false,
            val warnings: List<String> = emptyList(),
        ) : Target
    }

    /** What the link drawn over the character at [index] of [source] points to, as written. */
    fun hrefAt(source: String, index: Int): String? {
        val span = MarkdownHighlight.spans(source)
            .lastOrNull { it.kind == MarkdownHighlight.Kind.LINK && index >= it.start && index < it.end }
            ?: return null
        val link = source.substring(span.start, span.end)
        return if (link.startsWith("[")) link.substringAfter("](").removeSuffix(")") else link
    }

    /** Where [href] goes, or null when it is not a link the app may follow. */
    fun target(href: String): Target? {
        val safe = Markdown.safeHref(href) ?: return null
        Markdown.noteLinkId(safe)?.let { return Target.ToNote(it) }
        return runCatching { external(safe) }.getOrNull()
    }

    /** An address typed into the link box as it would be stored, or null if it is not a web or mail one. */
    fun address(typed: String): String? {
        val text = typed.trim()
        if (text.isEmpty() || text[0] in "/#?.") return null
        val scheme = SCHEME.containsMatchIn(text)
        // Most likely the start of a note's title.
        if (!scheme && '.' !in text && '@' !in text) return null
        val full = when {
            // A bare "example.com" would otherwise be read as a path.
            scheme -> text
            '@' in text && '/' !in text -> "mailto:$text"
            else -> "https://$text"
        }
        if (target(full) !is Target.External) return null
        // A bracket would end the markdown link early.
        return Markdown.safeHref(full)?.replace(")", "%29")
    }

    /** The notes that link to the note [id], by title. */
    fun backlinks(notes: List<Note>, id: String): List<Note> {
        val href = Markdown.NOTE_LINK_PREFIX + id
        return linkable(notes, id).filter { href in it.body && href in Markdown.linkTargets(it.body) }
    }

    /** The notes that the note [except] can link to, by title. */
    fun linkable(notes: List<Note>, except: String): List<Note> =
        notes.filter { it.id != except && Markdown.noteLinkId(Markdown.NOTE_LINK_PREFIX + it.id) != null }
            .sortedBy { it.title.lowercase() }

    private fun external(href: String): Target.External? {
        val uri = URI(href)
        if (uri.scheme.equals("mailto", ignoreCase = true)) {
            val ascii = uri.toASCIIString()
            val address = ascii.substringAfter(':').substringBefore('?')
            return if ('@' in address) Target.External(ascii, address, email = true) else null
        }
        val authority = uri.rawAuthority ?: return null
        val login = authority.substringBeforeLast('@', "")
        val site = authority.substringAfterLast('@')
        val port = PORT.find(site)?.value.orEmpty()
        val written = site.removeSuffix(port)
        // A browser would decode an escaped host to something other than what is shown.
        if (written.isEmpty() || '%' in written) return null
        val host = if (written.startsWith("[")) written else IDN.toASCII(written).lowercase()
        // A relative target has no site of its own.
        if (host == RELATIVE_HOST) return null

        val readable = IDN.toUnicode(host)
        val warnings = buildList {
            if (login.isNotEmpty() || '@' in authority) add("The part before \"@\" is not the site. This link goes to $host.")
            if (readable != host) add("It is written as $readable. Letters like these can be used to imitate another site.")
        }
        val address = "${uri.scheme}://${authority.removeSuffix(site)}$host$port" +
            uri.rawPath.orEmpty() +
            uri.rawQuery?.let { "?$it" }.orEmpty() +
            uri.rawFragment?.let { "#$it" }.orEmpty()
        return Target.External(URI(address).toASCIIString(), host, warnings = warnings)
    }

    private val SCHEME = Regex("^[A-Za-z]+:")
    private val PORT = Regex(":\\d*$")
    private val RELATIVE_HOST = URI(Markdown.PARSE_BASE).host
}
