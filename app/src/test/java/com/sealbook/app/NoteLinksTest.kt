package com.sealbook.app

import com.sealbook.app.data.model.Note
import com.sealbook.app.data.note.NoteLinks
import com.sealbook.app.data.note.NoteLinks.Target
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteLinksTest {

    private fun external(href: String) = NoteLinks.target(href) as Target.External

    @Test
    fun aLinkIsFoundOnlyUnderItsOwnText() {
        val source = "see **[docs](https://example.com/a)** or https://example.org."
        assertNull(NoteLinks.hrefAt(source, source.indexOf("see")))
        assertEquals("https://example.com/a", NoteLinks.hrefAt(source, source.indexOf("docs")))
        assertNull(NoteLinks.hrefAt(source, source.indexOf(" or")))
        assertEquals("https://example.org", NoteLinks.hrefAt(source, source.indexOf("example.org")))
        assertNull(NoteLinks.hrefAt(source, source.length - 1))
        assertNull(NoteLinks.hrefAt("`https://example.com`", 5))
        assertNull(NoteLinks.hrefAt("![photo](https://example.com)", 3))
    }

    @Test
    fun aLinkToANoteStaysInTheApp() {
        assertEquals(Target.ToNote("0b7e-A_1"), NoteLinks.target("sealbook:note/0b7e-A_1"))
        assertNull(NoteLinks.target("sealbook:note/a/b"))
    }

    @Test
    fun onlyWebAndMailLinksLeaveTheApp() {
        assertEquals(Target.External("https://example.com/", "example.com"), NoteLinks.target("https://example.com"))
        assertEquals(
            Target.External("mailto:a@example.com?subject=Hi", "a@example.com", email = true),
            NoteLinks.target("mailto:a@example.com?subject=Hi"),
        )
        for (href in listOf(
            "javascript:alert(1)", "intent://x#Intent;end", "file:///etc/hosts", "content://x/y", "tel:123",
            "page.html", "/page", "mailto:nobody", "https://%65xample.com/", "https:///x", "https://", "",
        )) {
            assertNull(href, NoteLinks.target(href))
        }
    }

    @Test
    fun theAddressIsKeptWhole() {
        val href = "http://example.com:8080/a%20b/c?q=1&r=%2F#part"
        assertEquals(Target.External(href, "example.com"), NoteLinks.target(href))
        assertEquals("[::1]", external("http://[::1]:80/").host)
    }

    @Test
    fun aLoginMadeToLookLikeASiteIsPointedOut() {
        val link = external("https://bank.example@evil.example/login")
        assertEquals("evil.example", link.host)
        assertEquals("https://bank.example@evil.example/login", link.uri)
        assertTrue(link.warnings.single().contains("evil.example"))
    }

    @Test
    fun aSiteWithImitationLettersIsShownAsItIsLookedUp() {
        val link = external("https://\u0430pple.com/x\u202Ey")
        assertEquals("xn--pple-43d.com", link.host)
        assertEquals("https://xn--pple-43d.com/x%E2%80%AEy", link.uri)
        assertTrue(link.warnings.single().contains("\u0430pple.com"))
        assertEquals(1, external("https://xn--pple-43d.com/").warnings.size)
    }

    @Test
    fun aTypedAddressIsCompleted() {
        assertEquals("https://example.com/", NoteLinks.address(" example.com "))
        assertEquals("https://example.com:8080/a", NoteLinks.address("example.com:8080/a"))
        assertEquals("mailto:a@example.com", NoteLinks.address("a@example.com"))
        assertEquals("https://example.com/a_(b%29", NoteLinks.address("https://example.com/a_(b)"))
        for (typed in listOf("", "plan", "my plan v1.2", "/a.b", "javascript:alert(1)", "sealbook:note/a")) {
            assertNull(typed, NoteLinks.address(typed))
        }
    }

    @Test
    fun notesThatLinkHereAreListedByTitle() {
        fun note(id: String, body: String) = Note(id = id, title = "Note $id", body = body)
        val notes = listOf(
            note("c", "| x |\n| --- |\n| **[here](sealbook:note/a)** |"),
            note("b", "- [here](sealbook:note/a)"),
            note("code", "`[here](sealbook:note/a)`"),
            note("longer", "[here](sealbook:note/ab)"),
            note("a", "[myself](sealbook:note/a)"),
        )
        assertEquals(listOf("b", "c"), NoteLinks.backlinks(notes, "a").map { it.id })
    }
}
