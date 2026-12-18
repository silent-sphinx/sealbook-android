package com.sealbook.app

import com.sealbook.app.data.contact.ContactProfileSerialization
import com.sealbook.app.data.contact.ContactProfileSerialization.DateParts
import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.model.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/**
 * The `sealbook:profile` half of a card, which this client used to drop on every
 * edit: the data stayed in the vault, the app showed none of it, and saving
 * wrote the reduced card back over it.
 */
class ContactProfileTest {

    private val full = ContactProfile(
        howWeMet = "At a conference in Brighton",
        interests = listOf(ContactTag(value = "Sailing"), ContactTag(value = "")),
        music = listOf(ContactTag(value = "Jazz")),
        food = listOf(
            ContactFood(polarity = FoodPolarity.LIKE, value = "Ramen", note = "no egg"),
            ContactFood(polarity = FoodPolarity.DISLIKE, value = "Olives"),
        ),
        pets = listOf(ContactPet(name = "Ada", species = "cat")),
        relationships = listOf(ContactRelationship(name = "Sam", kind = "Partner", start = "2020-06")),
        timeline = listOf(ContactLifeEvent(title = "Moved to Leeds", date = "2024-03-01")),
        family = listOf(ContactPerson(name = "Joan", relation = "Mother")),
        friends = listOf(ContactPerson(name = "Kit", note = "from university")),
        custom = listOf(ContactCustomSection(title = "Notes on first meeting", text = "We met at a cafe.")),
    )

    @Test
    fun aProfileRoundTrips() {
        val parsed = ContactProfileSerialization.parse(ContactProfileSerialization.serialize(full))
        assertNotNull(parsed)
        requireNotNull(parsed)

        assertEquals("At a conference in Brighton", parsed.howWeMet)
        assertEquals(listOf("Sailing"), parsed.interests.map { it.value })
        assertEquals(listOf("Jazz"), parsed.music.map { it.value })
        assertEquals(2, parsed.food.size)
        assertEquals(FoodPolarity.DISLIKE, parsed.food[1].polarity)
        assertEquals("no egg", parsed.food[0].note)
        assertEquals("cat", parsed.pets.single().species)
        assertEquals("Partner", parsed.relationships.single().kind)
        assertEquals("2024-03-01", parsed.timeline.single().date)
        assertEquals("Mother", parsed.family.single().relation)
        assertEquals("from university", parsed.friends.single().note)
        assertEquals(1, parsed.custom.size)
        assertEquals("Notes on first meeting", parsed.custom[0].title)
        assertEquals("We met at a cafe.", parsed.custom[0].text)
    }

    @Test
    fun anEmptyProfileAddsNoKeyAtAll() {
        assertNull(ContactProfileSerialization.serialize(null))
        assertNull(ContactProfileSerialization.serialize(ContactProfile()))
        assertNull(
            "rows with nothing typed in them do not count",
            ContactProfileSerialization.serialize(
                ContactProfile(interests = listOf(ContactTag(value = "   ")))
            ),
        )
    }

    @Test
    fun optionalFieldsAreOmittedRatherThanWrittenNull() {
        val body = requireNotNull(
            ContactProfileSerialization.serialize(ContactProfile(pets = listOf(ContactPet(name = "Ada"))))
        )
        val pet = body.getJSONArray("pets").getJSONObject(0)

        assertFalse(pet.has("species"))
        assertFalse(pet.has("note"))
        assertFalse(body.has("howWeMet"))
    }

    @Test
    fun anUnreadableEntryIsDroppedRatherThanFailingTheCard() {
        val raw = JSONObject(
            """{"@type":"SealbookProfile","version":"1.0",""" +
                """"pets":[{"species":"dog"},{"name":"Rex"}],""" +
                """"interests":["Sailing",null,""],"food":[{"polarity":"maybe","value":"Pie"}]}"""
        )
        val parsed = requireNotNull(ContactProfileSerialization.parse(raw))

        assertEquals("a pet with no name carries nothing", listOf("Rex"), parsed.pets.map { it.name })
        assertEquals(listOf("Sailing"), parsed.interests.map { it.value })
        assertEquals("an unknown polarity reads as a like", FoodPolarity.LIKE, parsed.food.single().polarity)
    }

