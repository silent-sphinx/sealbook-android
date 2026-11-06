package com.sealbook.app

import com.sealbook.app.data.model.VaultObject
import com.sealbook.app.data.payload.KINDS_BY_CONTENT_TYPE
import com.sealbook.app.data.payload.kindOf
import com.sealbook.app.data.repository.ParseMemo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import uniffi.sealbook_core.CorePayloadKind
import uniffi.sealbook_core.payloadKind

class PayloadKindsTest {

    @Test
    fun theLocalTableAgreesWithCoreForEveryContentType() {
        for ((contentType, kind) in KINDS_BY_CONTENT_TYPE) {
            assertEquals(contentType, payloadKind(contentType, "{}"), kind)
        }
    }

    @Test
    fun theContentTypeWinsOverTheTypeInThePayload() {
        val note = """{"@type":"Note"}"""
        assertEquals(payloadKind(KINDS_BY_CONTENT_TYPE.keys.first(), note), kindOf(KINDS_BY_CONTENT_TYPE.keys.first(), note))
    }

    @Test
    fun anUnknownContentTypeFallsBackToCore() {
        assertEquals(CorePayloadKind.NOTE, kindOf("", """{"@type":"Note"}"""))
        assertEquals(CorePayloadKind.CONTACT, kindOf("", """{"name":{"full":"A"}}"""))
        assertEquals(CorePayloadKind.UNKNOWN, kindOf("", "{}"))
    }

    @Test
    fun aMemoReparsesOnlyWhenThePayloadChanges() {
        val memo = ParseMemo()
        val first = VaultObject("a", "t", "one")
        val parsed = memo.of("k", first) { Any() }
        assertSame(parsed, memo.of("k", first.copy(payload = String("one".toCharArray()))) { Any() })
        assertNotSame(parsed, memo.of("k", first.copy(payload = "two")) { Any() })
        assertNotSame(memo.of("k", first) { Any() }, memo.of("other", first) { Any() })
    }

    @Test
    fun aMemoForgetsObjectsNoLongerListed() {
        val memo = ParseMemo()
        val kept = VaultObject("a", "t", "one")
        val gone = VaultObject("b", "t", "one")
        val keptParse = memo.of("k", kept) { Any() }
        val goneParse = memo.of("k", gone) { Any() }
        memo.retain(listOf(kept))
        assertSame(keptParse, memo.of("k", kept) { Any() })
        assertNotSame(goneParse, memo.of("k", gone) { Any() })
    }
}
