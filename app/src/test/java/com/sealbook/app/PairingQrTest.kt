package com.sealbook.app

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.sealbook.app.ui.components.PAIR_QR_PREFIX
import com.sealbook.app.ui.components.pairingQrMatrix
import com.sealbook.app.ui.components.pairingWordsFromScan
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The pairing QR, drawn the way the joining screen draws it and read the way
 * the scanner reads it, against the code core made for the shared fixture.
 */
class PairingQrTest {

    private val started = JSONObject(SharedFixtures.read("pairing/handshake.json")).getJSONObject("started")

    @Test
    fun `a drawn pairing code scans back to the same words`() {
        val matrix = pairingQrMatrix(started.getString("qr_text"))
        // Four pixels to a module, as a camera sees a screen rather than a bitmap.
        val scale = 4
        val side = matrix.width * scale
        val pixels = IntArray(side * side) { index ->
            val x = (index % side) / scale
            val y = (index / side) / scale
            if (matrix.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        val read = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(side, side, pixels)))).text
        assertEquals(started.getString("qr_text"), read)
        assertEquals(started.getString("code"), pairingWordsFromScan(read))
    }

    @Test
    fun `typed words pass through the scan reading unchanged`() {
        assertEquals(started.getString("code"), pairingWordsFromScan("  ${started.getString("code")} "))
        assertEquals("abandon ability", pairingWordsFromScan("${PAIR_QR_PREFIX}ABANDON  ABILITY"))
    }
}
