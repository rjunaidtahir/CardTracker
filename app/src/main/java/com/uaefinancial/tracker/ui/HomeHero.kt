package com.uaefinancial.tracker.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp

/** Smooth filled curve edge to edge, drawn in on first show, with a dot on the latest value. */
@Composable
fun Sparkline(values: List<Long>, color: Color, modifier: Modifier = Modifier) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(values) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
    }
    Canvas(modifier) {
        if (values.size < 2) {
            drawLine(color.copy(alpha = 0.35f), Offset(0f, size.height * 0.75f), Offset(size.width, size.height * 0.75f), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            return@Canvas
        }
        val max = (values.maxOrNull() ?: 1L).coerceAtLeast(1L).toFloat()
        val top = size.height * 0.14f
        val h = size.height - top - 6.dp.toPx()
        val step = size.width / (values.size - 1)
        val pts = values.mapIndexed { i, v -> Offset(i * step, top + h * (1f - v / max)) }
        val line = Path().apply {
            moveTo(pts[0].x, pts[0].y)
            for (i in 1 until pts.size) {
                val p0 = pts[i - 1]; val p1 = pts[i]
                val mx = (p0.x + p1.x) / 2f
                cubicTo(mx, p0.y, mx, p1.y, p1.x, p1.y)
            }
        }
        val fill = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
        val reveal = progress.value
        clipRect(right = size.width * reveal) {
            drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.38f), color.copy(alpha = 0f))))
            drawPath(line, color, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        if (reveal >= 0.99f) {
            val last = pts.last()
            drawCircle(color.copy(alpha = 0.25f), 9.dp.toPx(), Offset(last.x - 6.dp.toPx(), last.y))
            drawCircle(color, 4.5.dp.toPx(), Offset(last.x - 6.dp.toPx(), last.y))
        }
    }
}

/** One rounded bar split into category-coloured segments. */
@Composable
fun SplitBar(parts: List<Pair<Long, Color>>, modifier: Modifier = Modifier) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(parts) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(800, easing = FastOutSlowInEasing))
    }
    Canvas(modifier.fillMaxWidth().height(12.dp)) {
        val total = parts.sumOf { it.first }.coerceAtLeast(1L).toFloat()
        val gap = 2.dp.toPx()
        val usable = size.width - gap * (parts.size - 1).coerceAtLeast(0)
        var x = 0f
        parts.forEachIndexed { i, (v, c) ->
            val w = (usable * v / total * progress.value).coerceAtLeast(0f)
            if (w > 0f) drawRoundRect(c, Offset(x, 0f), Size(w, size.height), CornerRadius(size.height / 2f))
            x += w + gap * progress.value
        }
    }
}
