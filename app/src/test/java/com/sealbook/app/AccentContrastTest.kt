package com.sealbook.app

import com.sealbook.app.data.model.AccentKey
import com.sealbook.app.ui.theme.contrast
import com.sealbook.app.ui.theme.darkColors
import com.sealbook.app.ui.theme.lightColors
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every accent stays readable in both themes: as a control on the page, and with text on it. */
class AccentContrastTest {

    @Test
    fun accentsStandOutFromThePage() {
        for (accent in AccentKey.entries) {
            for (colors in listOf(darkColors(accent), lightColors(accent))) {
                val ratio = contrast(colors.accent, colors.background)
                assertTrue("${accent.label} on ${if (colors.isDark) "dark" else "light"} is $ratio", ratio >= 3.0)
            }
        }
    }

    @Test
    fun textOnAnAccentButtonIsReadable() {
        for (accent in AccentKey.entries) {
            for (colors in listOf(darkColors(accent), lightColors(accent))) {
                val ratio = contrast(colors.onAccent, colors.accent)
                assertTrue("Text on ${accent.label} (${if (colors.isDark) "dark" else "light"}) is $ratio", ratio >= 4.5)
            }
        }
    }
}
