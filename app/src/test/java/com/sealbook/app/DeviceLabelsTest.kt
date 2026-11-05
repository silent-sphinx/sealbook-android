package com.sealbook.app

import com.sealbook.app.data.devices.DeviceLabels
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.model.VaultObject
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import uniffi.sealbook_core.CoreDeviceKind
import uniffi.sealbook_core.CoreDeviceLabelObject
import uniffi.sealbook_core.androidModelName
import uniffi.sealbook_core.deviceLabelEnsure
import uniffi.sealbook_core.deviceLabelRename

/**
 * The shared device fixture, through the same core the CLI and the web client
 * run. Held to `sealbook-core/tests/devices.rs` and
 * `sealbook-web/src/lib/devicesParity.test.ts`.
 */
class DeviceLabelsTest {

    private val fixture = JSONObject(SharedFixtures.read("payloads/devices.json"))

    private fun rows(name: String): List<JSONObject> {
        val array = fixture.getJSONArray(name)
        return (0 until array.length()).map { array.getJSONObject(it) }
    }

    private fun labels(array: JSONArray): List<CoreDeviceLabelObject> =
        (0 until array.length()).map {
            val label = array.getJSONObject(it)
            CoreDeviceLabelObject(label.getString("object_id"), label.getString("payload"))
        }

    private fun strings(array: JSONArray): List<String> = (0 until array.length()).map { array.getString(it) }

    private fun kind(wire: String) = CoreDeviceKind.valueOf(wire.uppercase())

    private fun sessionFor(deviceId: String) = Session(
        state = DeviceState(
            server = "https://vault.invalid",
            username = "ada",
            accountId = "a",
            collectionId = "c",
            deviceId = deviceId,
            kdfSalt = "",
            mldsaSeed = "",
            ed25519Sk = "",
            hpkeSk = "",
        ),
        collectionKey = "",
        token = "",
    )

    @Test
    fun theConstantsThisClientMirrorsAreCores() {
        val constants = fixture.getJSONObject("constants")
        assertEquals(constants.getString("content_type"), DeviceLabels.CONTENT_TYPE)
        assertEquals(constants.getInt("max_name_chars"), DeviceLabels.MAX_NAME_CHARS)
    }

    @Test
    fun aPhoneIsNamedByMakeAndModel() {
        for (row in rows("android_models")) {
            assertEquals(row.getString("named"), androidModelName(row.getString("manufacturer"), row.getString("model")))
        }
    }

    @Test
    fun everyWriteAgrees() {
        for (row in rows("writes")) {
            val stored = labels(row.getJSONArray("labels"))
            val deviceId = row.getString("device_id")
            val written = if (row.isNull("rename")) {
                deviceLabelEnsure(stored, deviceId, kind(row.getString("kind")), row.getString("platform"))
            } else {
                deviceLabelRename(stored, deviceId, row.getString("rename"))
            }
            val expected = if (row.isNull("payload")) null else row.getString("payload")
            assertEquals(row.getString("case"), expected, written?.payload)
            assertEquals(row.getString("case"), row.getBoolean("reused_object"), stored.any { it.objectId == written?.objectId })
        }
    }

    @Test
    fun everyListingAgrees() {
        for (row in rows("entries")) {
            val objects = labels(row.getJSONArray("labels")).map {
                VaultObject(id = it.objectId, contentType = DeviceLabels.CONTENT_TYPE, payload = it.payload)
            }
            val roster = strings(row.getJSONArray("roster"))
            val entries = DeviceLabels.entries(sessionFor(row.getString("current")), roster, objects)
            val expected = row.getJSONArray("entries")
            assertEquals(row.getString("case"), expected.length(), entries.size)
            entries.forEachIndexed { index, entry ->
                val want = expected.getJSONObject(index)
                assertEquals(want.getString("device_id"), entry.deviceId)
                assertEquals(want.getString("name"), entry.name)
                assertEquals(want.getString("detail"), entry.detail)
                assertEquals(kind(want.getString("kind")), entry.kind)
                assertEquals(want.getBoolean("is_current"), entry.isCurrent)
                assertEquals(want.optJSONObject("label")?.getString("object_id"), entry.label?.objectId)
            }
            assertEquals(strings(row.getJSONArray("stale")), DeviceLabels.stale(roster, objects))
        }
    }

    @Test
    fun onlyDeviceLabelObjectsAreReadAsLabels() {
        val label = rows("entries").first().getJSONArray("labels").getJSONObject(0)
        val objects = listOf(
            VaultObject(id = "note", contentType = "application/sealbook.note+json", payload = "{}"),
            VaultObject(id = label.getString("object_id"), contentType = DeviceLabels.CONTENT_TYPE, payload = label.getString("payload")),
        )
        assertEquals(listOf(label.getString("object_id")), DeviceLabels.labelsOf(objects).map { it.objectId })
    }

    @Test
    fun aLabelThatAlreadySaysWhatThisPhoneIsIsNotRewritten() {
        val session = sessionFor("5ea1b00c-0000-4000-8000-000000000001")
        val first = DeviceLabels.ensure(session, emptyList(), platform = "Google Pixel 8a")!!
        val objects = listOf(VaultObject(id = first.objectId, contentType = DeviceLabels.CONTENT_TYPE, payload = first.payload))
        assertNull(DeviceLabels.ensure(session, objects, platform = "Google Pixel 8a"))
        assertEquals("Android device · Google Pixel 8a", DeviceLabels.entries(session, listOf(session.state.deviceId), objects).single().detail)
    }
}