    @Test
    fun theWebClientsCardKeepsItsProfileThroughAnEditHere() {
        // A card as `sealbook-web` writes it, profile and all.
        val stored = """{"@type":"Card","version":"1.0","name":{"full":"Ada Lovelace"},""" +
            """"sealbook:addressBookId":"00000000-0000-0000-0000-000000000001",""" +
            """"emails":{"e1":{"address":"ada@example.com"}},""" +
            """"sealbook:profile":{"@type":"SealbookProfile","version":"1.0",""" +
            """"howWeMet":"At the Analytical Engine","music":["Bach"],""" +
            """"pets":[{"name":"Charles","species":"cat"}]},""" +
            """"created":"2026-01-01T00:00:00Z","updated":"2026-01-01T00:00:00Z"}"""

        val contact = ContactSerialization.parseCard("obj-1", stored)
        assertEquals("At the Analytical Engine", contact.profile?.howWeMet)

        // An ordinary edit on this client, which never shows the profile.
        val rewritten = ContactSerialization.serializeCard(
            contact.toDraft().copy(name = "Ada Byron")
        )
        val out = JSONObject(rewritten)

        assertEquals("Ada Byron", out.getJSONObject("name").getString("full"))
        val profile = out.getJSONObject(CONTACT_PROFILE_PROP)
        assertEquals("At the Analytical Engine", profile.getString("howWeMet"))
        assertEquals("Charles", profile.getJSONArray("pets").getJSONObject(0).getString("name"))
    }

    @Test
    fun aVendorPropertyThisBuildDoesNotKnowSurvivesAnEdit() {
        val stored = """{"@type":"Card","version":"1.0","name":{"full":"Grace"},""" +
            """"sealbook:futureThing":{"keep":true},"preferredLanguages":{"en":{"pref":1}}}"""

        val contact = ContactSerialization.parseCard("obj-2", stored)
        val out = JSONObject(ContactSerialization.serializeCard(contact.toDraft()))

        assertTrue(out.getJSONObject("sealbook:futureThing").getBoolean("keep"))
        assertTrue("a standard property this build does not read is kept too", out.has("preferredLanguages"))
    }

    @Test
    fun anAddressBookRenameKeepsWhatElseWasStored() {
        val stored = """{"@type":"AddressBook","version":"1.0","name":"Old","icon":"briefcase"}"""
        val out = JSONObject(ContactSerialization.serializeAddressBook("New", stored))

        assertEquals("New", out.getString("name"))
        assertEquals("briefcase", out.getString("icon"))
    }

    @Test
    fun aCurrentRelationshipSuppressesEnd() {
        val profile = ContactProfile(
            relationships = listOf(
                ContactRelationship(name = "Sam", kind = "Partner", start = "2020", end = "2021", current = true),
            ),
        )
        val body = requireNotNull(ContactProfileSerialization.serialize(profile))
        val rel = body.getJSONArray("relationships").getJSONObject(0)

        assertTrue(rel.optBoolean("current", false))
        assertFalse("end must not be written for a current relationship", rel.has("end"))
    }

    @Test
    fun currentFieldRoundTrips() {
        val profile = ContactProfile(
            relationships = listOf(
                ContactRelationship(name = "Alex", kind = "Spouse", current = true),
                ContactRelationship(name = "Riley", kind = "Ex-partner", end = "2019"),
            ),
        )
        val parsed = requireNotNull(ContactProfileSerialization.parse(ContactProfileSerialization.serialize(profile)))

        assertEquals(true, parsed.relationships[0].current)
        assertNull(parsed.relationships[0].end)
        assertNull(parsed.relationships[1].current)
        assertEquals("2019", parsed.relationships[1].end)
    }

