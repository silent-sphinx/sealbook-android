package com.sealbook.app.ui.calendar

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val PAGE_DISTANCE_FRACTION = 0.25f
private val FLING_VELOCITY = 400.dp
private const val SLIDE_OUT_MS = 140
private const val SLIDE_IN_MS = 200

/**
 * Lets the content be dragged sideways and pages on release.
 *
 * A drag past a quarter of the width, or a fling, calls [onPage] with 1 for
 * a leftward swipe (forward) and -1 for a rightward one, sliding the old
 * page out and the new one in from the opposite edge. Content that scrolls
 * horizontally itself scrolls first; only the drag left over at its edge
 * moves the page.
 */
@Composable
fun HorizontalSwipePaging(
    onPage: (Long) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var offset by remember { mutableFloatStateOf(0f) }
    var settle by remember { mutableStateOf<Job?>(null) }
    val currentOnPage by rememberUpdatedState(onPage)
    val flingVelocity = with(LocalDensity.current) { FLING_VELOCITY.toPx() }

    BoxWithConstraints(modifier = modifier.clipToBounds()) {
        val width = constraints.maxWidth.toFloat()

        fun drag(delta: Float) {
            settle?.cancel()
            offset += delta
        }

        fun release(velocity: Float) {
            val direction = when {
                abs(velocity) > flingVelocity -> if (velocity < 0) 1L else -1L
                offset < -width * PAGE_DISTANCE_FRACTION -> 1L
                offset > width * PAGE_DISTANCE_FRACTION -> -1L
                else -> 0L
            }
            settle?.cancel()
            settle = scope.launch {
                if (direction == 0L) {
                    animate(offset, 0f, animationSpec = spring()) { value, _ -> offset = value }
                    return@launch
                }
                animate(offset, -direction * width, animationSpec = tween(SLIDE_OUT_MS)) { value, _ ->
                    offset = value
                }
                currentOnPage(direction)
                offset = direction * width
                animate(offset, 0f, animationSpec = tween(SLIDE_IN_MS)) { value, _ -> offset = value }
            }
        }

        val nested = remember(width) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (source != NestedScrollSource.UserInput || offset == 0f) return Offset.Zero
                    // A displaced page returns to rest before the content scrolls again.
                    val x = if (offset > 0f) available.x.coerceIn(-offset, 0f) else available.x.coerceIn(0f, -offset)
                    if (x == 0f) return Offset.Zero
                    drag(x)
                    return Offset(x, 0f)
                }

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (source != NestedScrollSource.UserInput || available.x == 0f) return Offset.Zero
                    drag(available.x)
                    return Offset(available.x, 0f)
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (offset == 0f) return Velocity.Zero
                    release(available.x)
                    return Velocity(available.x, 0f)
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(nested)
                .pointerInput(width) {
                    val tracker = VelocityTracker()
                    detectHorizontalDragGestures(
                        onDragStart = {
                            settle?.cancel()
                            tracker.resetTracking()
                        },
                        onHorizontalDrag = { change, delta ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            drag(delta)
                        },
                        onDragCancel = { release(0f) },
                        onDragEnd = { release(tracker.calculateVelocity().x) },
                    )
                },
        ) {
            Box(modifier = Modifier.fillMaxSize().graphicsLayer { translationX = offset }) {
                content()
            }
        }
    }
}
