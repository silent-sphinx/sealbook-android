package com.sealbook.app

import com.sealbook.app.data.contact.socialUrl
import android.provider.ContactsContract.CommonDataKinds
import com.sealbook.app.data.model.ChannelKind
import com.sealbook.app.data.model.Contact
import com.sealbook.app.data.model.ContactChannel
import com.sealbook.app.data.model.ContactDate
import com.sealbook.app.data.model.ContactSocial
import com.sealbook.app.sync.ContactSyncField
import com.sealbook.app.sync.DEFAULT_SYNC_FIELDS
import com.sealbook.app.sync.channelType
import com.sealbook.app.sync.emailTypes
import com.sealbook.app.sync.phoneTypes
import com.sealbook.app.sync.decodeSyncFields
import com.sealbook.app.sync.encodeSyncFields
import com.sealbook.app.sync.forPhone
import com.sealbook.app.sync.phoneEventDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactSyncFieldsTest {
    private val full = Contact(
        id = "c1",
        name = "Ada",
        addressBookId = "book",
        nickname = "Countess",
        emails = listOf(ContactChannel(value = "a@example.com")),
        phones = listOf(ContactChannel(value = "123")),
        dates = listOf(ContactDate(date = "1815-12-10")),
        socials = listOf(ContactSocial(platform = "github", handle = "ada")),
        notes = "private",
        avatar = "abc",
    )

    @Test
    fun allFieldsOnLeavesTheContactAlone() {
        assertEquals(full, full.forPhone(DEFAULT_SYNC_FIELDS))
    }

    @Test
    fun switchedOffFieldsAreStrippedAndIdentityKept() {
        val result = full.forPhone(setOf(ContactSyncField.EMAILS))
        assertEquals(full.emails, result.emails)
        assertTrue(result.phones.isEmpty())
        assertTrue(result.dates.isEmpty())
        assertTrue(result.socials.isEmpty())
        assertNull(result.notes)
        assertNull(result.avatar)
        assertNull(result.nickname)
        assertEquals("Ada", result.name)
        assertEquals("c1", result.id)
        assertEquals("book", result.addressBookId)
    }

    @Test
    fun selectionRoundTripsAndIgnoresUnknownNames() {
        val chosen = setOf(ContactSyncField.PHONES, ContactSyncField.NOTES)
        assertEquals(chosen, decodeSyncFields(encodeSyncFields(chosen)))
        assertEquals(setOf(ContactSyncField.PHONES), decodeSyncFields("PHONES,GONE"))
        assertEquals(DEFAULT_SYNC_FIELDS, decodeSyncFields(null))
        assertTrue(decodeSyncFields("").isEmpty())
    }

    @Test
    fun encodingIgnoresOrder() {
        assertEquals(
            encodeSyncFields(setOf(ContactSyncField.NOTES, ContactSyncField.PHONES)),
            encodeSyncFields(setOf(ContactSyncField.PHONES, ContactSyncField.NOTES)),
        )
    }

    @Test
    fun onlyFullDatesReachThePhone() {
        assertEquals("1815-12-10", phoneEventDate(" 1815-12-10 "))
        assertNull(phoneEventDate("1815-12"))
        assertNull(phoneEventDate("1815"))
        assertNull(phoneEventDate(""))
    }

    @Test
    fun socialLinksMapKnownPlatforms() {
        assertEquals("https://github.com/ada", socialUrl("GitHub", "@ada"))
        assertEquals("https://x.com/ada", socialUrl("x", "ada"))
        assertEquals("https://example.com/me", socialUrl("web", "https://example.com/me"))
        assertNull(socialUrl("mastodon", "ada"))
    }

    @Test
    fun channelKindsMapToMatchingAndroidTypes() {
        assertEquals(CommonDataKinds.Phone.TYPE_WORK, channelType(ChannelKind.WORK, phoneTypes))
        assertEquals(CommonDataKinds.Phone.TYPE_HOME, channelType(ChannelKind.HOME, phoneTypes))
        assertEquals(CommonDataKinds.Phone.TYPE_MOBILE, channelType(ChannelKind.MOBILE, phoneTypes))
        assertEquals(CommonDataKinds.Phone.TYPE_CUSTOM, channelType(ChannelKind.CUSTOM, phoneTypes))
        assertEquals(CommonDataKinds.Email.TYPE_WORK, channelType(ChannelKind.WORK, emailTypes))
        assertEquals(CommonDataKinds.Email.TYPE_HOME, channelType(ChannelKind.HOME, emailTypes))
        assertEquals(CommonDataKinds.Email.TYPE_MOBILE, channelType(ChannelKind.MOBILE, emailTypes))
        assertEquals(CommonDataKinds.Email.TYPE_CUSTOM, channelType(ChannelKind.CUSTOM, emailTypes))
    }
}