    @Test
    fun contactIdOnPersonRoundTrips() {
        val cid = "00000000-0000-0000-0000-000000000099"
        val profile = ContactProfile(
            family = listOf(ContactPerson(name = "Joan", relation = "Mother", contactId = cid)),
        )
        val parsed = requireNotNull(ContactProfileSerialization.parse(ContactProfileSerialization.serialize(profile)))

        assertEquals(cid, parsed.family.single().contactId)
    }

    @Test
    fun aCustomSectionWithNeitherTitleNorTextIsEmpty() {
        assertNull(
            ContactProfileSerialization.serialize(
                ContactProfile(custom = listOf(ContactCustomSection(title = "  ", text = ""))),
            ),
        )
    }

    @Test
    fun profileTextIsSearchable() {
        val haystack = ContactProfileSerialization.searchText(full)
        assertTrue(haystack.contains("Brighton"))
        assertTrue(haystack.contains("Ramen"))
        assertTrue(haystack.contains("Joan"))
        assertTrue(haystack.contains("cafe"))
    }

    @Test
    fun partialDatesFormatAtWhateverPrecisionTheyCarry() {
        val uk = java.util.Locale.UK
        assertEquals("2019", ContactProfileSerialization.formatPartialDate("2019", uk))
        assertEquals("June 2020", ContactProfileSerialization.formatPartialDate("2020-06", uk))
        assertEquals("1 March 2024", ContactProfileSerialization.formatPartialDate("2024-03-01", uk))
        assertEquals("March 1, 2024", ContactProfileSerialization.formatPartialDate("2024-03-01", java.util.Locale.US))
        assertEquals(
            "something a person typed is shown back verbatim",
            "whenever",
            ContactProfileSerialization.formatPartialDate("whenever"),
        )
    }

    @Test
    fun fieldDatesFollowTheRegionButStayIsoUnderneath() {
        assertEquals("21 Oct 2026", ContactProfileSerialization.formatFieldDate("2026-10-21", java.util.Locale.UK))
        assertEquals("Oct 21, 2026", ContactProfileSerialization.formatFieldDate("2026-10-21", java.util.Locale.US))
        assertEquals("21.10.2026", ContactProfileSerialization.formatFieldDate("2026-10-21", java.util.Locale.GERMANY))
        assertEquals("--05-21", ContactProfileSerialization.formatFieldDate("--05-21", java.util.Locale.UK))
    }

    @Test
    fun lifeEventsReadOldestFirstWithPartialDatesInTheirPlace() {
        val events = listOf(
            ContactLifeEvent(title = "Child", date = "2023"),
            ContactLifeEvent(title = "Undated"),
            ContactLifeEvent(title = "Job", date = "2018-09-02"),
            ContactLifeEvent(title = "Typed", date = "the summer after uni"),
            ContactLifeEvent(title = "Home", date = "2020-03"),
            ContactLifeEvent(title = "Graduated", date = "2023-02-03"),
        )
        assertEquals(
            listOf("Job", "Home", "Child", "Graduated", "Undated", "Typed"),
            ContactProfileSerialization.chronological(events).map { it.title },
        )
    }

    @Test
    fun lifeEventOrderAcceptsSingleDigitMonthsLikeTheWebClient() {
        assertEquals(20210300, ContactProfileSerialization.lifeEventOrder("2021-3"))
        assertEquals(20210309, ContactProfileSerialization.lifeEventOrder(" 2021-03-09 "))
        assertNull(ContactProfileSerialization.lifeEventOrder(""))
        assertNull(ContactProfileSerialization.lifeEventOrder(null))
    }

    @Test
    fun anOpenEndedRangeReadsAsPresent() {
        assertEquals("2019 - Present", ContactProfileSerialization.formatDateRange("2019", null))
        assertEquals("2019 - 2021", ContactProfileSerialization.formatDateRange("2019", "2021"))
        assertEquals("", ContactProfileSerialization.formatDateRange(null, null))
    }

