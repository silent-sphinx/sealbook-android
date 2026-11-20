package com.sealbook.app

import com.sealbook.app.data.export.AccountExport
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.VaultExport
import com.sealbook.app.data.model.VaultObject
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.CoreExportAccount
import uniffi.sealbook_core.CoreExportObject
import uniffi.sealbook_core.accountExportFilename
import uniffi.sealbook_core.accountExportParse
import uniffi.sealbook_core.accountExportWrite

/**
 * The shared account export fixture, through the same core the CLI and the web
 * client run. Held to the same document as `sealbook-core/tests/account_export.rs`
 * and `sealbook-web/src/lib/accountExport.test.ts`.
 */
class AccountExportTest {

    private val fixture = JSONObject(SharedFixtures.read("payloads/account_export.json"))

    private fun each(array: JSONArray): List<JSONObject> =
        (0 until array.length()).map { array.getJSONObject(it) }

    @Test
    fun everyWriteCaseProducesTheFixtureDocument() {
        for (case in each(fixture.getJSONArray("writes"))) {
            val account = case.getJSONObject("account")
            val objects = each(case.getJSONArray("objects")).map {
                CoreExportObject(it.getString("id"), it.getString("content_type"), it.getString("payload"))
            }
            val document = accountExportWrite(
                CoreExportAccount(
                    account.getString("server"),
                    account.getString("username"),
                    account.getString("account_id"),
                    account.getString("collection_id"),
                    account.getString("device_id"),
                ),
                objects,
                case.getInt("unreadable").toUInt(),
                case.getString("exported_at"),
            )
            assertEquals(case.getString("name"), case.getString("document"), document)
        }
    }

    @Test
    fun everyReadCaseIsTakenOrRefusedAsTheFixtureSays() {
        for (case in each(fixture.getJSONArray("reads"))) {
            val name = case.getString("name")
            if (!case.isNull("error")) {
                val thrown = runCatching { accountExportParse(case.getString("document")) }
                    .exceptionOrNull()
                assertTrue(name, thrown is CoreException.Malformed)
                assertEquals(name, case.getString("error"), (thrown as CoreException.Malformed).detail)
                continue
            }
            val expected = case.getJSONObject("imported")
            val actual = accountExportParse(case.getString("document"))
            assertEquals(name, expected.getString("source"), actual.source)
            assertEquals(name, expected.getInt("unreadable").toUInt(), actual.unreadable)
            val expectedObjects = each(expected.getJSONArray("objects"))
            assertEquals(name, expectedObjects.size, actual.objects.size)
            expectedObjects.zip(actual.objects).forEach { (want, got) ->
                assertEquals(name, want.getString("id"), got.id)
                assertEquals(name, want.getString("content_type"), got.contentType)
                assertEquals(name, want.getString("payload"), got.payload)
            }
        }
    }

    @Test
    fun everyFilenameIsTheFixtureFilename() {
        for (case in each(fixture.getJSONArray("filenames"))) {
            assertEquals(
                case.getString("filename"),
                accountExportFilename(case.getString("username"), case.getString("day")),
            )
        }
    }

    private val state = DeviceState(
        server = "https://vault.example.com",
        username = "ada",
        accountId = "11111111-1111-4111-8111-111111111111",
        collectionId = "22222222-2222-4222-8222-222222222222",
        deviceId = "33333333-3333-4333-8333-333333333333",
        hpkeSk = "hpke",
        mldsaSeed = "mldsa",
        ed25519Sk = "ed",
    )

    private val vault = VaultExport(
        objects = listOf(
            VaultObject("0b9d4a52-1d6f-4c33-9a3e-5f8f3b1a7c01", "application/sealbook.note+json", """{"@type":"Note"}"""),
            VaultObject("7c1e6f20-84aa-4d6d-b0f4-2a9c5e3d8b02", "text/plain", "just text"),
        ),
        unreadable = 2,
    )

    @Test
    fun theHostPassesTheDeviceAndTheVaultThroughUnchanged() {
        val root = JSONObject(AccountExport.build(state, vault, "2026-10-10T00:00:00Z"))

        assertEquals("ada", root.getJSONObject("account").getString("username"))
        assertEquals(state.collectionId, root.getJSONObject("account").getString("collectionId"))
        assertEquals(2, root.getInt("unreadable"))
        assertEquals(2, root.getInt("objectCount"))
        val text = root.getJSONArray("objects").getJSONObject(1)
        assertEquals("just text", text.getString("text"))
        assertFalse(text.has("payload"))
    }

    @Test
    fun anExportReadsBackAsTheObjectsItWasBuiltFrom() {
        val restore = AccountExport.parse(AccountExport.build(state, vault, "2026-10-10T00:00:00Z"))
        assertEquals("ada at https://vault.example.com", restore.source)
        assertEquals(2, restore.unreadable)
        // Read back through core, which moves a 1.0 payload to the current schema.
        assertEquals(
            listOf(
                Triple(vault.objects[0].id, vault.objects[0].contentType, """{"@type":"Note","version":"1.1"}"""),
                Triple(vault.objects[1].id, vault.objects[1].contentType, vault.objects[1].payload),
            ),
            restore.objects.map { Triple(it.id, it.contentType, it.payload) },
        )
    }

    @Test
    fun aFileThatCannotBeRestoredSaysWhy() {
        val newer = """{"@type":"SealbookAccountExport","version":"2.0","objects":[]}"""
        val thrown = runCatching { AccountExport.parse(newer) }.exceptionOrNull()
        assertTrue(thrown is IllegalArgumentException)
        assertTrue(thrown!!.message!!.isNotBlank())
    }

    @Test
    fun theGeneratedFileNamesTheAccountAndIsJson() {
        val data = AccountExport.generate(state, vault)
        assertTrue(data.filename.startsWith("sealbook-account-ada-"))
        assertEquals("application/json", data.mime)
        assertEquals(2, JSONObject(data.data).getInt("objectCount"))
    }
}
