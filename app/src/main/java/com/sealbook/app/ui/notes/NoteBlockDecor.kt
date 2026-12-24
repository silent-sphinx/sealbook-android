package com.sealbook.app.ui.notes

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.note.MarkdownHighlight.Kind
import com.sealbook.app.data.note.MarkdownHighlight.Span

/**
 * Draws what a coloured character cannot: the quote's bar, the code block's
 * box, the rule, bullet discs and task checkboxes. All of it sits behind the
 * text, which keeps its own characters (some drawn transparent), so the field
 * still edits plain markdown.
 */
internal fun Modifier.noteBlockDecor(
    layout: () -> TextLayoutResult?,
    spans: () -> List<Span>,
    palette: MarkdownPalette,
): Modifier = drawBehind {
    val result = layout() ?: return@drawBehind
    val length = result.layoutInput.text.length
    val all = spans().filter { it.start <= length }
    if (all.isEmpty()) return@drawBehind

    fun lineTop(offset: Int) = result.getLineTop(result.getLineForOffset(offset.coerceIn(0, length)))
    fun lineBottom(offset: Int) = result.getLineBottom(result.getLineForOffset(offset.coerceIn(0, length)))

    // Consecutive lines of one kind are one block: a quote or code block that
    // spans lines is a single bar or box.
    fun groups(vararg kinds: Kind): List<Pair<Int, Int>> {
        val out = mutableListOf<Pair<Int, Int>>()
        var from = -1
        var to = -1
        for (span in all.filter { it.kind in kinds }) {
            if (from >= 0 && span.start <= to + 1) {
                to = span.end
            } else {
                if (from >= 0) out += from to to
                from = span.start
                to = span.end
            }
        }
        if (from >= 0) out += from to to
        return out
    }

    // How far a code block's box and a quote's bar sit out in the page margin.
    val spill = 10.dp.toPx()
    for ((from, to) in groups(Kind.CODE_FENCE, Kind.CODE_BLOCK)) {
        val top = lineTop(from)
        val bottom = lineBottom(to.coerceAtLeast(from))
        val box = Rect(-spill, top, size.width + spill, bottom)
        drawRoundRect(palette.surface, box.topLeft, box.size, CornerRadius(8.dp.toPx()))
        drawRoundRect(palette.line, box.topLeft, box.size, CornerRadius(8.dp.toPx()), style = Stroke(1.dp.toPx()))
    }

    for ((from, to) in groups(Kind.QUOTE)) {
        val width = 2.dp.toPx()
        drawRoundRect(
            palette.accentDim,
            Offset(-spill, lineTop(from)),
            Size(width, lineBottom(to.coerceAtLeast(from)) - lineTop(from)),
            CornerRadius(width / 2),
        )
    }

    for (span in all) {
        when (span.kind) {
            Kind.RULE -> {
                val y = (lineTop(span.start) + lineBottom(span.start)) / 2
                drawLine(palette.line, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
            }
            Kind.BULLET -> {
                val box = result.getBoundingBox(span.start.coerceAtMost(length - 1))
                drawCircle(palette.text, 2.5.dp.toPx(), Offset(box.center.x, (lineTop(span.start) + lineBottom(span.start)) / 2))
            }
            Kind.TASK_BOX, Kind.TASK_DONE -> {
                val first = result.getBoundingBox(span.start.coerceAtMost(length - 1))
                val last = result.getBoundingBox((span.end - 1).coerceIn(0, length - 1))
                // Nudged towards the hidden "- " so the box keeps a gap before the text.
                checkbox(
                    centerX = (first.left + last.right) / 2 - 2.dp.toPx(),
                    centerY = (lineTop(span.start) + lineBottom(span.start)) / 2,
                    checked = span.kind == Kind.TASK_DONE,
                    palette = palette,
                )
            }
            else -> Unit
        }
    }
}

/** Desktop's round tick box, as the task list draws it. */
private fun DrawScope.checkbox(centerX: Float, centerY: Float, checked: Boolean, palette: MarkdownPalette) {
    val side = 16.dp.toPx()
    val center = Offset(centerX, centerY)
    if (checked) {
        drawCircle(palette.checked, side / 2, center)
        val topLeft = Offset(centerX - side / 2, centerY - side / 2)
        val tick = Path().apply {
            moveTo(topLeft.x + side * 0.28f, topLeft.y + side * 0.52f)
            lineTo(topLeft.x + side * 0.44f, topLeft.y + side * 0.68f)
            lineTo(topLeft.x + side * 0.73f, topLeft.y + side * 0.35f)
        }
        drawPath(tick, palette.onAccent, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    } else {
        val stroke = 1.5.dp.toPx()
        drawCircle(palette.muted, side / 2 - stroke / 2, center, style = Stroke(stroke))
    }
}
