package com.sealbook.app

import com.sealbook.app.data.api.devicesJson
import com.sealbook.app.data.api.rosterDevices
import com.sealbook.app.data.api.rosterKeyEpoch
import com.sealbook.app.data.api.rosterPhraseKeys
import com.sealbook.app.data.api.rosterSeq
import com.sealbook.app.data.model.DevicePublic
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The roster is this client's only account of which devices exist, so the field
 * names it is read and written under are a protocol contract.
 *
 * Worth a test of its own because nothing else catches a misspelling: a key the
 * server does not recognise seals a roster listing a device nobody can sign for,
 * and a key this client does not recognise drops a device from the set it wraps
 * the collection key for. Both fail far from the typo.
 */
class RosterWireTest {

    private val served = """
        {
          "roster_seq": 9,
          "key_epoch": 3,
          "devices": [
            {
              "device_id": "11111111-2222-3333-4444-555555555555",
              "mldsa_pk": "bWxkc2E",
              "ed25519_pk": "ZWQyNTUxOQ",
              "xwing_hpke_pk": "eHdpbmc"
            },
            {
              "device_id": "66666666-7777-8888-9999-aaaaaaaaaaaa",
              "mldsa_pk": "bWxkc2Et",
              "ed25519_pk": "ZWQyNTUxOS0",
              "xwing_hpke_pk": "eHdpbmct"
            }
          ],
          "phrase_mldsa_pk": "cGhyYXNlLW1sZHNh",
          "phrase_ed25519_pk": "cGhyYXNlLWVkMjU1MTk",
          "signer": { "device": { "device_id": "11111111-2222-3333-4444-555555555555" } },
          "signature": { "mldsa": "c2ln", "ed25519": "c2ln" },
          "mac": "bWFj"
        }
    """.trimIndent()

    @Test
    fun aServedRosterIsReadAsTheDeviceSetItLists() {
        val devices = rosterDevices(served)
        assertEquals(2, devices.size)
        assertEquals("11111111-2222-3333-4444-555555555555", devices[0].deviceId)
        assertEquals("bWxkc2E", devices[0].mldsaPk)
        assertEquals("ZWQyNTUxOQ", devices[0].ed25519Pk)
        assertEquals("eHdpbmc", devices[0].xwingHpkePk)
        assertEquals(9uL, rosterSeq(served))
        assertEquals(3uL, rosterKeyEpoch(served))
        assertEquals("cGhyYXNlLW1sZHNh" to "cGhyYXNlLWVkMjU1MTk", rosterPhraseKeys(served))
    }

    /**
     * The shape a roster is sealed under, which has to be the one the server reads
     * back. Checked as keys rather than as a string, since the order is not part of
     * the contract and the names are.
     */
    @Test
    fun devicesAreSealedUnderTheNamesTheServerReadsThemBy() {
        val device = DevicePublic(
            deviceId = "66666666-7777-8888-9999-aaaaaaaaaaaa",
            mldsaPk = "bWxkc2Et",
            ed25519Pk = "ZWQyNTUxOS0",
            xwingHpkePk = "eHdpbmct",
        )
        val sealed = JSONObject("{\"devices\":${devicesJson(listOf(device))}}")
        val wire = sealed.getJSONArray("devices").getJSONObject(0)
        assertEquals(
            setOf("device_id", "mldsa_pk", "ed25519_pk", "xwing_hpke_pk"),
            wire.keys().asSequence().toSet(),
        )
        // And a roster written this way reads back as the device it was given.
        assertEquals(listOf(device), rosterDevices(sealed.toString()))
    }
}
