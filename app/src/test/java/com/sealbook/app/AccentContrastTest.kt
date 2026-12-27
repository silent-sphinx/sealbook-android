package com.sealbook.app

import androidx.compose.ui.graphics.compositeOver
import com.sealbook.app.data.model.AccentKey
import com.sealbook.app.data.model.DEFAULT_ACCENT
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

    @Test
    fun noticesAreReadableOnTheirOwnTint() {
        for (colors in listOf(darkColors(DEFAULT_ACCENT), lightColors(DEFAULT_ACCENT))) {
            val tones = mapOf("info" to colors.info, "success" to colors.success, "warning" to colors.warning, "danger" to colors.danger)
            for ((name, tone) in tones) {
                for (under in listOf(colors.background, colors.panel)) {
                    val tint = tone.copy(alpha = 0.14f).compositeOver(under)
                    val text = contrast(colors.text, tint)
                    val icon = contrast(tone, tint)
                    assertTrue("Text on $name (dark: ${colors.isDark}) is $text", text >= 4.5)
                    assertTrue("The $name icon (dark: ${colors.isDark}) is $icon", icon >= 3.0)
                }
            }
        }
    }
}
