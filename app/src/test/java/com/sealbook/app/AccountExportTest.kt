package com.sealbook.app

import com.sealbook.app.data.export.AccountExport
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.VaultExport
import com.sealbook.app.data.model.VaultObject
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AccountExportTest {

    private val state = DeviceState(
        server = "https://vault.example.com",
        username = "ada",
        accountId = "acct-1",
        collectionId = "coll-1",
        deviceId = "dev-1",
        kdfSalt = "salt",
        hpkeSk = "hpke",
        mldsaSeed = "mldsa",
        ed25519Sk = "ed",
    )

    private val vault = VaultExport(
        objects = listOf(
            VaultObject("obj-b", "application/sealbook.note+json", """{"@type":"Note","title":"B"}"""),
            VaultObject("obj-a", "application/jscontact+json", """{"@type":"Card","name":{"full":"Ada"}}"""),
            VaultObject("obj-c", "application/sealbook.note+json", """{"@type":"Note","title":"C"}"""),
        ),
        unreadable = 0,
    )

    @Test
    fun theBundleCarriesTheTypeAndVersionTheOtherClientsWrite() {
        val root = AccountExport.build(state, vault, "2026-10-10T00:00:00Z")

        assertEquals("SealbookAccountExport", root.getString("@type"))
        assertEquals("1.0", root.getString("version"))
        assertEquals("2026-10-10T00:00:00Z", root.getString("exportedAt"))
        assertEquals(3, root.getInt("objectCount"))

        val account = root.getJSONObject("account")
        assertEquals("ada", account.getString("username"))
        assertEquals("coll-1", account.getString("collectionId"))
        assertEquals("dev-1", account.getString("deviceId"))
    }

    @Test
    fun objectsSortByContentTypeThenIdSoTwoExportsMatch() {
        val objects = AccountExport.build(state, vault).getJSONArray("objects")
        val ids = (0 until objects.length()).map { objects.getJSONObject(it).getString("id") }

        assertEquals(listOf("obj-a", "obj-b", "obj-c"), ids)
    }

    @Test
    fun payloadsGoOutAsStoredRatherThanAsFieldsAViewReads() {
        val objects = AccountExport.build(state, vault).getJSONArray("objects")
        val card = (0 until objects.length())
            .map { objects.getJSONObject(it) }
            .first { it.getString("id") == "obj-a" }

        assertEquals("Ada", card.getJSONObject("payload").getJSONObject("name").getString("full"))
    }

    @Test
    fun anObjectThatIsNotJsonIsKeptAsTextRatherThanDropped() {
        val odd = VaultExport(
            objects = listOf(VaultObject("obj-x", "text/plain", "just text")),
            unreadable = 0,
        )
        val row = AccountExport.build(state, odd).getJSONArray("objects").getJSONObject(0)

        assertFalse(row.has("payload"))
        assertEquals("just text", row.getString("text"))
    }

    @Test
    fun unreadableObjectsAreCountedOnlyWhenThereAreSome() {
        assertFalse(AccountExport.build(state, vault).has("unreadable"))

        val partial = AccountExport.build(state, vault.copy(unreadable = 2))
        assertEquals(2, partial.getInt("unreadable"))
    }

    @Test
    fun theFilenameCarriesTheAccountAndTheDay() {
        assertEquals(
            "sealbook-account-ada-lovelace-2026-10-10.json",
            AccountExport.filename("Ada Lovelace!", "2026-10-10"),
        )
        assertEquals(
            "a username with nothing usable still produces a filename",
            "sealbook-account-export-2026-10-10.json",
            AccountExport.filename("!!!", "2026-10-10"),
        )
    }

    @Test
    fun theGeneratedFileIsReadableJson() {
        val data = AccountExport.generate(state, vault)
        assertTrue(data.filename.startsWith("sealbook-account-ada-"))
        assertEquals("application/json", data.mime)
        assertEquals(3, JSONObject(data.data).getInt("objectCount"))
    }
}
