package com.sealbook.app.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.AccentDim
import com.sealbook.app.ui.theme.Control

/**
 * The signed-in backdrop: pools of accent behind the top of the screen, after
 * desktop's `glow.slint`. Desktop's third pool sits at the bottom edge; here the
 * bottom bar is there, so it is left out.
 */
@Composable
fun AmbientGlow(modifier: Modifier = Modifier) {
    val accent = Accent
    val dim = AccentDim
    Spacer(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                // The pools sit towards the corners, so a band carries colour into the middle of the top bar.
                val band = (Control.TopBar * 3).toPx().coerceAtMost(size.height)
                drawRect(
                    brush = Brush.verticalGradient(listOf(accent.copy(alpha = 0.14f), Color.Transparent), endY = band),
                    size = Size(size.width, band),
                )
                orb(accent.copy(alpha = 0.18f), diameter = size.width * 0.7f, center = Offset(size.width * 0.12f, 0f))
                orb(dim.copy(alpha = 0.12f), diameter = size.width * 0.6f, center = Offset(size.width * 0.92f, size.height * 0.08f))
            },
    )
}

/** A soft disc of colour that fades to nothing at 70% of its radius. */
private fun DrawScope.orb(tint: Color, diameter: Float, center: Offset) {
    val radius = diameter / 2
    drawCircle(
        brush = Brush.radialGradient(0f to tint, 0.7f to tint.copy(alpha = 0f), center = center, radius = radius),
        radius = radius,
        center = center,
    )
}
