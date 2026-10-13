package com.sealbook.app

import com.sealbook.app.data.payload.PAYLOAD_SCHEMA_VERSION
import com.sealbook.app.data.payload.mergePayload
import com.sealbook.app.data.payload.payloadSchemaReadable
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/**
 * The rule that keeps this client from destroying a field a newer one wrote.
 * Mirrors `sealbook-web/src/lib/payload.test.ts`.
 */
class PayloadMergeTest {

    private val owned = listOf("@type", "version", "title")

    private fun merged(previous: String?, fields: JSONObject) =
        JSONObject(mergePayload(previous, fields, owned))

    @Test
    fun carriesAFieldThisBuildDoesNotOwn() {
        val previous = """{"@type":"Note","title":"old","futureField":{"a":1}}"""
        val out = merged(previous, JSONObject().apply {
            put("@type", "Note")
            put("title", "new")
        })

        assertEquals("new", out.getString("title"))
        assertEquals(1, out.getJSONObject("futureField").getInt("a"))
    }

    @Test
    fun doesNotResurrectAnOwnedFieldTheUserCleared() {
        val previous = """{"@type":"Note","title":"old"}"""
        val out = merged(previous, JSONObject().apply { put("@type", "Note") })

        assertFalse("a cleared owned field must not come back", out.has("title"))
    }

    @Test
    fun anUnreadablePreviousPayloadIsIgnoredRatherThanFailing() {
        for (previous in listOf(null, "", "not json", "[1,2]", "null")) {
            val out = merged(previous, JSONObject().apply { put("title", "a") })
            assertEquals("a", out.getString("title"))
            assertEquals(1, out.length())
        }
    }

    @Test
    fun schemaReadabilityFollowsTheMajorVersion() {
        assertTrue(payloadSchemaReadable(null))
        assertTrue(payloadSchemaReadable("1.0"))
        assertTrue(payloadSchemaReadable("1.9"))
        assertTrue(payloadSchemaReadable("0.4"))
        assertTrue("an unparsable version degrades rather than refusing", payloadSchemaReadable("rubbish"))
        assertFalse("a newer major may have changed a field's meaning", payloadSchemaReadable("2.0"))
    }

    @Test
    fun theVersionMatchesTheProtocolCrate() {
        assertEquals("1.0", PAYLOAD_SCHEMA_VERSION)
    }
}
