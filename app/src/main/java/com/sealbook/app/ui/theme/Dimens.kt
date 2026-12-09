package com.sealbook.app.ui.theme

import androidx.compose.ui.unit.dp

/** Spacing steps. Prefer these to a literal so a screen cannot drift by a dp. */
object Space {
    val Xs = 4.dp
    val Sm = 8.dp
    val Md = 12.dp
    val Lg = 16.dp
    val Xl = 20.dp
    val Xxl = 24.dp

    /** The horizontal inset every screen's content shares. */
    val Gutter = 16.dp
}

/** Glyph sizes: inline with text, in a control, and standalone. */
object IconSize {
    val Sm = 16.dp
    val Md = 20.dp
    val Lg = 24.dp
}

/** Control heights, and the minimum area a finger can hit whatever the control looks like. */
object Control {
    val Compact = 28.dp
    val Regular = 32.dp
    val Large = 40.dp
    val TouchTarget = 48.dp

    /** The title row of every screen's header. */
    val TopBar = 56.dp
}
