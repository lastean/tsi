package de.tsi.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private fun Modifier.scrub(n: Int, onSel: (Int) -> Unit): Modifier = this
    .pointerInput(n) {
        detectTapGestures { p -> onSel(((p.x / size.width) * (n - 1)).roundToInt().coerceIn(0, n - 1)) }
    }
    .pointerInput(n) {
        detectHorizontalDragGestures { change, _ ->
            onSel(((change.position.x / size.width) * (n - 1)).roundToInt().coerceIn(0, n - 1))
        }
    }

private fun DrawScope.linePath(v: DoubleArray, y: (Double) -> Float): Path {
    val p = Path()
    val step = if (v.size > 1) size.width / (v.size - 1) else 0f
    v.forEachIndexed { i, d -> if (i == 0) p.moveTo(0f, y(d)) else p.lineTo(i * step, y(d)) }
    return p
}

private fun DrawScope.selMarker(i: Int?, n: Int, ys: List<Pair<Float, Color>>) {
    if (i == null || n < 2) return
    val x = i * size.width / (n - 1)
    drawLine(C.muted.copy(alpha = 0.6f), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
    ys.forEach { (y, col) ->
        drawCircle(C.bg, 6.dp.toPx(), Offset(x, y))
        drawCircle(col, 4.dp.toPx(), Offset(x, y))
    }
}

/** Kursverlauf mit Verlaufsfüllung. */
@Composable
fun PriceChart(values: DoubleArray, color: Color, sel: Int?, onSel: (Int) -> Unit, modifier: Modifier = Modifier) {
    if (values.size < 2) return
    Canvas(modifier.scrub(values.size, onSel)) {
        val pad = 6.dp.toPx()
        val min = values.min(); val max = values.max()
        val range = (max - min).takeIf { it > 0 } ?: 1.0
        val h = size.height - 2 * pad
        val y = { v: Double -> pad + ((1 - (v - min) / range) * h).toFloat() }
        val line = linePath(values, y)
        val fill = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
        drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.35f), Color.Transparent)))
        drawPath(line, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        selMarker(sel, values.size, sel?.let { listOf(y(values[it]) to color) } ?: emptyList())
    }
}

/** TSI-Linie, Signallinie, Null-Linie und ±25-Zonen; Fläche grün über / rot unter 0. */
@Composable
fun TsiChart(tsi: DoubleArray, signal: DoubleArray, sel: Int?, onSel: (Int) -> Unit, modifier: Modifier = Modifier) {
    if (tsi.size < 2) return
    val tm = rememberTextMeasurer()
    val labelStyle = TextStyle(color = C.muted, fontSize = 10.sp)
    Canvas(modifier.scrub(tsi.size, onSel)) {
        val pad = 6.dp.toPx()
        val bound = max(35.0, max(tsi.maxOf { abs(it) }, signal.maxOf { abs(it) }) * 1.1)
        val h = size.height - 2 * pad
        val y = { v: Double -> pad + ((1 - (v + bound) / (2 * bound)) * h).toFloat() }
        val zero = y(0.0)
        val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
        for (lvl in listOf(25.0, -25.0)) {
            drawLine(C.grid, Offset(0f, y(lvl)), Offset(size.width, y(lvl)), 1.dp.toPx(), pathEffect = dash)
        }
        drawLine(C.grid, Offset(0f, zero), Offset(size.width, zero), 1.5.dp.toPx())

        val line = linePath(tsi, y)
        val area = Path().apply { addPath(line); lineTo(size.width, zero); lineTo(0f, zero); close() }
        clipRect(bottom = zero) { drawPath(area, C.up.copy(alpha = 0.28f)) }
        clipRect(top = zero) { drawPath(area, C.down.copy(alpha = 0.28f)) }

        drawPath(linePath(signal, y), C.signal, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))))
        drawPath(line, C.text, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

        drawText(tm, "+25", Offset(4.dp.toPx(), y(25.0) - 14.dp.toPx()), labelStyle)
        drawText(tm, "0", Offset(4.dp.toPx(), zero - 14.dp.toPx()), labelStyle)
        drawText(tm, "−25", Offset(4.dp.toPx(), y(-25.0) + 2.dp.toPx()), labelStyle)

        selMarker(sel, tsi.size, sel?.let { listOf(y(signal[it]) to C.signal, y(tsi[it]) to C.text) } ?: emptyList())
    }
}

/** Kleiner TSI-Verlauf für die Liste. */
@Composable
fun Sparkline(values: DoubleArray, color: Color, modifier: Modifier = Modifier) {
    if (values.size < 2) return
    Canvas(modifier) {
        val min = minOf(values.min(), 0.0); val max = maxOf(values.max(), 0.0)
        val range = (max - min).takeIf { it > 0 } ?: 1.0
        val y = { v: Double -> ((1 - (v - min) / range) * size.height).toFloat() }
        drawLine(C.grid, Offset(0f, y(0.0)), Offset(size.width, y(0.0)), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f)))
        val line = linePath(values, y)
        val area = Path().apply { addPath(line); lineTo(size.width, y(0.0)); lineTo(0f, y(0.0)); close() }
        drawPath(area, color.copy(alpha = 0.18f))
        drawPath(line, color, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(color, 2.5.dp.toPx(), Offset(size.width, y(values.last())))
    }
}
