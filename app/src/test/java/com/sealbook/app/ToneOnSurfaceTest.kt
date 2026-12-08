package com.sealbook.app

import androidx.compose.ui.graphics.Color
import com.sealbook.app.ui.theme.contrast
import com.sealbook.app.ui.theme.toneOnSurface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The cases of desktop's `light_tones_are_darkened_until_they_stand_out_and_dark_ones_are_untouched`. */
class ToneOnSurfaceTest {
    private val page = Color(0xFFF4F4F2)

    @Test
    fun darkToneIsUntouched() {
        val pastel = Color(0xFF7AA2F7)
        assertEquals(pastel, toneOnSurface(pastel, dark = true))
    }

    @Test
    fun lightPastelIsDarkenedUntilItStandsOut() {
        val pastel = Color(0xFF7AA2F7)
        assertTrue(contrast(pastel, page) < 3.0)
        val light = toneOnSurface(pastel, dark = false)
        assertTrue(contrast(light, page) >= 3.0)
        // Same hue family: blue stays the strongest channel.
        assertTrue(light.blue > light.red && light.blue > light.green)
    }

    @Test
    fun aStrongToneIsLeftAlone() {
        val strong = Color(0xFF204090)
        assertEquals(strong, toneOnSurface(strong, dark = false))
    }

    @Test
    fun whiteIsDarkenedToAReadableGrey() {
        assertTrue(contrast(toneOnSurface(Color.White, dark = false), page) >= 3.0)
    }
}
