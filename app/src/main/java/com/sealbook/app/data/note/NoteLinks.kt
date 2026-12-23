package com.sealbook.app.data.note

import java.net.IDN
import java.net.URI

/** The links in a note's source, and where following one goes. */
object NoteLinks {

    sealed interface Target {
        /** Another note in this vault. */
        data class Note(val id: String) : Target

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
        Markdown.noteLinkId(safe)?.let { return Target.Note(it) }
        return runCatching { external(safe) }.getOrNull()
    }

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

    private val PORT = Regex(":\\d*$")
    private val RELATIVE_HOST = URI(Markdown.PARSE_BASE).host
}
