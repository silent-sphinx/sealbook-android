package com.sealbook.app.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset

/** Lets content run out through what is around it, such as a row that reaches the edges of the screen. */
fun Modifier.outset(start: Dp = 0.dp, end: Dp = 0.dp, bottom: Dp = 0.dp): Modifier = layout { measurable, constraints ->
    val before = start.roundToPx()
    val extra = before + end.roundToPx()
    val placeable = measurable.measure(constraints.offset(horizontal = extra))
    layout(placeable.width - extra, placeable.height - bottom.roundToPx()) { placeable.place(-before, 0) }
}
