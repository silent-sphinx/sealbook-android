package com.sealbook.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/**
 * Limits how far the system font size scales [content].
 *
 * Dense chrome, such as the tab bar, segmented rows and the month grid, has
 * fixed-height cells that would clip or wrap mid-word at the largest settings.
 * Reading content is left alone so the setting still does its job there.
 */
@Composable
fun CappedFontScale(max: Float = 1.3f, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val capped = Density(density.density, density.fontScale.coerceAtMost(max))
    CompositionLocalProvider(LocalDensity provides capped, content = content)
}
