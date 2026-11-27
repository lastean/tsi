package de.tsi.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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

private fun Modifier.scrub(n: Int, onSel: ((Int) -> Unit)?): Modifier {
    if (onSel == null || n < 2) return this
    return this
        .pointerInput(n) {
            detectTapGestures { p -> onSel(((p.x / size.width) * (n - 1)).roundToInt().coerceIn(0, n - 1)) }
        }
        .pointerInput(n) {
            detectHorizontalDragGestures { change, _ ->
                onSel(((change.position.x / size.width) * (n - 1)).roundToInt().coerceIn(0, n - 1))
            }
        }
}

/** Linienzug; NaN-Werte erzeugen Lücken. */
private fun DrawScope.linePath(v: DoubleArray, y: (Double) -> Float): Path {
    val p = Path()
    val step = if (v.size > 1) size.width / (v.size - 1) else 0f
    var pen = false
    for (i in v.indices) {
        val d = v[i]
        if (d.isNaN()) { pen = false; continue }
        val x = i * step
        if (!pen) { p.moveTo(x, y(d)); pen = true } else p.lineTo(x, y(d))
    }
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

/** Allgemeines Liniendiagramm mit optionaler Zweitlinie (gestrichelt) und Horizontallinie. */
@Composable
fun LineChart(
    values: DoubleArray,
    color: Color,
    modifier: Modifier = Modifier,
    overlay: DoubleArray? = null,
    overlayColor: Color = C.signal,
    hLine: Double? = null,
    hLineColor: Color = C.muted,
    fill: Boolean = true,
    sel: Int? = null,
    onSel: ((Int) -> Unit)? = null,
) {
    if (values.size < 2) return
    Canvas(modifier.scrub(values.size, onSel)) {
        val pad = 6.dp.toPx()
        var min = Double.POSITIVE_INFINITY
        var max = Double.NEGATIVE_INFINITY
        fun take(v: Double) { if (!v.isNaN()) { if (v < min) min = v; if (v > max) max = v } }
        values.forEach(::take)
        overlay?.forEach(::take)
        hLine?.let(::take)
        if (min == Double.POSITIVE_INFINITY) return@Canvas
        val range = (max - min).takeIf { it > 0 } ?: 1.0
        val h = size.height - 2 * pad
        val y = { v: Double -> pad + ((1 - (v - min) / range) * h).toFloat() }
        hLine?.let {
            drawLine(hLineColor, Offset(0f, y(it)), Offset(size.width, y(it)), 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
        }
        val line = linePath(values, y)
        if (fill && !values.first().isNaN() && !values.last().isNaN()) {
            val area = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
            drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.32f), Color.Transparent)))
        }
        overlay?.let {
            drawPath(linePath(it, y), overlayColor,
                style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))))
        }
        drawPath(line, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        if (sel != null && sel in values.indices && !values[sel].isNaN()) {
            selMarker(sel, values.size, listOf(y(values[sel]) to color))
        }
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

        drawPath(linePath(signal, y), C.signal,
            style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))))
        drawPath(line, C.text, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

        drawText(tm, "+25", Offset(4.dp.toPx(), y(25.0) - 14.dp.toPx()), labelStyle)
        drawText(tm, "0", Offset(4.dp.toPx(), zero - 14.dp.toPx()), labelStyle)
        drawText(tm, "−25", Offset(4.dp.toPx(), y(-25.0) + 2.dp.toPx()), labelStyle)

        selMarker(sel, tsi.size, sel?.let { listOf(y(signal[it]) to C.signal, y(tsi[it]) to C.text) } ?: emptyList())
    }
}

/** Kleiner Verlauf für die Liste; [baseline] wird gestrichelt eingezeichnet. */
@Composable
fun Sparkline(values: DoubleArray, color: Color, modifier: Modifier = Modifier, baseline: Double? = null) {
    if (values.size < 2) return
    Canvas(modifier) {
        var min = values.min()
        var max = values.max()
        baseline?.let { min = minOf(min, it); max = maxOf(max, it) }
        val range = (max - min).takeIf { it > 0 } ?: 1.0
        val y = { v: Double -> ((1 - (v - min) / range) * size.height).toFloat() }
        baseline?.let {
            drawLine(C.grid, Offset(0f, y(it)), Offset(size.width, y(it)), 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f)))
        }
        val line = linePath(values, y)
        val area = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
        drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.25f), Color.Transparent)))
        drawPath(line, color, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(color, 2.5.dp.toPx(), Offset(size.width, y(values.last())))
    }
}

/** Balkendiagramm um die Nulllinie (z. B. IC je Stichtag). */
@Composable
fun BarChart(values: DoubleArray, modifier: Modifier = Modifier) {
    if (values.isEmpty()) return
    Canvas(modifier) {
        val bound = max(values.maxOf { abs(it) }, 0.05)
        val mid = size.height / 2
        val w = size.width / values.size
        drawLine(C.grid, Offset(0f, mid), Offset(size.width, mid), 1.dp.toPx())
        values.forEachIndexed { i, v ->
            val hgt = (v / bound * (mid - 2.dp.toPx())).toFloat()
            val top = if (hgt >= 0) mid - hgt else mid
            drawRoundRect(
                if (v >= 0) C.up else C.down,
                topLeft = Offset(i * w + w * 0.15f, top),
                size = Size(w * 0.7f, abs(hgt).coerceAtLeast(1f)),
                cornerRadius = CornerRadius(2.dp.toPx()),
            )
        }
    }
}