    @Test
    fun aShortRangeAbbreviatesMonthsSoItFitsBesideAName() {
        val uk = java.util.Locale.UK
        assertEquals(
            "Feb 2023 - 2024",
            ContactProfileSerialization.formatDateRange("2023-02", "2024", uk, short = true),
        )
        assertEquals(
            "1 Feb 2023 - Present",
            ContactProfileSerialization.formatDateRange("2023-02-01", null, uk, short = true),
        )
        assertEquals("February 2023", ContactProfileSerialization.formatPartialDate("2023-02", uk))
    }

    @Test
    fun datePartsStoreAtWhateverPrecisionIsSet() {
        assertEquals("2021", DateParts("2021").stored)
        assertEquals("2021-03", DateParts("2021", "03").stored)
        assertEquals("2021-03-09", DateParts("2021", "03", "09").stored)
    }

    @Test
    fun aDayAndMonthAloneStoreOnlyWhereTheFieldAllowsIt() {
        assertEquals("--11-25", DateParts("", "11", "25").store(allowNoYear = true))
        assertEquals("--02-29", DateParts("", "02", "29").store(allowNoYear = true))
        assertEquals("", DateParts("", "11", "25").store(allowNoYear = false))
        assertEquals("", DateParts("", "11", "").store(allowNoYear = true))
        assertEquals("", DateParts("19", "11", "25").store(allowNoYear = true))
        assertEquals("1990-11-25", DateParts("1990", "11", "25").store(allowNoYear = true))
    }

    @Test
    fun aDateWithNoYearReadsBackAndIsShownInWords() {
        val p = ContactProfileSerialization
        assertEquals(DateParts("", "11", "25"), p.dateParts("--11-25"))
        assertEquals(DateParts("", "02", "29"), p.dateParts("--02-29"))
        for (bad in listOf("--13-01", "--02-30", "--1125", "11-25")) assertNull(bad, p.dateParts(bad))
        assertEquals("25 November", p.formatPartialDate("--11-25", java.util.Locale.UK))
        assertEquals("November 25", p.formatPartialDate("--11-25", java.util.Locale.US))
        assertEquals("--13-25", p.formatPartialDate("--13-25", java.util.Locale.UK))
    }

    @Test
    fun nothingIsStoredUntilTheYearIsComplete() {
        assertEquals("", DateParts("202", "09").stored)
        assertEquals("", DateParts("", "09", "01").stored)
    }

    @Test
    fun storedValuesSplitIntoPartsAndOthersDoNot() {
        assertEquals(DateParts("2019", "06", "12"), ContactProfileSerialization.dateParts("2019-06-12"))
        assertEquals(DateParts("1843"), ContactProfileSerialization.dateParts("1843"))
        assertNull(ContactProfileSerialization.dateParts("the summer of 2019"))
        assertNull(ContactProfileSerialization.dateParts(""))
    }

    @Test
    fun aDayIsDroppedWithItsMonthOrWhenTheMonthLacksIt() {
        val p = ContactProfileSerialization
        assertEquals(DateParts("2019"), p.normalize(DateParts("2019", "", "12")))
        assertEquals(DateParts("2023", "02"), p.normalize(DateParts("2023", "02", "31")))
        assertEquals(DateParts("2024", "02", "29"), p.normalize(DateParts("2024", "02", "29")))
        assertEquals(DateParts("2023", "02"), p.normalize(DateParts("2023", "02", "29")))
    }

    @Test
    fun februaryAllowsALeapDayBeforeTheYearIsTyped() {
        assertEquals(29, ContactProfileSerialization.daysIn("20", "02"))
        assertEquals(31, ContactProfileSerialization.daysIn("2023", ""))
    }

    @Test
    fun theSectionListMatchesTheWebClients() {
        assertEquals(
            listOf(
                "howWeMet", "interests", "food", "music", "pets",
                "relationships", "timeline", "family", "friends", "colleagues",
            ),
            ProfileSection.entries.map { it.key },
        )
    }
}
