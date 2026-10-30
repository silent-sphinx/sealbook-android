package com.sealbook.app

import androidx.compose.ui.graphics.toArgb
import com.sealbook.app.data.model.AccentKey
import com.sealbook.app.data.model.DEFAULT_ACCENT
import com.sealbook.app.ui.theme.Background
import com.sealbook.app.ui.theme.Danger
import com.sealbook.app.ui.theme.Elevated
import com.sealbook.app.ui.theme.Line
import com.sealbook.app.ui.theme.LineLight
import com.sealbook.app.ui.theme.Panel
import com.sealbook.app.ui.theme.Surface
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class TokensParityTest {
    private val tokens = JSONObject(SharedFixtures.read("design/tokens.json"))

    private fun argb(hex: String): Int = (0xFF000000L or hex.removePrefix("#").toLong(16)).toInt()

    @Test
    fun theme_colors_match_the_fixture() {
        val colors = tokens.getJSONObject("colors")
        val ours = mapOf(
            "bg" to Background,
            "panel" to Panel,
            "surface" to Surface,
            "elevated" to Elevated,
            "line" to Line,
            "line_light" to LineLight,
            "text" to TextPrimary,
            "mute" to TextMuted,
            "danger" to Danger,
        )
        assertEquals(colors.keys().asSequence().toSet(), ours.keys)
        for ((name, color) in ours) {
            assertEquals(name, argb(colors.getString(name)), color.toArgb())
        }
    }

    @Test
    fun accents_match_the_fixture() {
        val accents = tokens.getJSONObject("accents")
        assertEquals(accents.keys().asSequence().toSet(), AccentKey.entries.map { it.key }.toSet())
        for (accent in AccentKey.entries) {
            val pair = accents.getJSONObject(accent.key)
            assertEquals(accent.key, argb(pair.getString("base")), accent.base.toInt())
            assertEquals(accent.key, argb(pair.getString("dim")), accent.dim.toInt())
        }
        assertEquals(tokens.getString("default_accent"), DEFAULT_ACCENT.key)
    }
}
