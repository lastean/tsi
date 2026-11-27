package de.tsi.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.tsi.app.core.Part
import de.tsi.app.core.Rec
import de.tsi.app.core.TsiState
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Runder Pfeil: zeigt bei +100 nach oben, bei 0 nach rechts, bei −100 nach unten. */
@Composable
fun ScoreDial(score: Double, size: Dp = 52.dp) {
    val col = recColor(if (score.isNaN()) null else Rec.of(score))
    Canvas(Modifier.size(size)) {
        val r = this.size.minDimension / 2
        val c = center
        drawCircle(col.copy(alpha = 0.16f), r)
        drawCircle(col, r - 1.5.dp.toPx(), style = Stroke(2.dp.toPx()))
        if (score.isNaN()) return@Canvas
        rotate(degrees = (-0.9 * score).toFloat(), pivot = c) {
            drawLine(col, Offset(c.x - r * 0.45f, c.y), Offset(c.x + r * 0.2f, c.y), r * 0.14f, cap = StrokeCap.Round)
            val head = Path().apply {
                moveTo(c.x + r * 0.55f, c.y)
                lineTo(c.x + r * 0.1f, c.y - r * 0.34f)
                lineTo(c.x + r * 0.1f, c.y + r * 0.34f)
                close()
            }
            drawPath(head, col)
        }
    }
}

/** Halbkreis-Tacho von −100 (links) bis +100 (rechts). */
@Composable
fun ScoreGauge(score: Double, modifier: Modifier = Modifier) {
    val bands = listOf(
        Triple(-100.0, -40.0, Rec.STRONG_NEG), Triple(-40.0, -15.0, Rec.NEG), Triple(-15.0, 15.0, Rec.NEUTRAL),
        Triple(15.0, 40.0, Rec.POS), Triple(40.0, 100.0, Rec.STRONG_POS),
    )
    Canvas(modifier.fillMaxWidth().height(120.dp)) {
        val stroke = 14.dp.toPx()
        val r = min(size.width / 2, size.height - 8.dp.toPx()) - stroke / 2
        val cx = size.width / 2
        val cy = size.height - 4.dp.toPx()
        val tl = Offset(cx - r, cy - r)
        val sz = Size(2 * r, 2 * r)
        for ((lo, hi, rec) in bands) {
            drawArc(
                color = recColor(rec).copy(alpha = if (!score.isNaN() && score >= lo && score < hi) 1f else 0.45f),
                startAngle = (180 + (lo + 100) / 200 * 180).toFloat() + 1f,
                sweepAngle = ((hi - lo) / 200 * 180).toFloat() - 2f,
                useCenter = false, topLeft = tl, size = sz, style = Stroke(stroke),
            )
        }
        if (score.isNaN()) return@Canvas
        val a = Math.toRadians(180 + (score.coerceIn(-100.0, 100.0) + 100) / 200 * 180)
        val tip = Offset(cx + (r * 0.78 * cos(a)).toFloat(), cy + (r * 0.78 * sin(a)).toFloat())
        drawLine(C.text, Offset(cx, cy), tip, 4.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(C.text, 7.dp.toPx(), Offset(cx, cy))
        drawCircle(C.card, 3.dp.toPx(), Offset(cx, cy))
    }
}

/** Balken von −1 (links, rot) bis +1 (rechts, grün). */
@Composable
fun DivergingBar(v: Double, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val mid = size.width / 2
        drawRoundRect(C.cardHi, cornerRadius = CornerRadius(6.dp.toPx()))
        drawLine(C.grid, Offset(mid, 0f), Offset(mid, size.height), 1.dp.toPx())
        if (v.isNaN()) return@Canvas
        val w = (v.coerceIn(-1.0, 1.0) * mid).toFloat()
        val left = if (w >= 0) mid else mid + w
        drawRoundRect(
            if (v >= 0) C.up else C.down,
            topLeft = Offset(left, 2.dp.toPx()),
            size = Size(abs(w).coerceAtLeast(1f), size.height - 4.dp.toPx()),
            cornerRadius = CornerRadius(4.dp.toPx()),
        )
    }
}

@Composable
fun FactorRow(p: Part) {
    val note = when {
        p.weight == 0.0 -> " · ausgeschaltet"
        !p.active -> ""
        p.multiplier < 1.0 -> " · vom Marktfilter gedämpft"
        else -> ""
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(p.factor.label, style = MaterialTheme.typography.bodyMedium,
                color = if (p.active) C.text else C.muted, fontWeight = FontWeight.Medium)
            Text(describe(p.factor, p.raw) + note, style = MaterialTheme.typography.labelSmall, color = C.muted)
        }
        Spacer(Modifier.width(10.dp))
        DivergingBar(if (p.active) p.contribution else Double.NaN, Modifier.width(96.dp).height(12.dp))
    }
}

@Composable
fun Pill(text: String, color: Color, dot: Boolean = true) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.15f)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.SemiBold)
    }
}

@Composable fun RecPill(r: Rec?) = Pill(r?.label ?: "kein Score", recColor(r))
@Composable fun TsiPill(t: TsiState) = Pill("TSI: " + t.label, tsiColor(t))

@Composable
fun SectionCard(
    title: String? = null,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    container: Color = C.card,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = container),
        shape = RoundedCornerShape(20.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.labelMedium, color = C.muted)
            if (title != null || subtitle != null) Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
fun KpiTile(title: String, value: String, sub: String, color: Color, modifier: Modifier = Modifier) {
    Card(colors = CardDefaults.cardColors(containerColor = C.card), shape = RoundedCornerShape(18.dp), modifier = modifier) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = C.muted)
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = color)
            Text(sub, style = MaterialTheme.typography.labelSmall, color = C.muted)
        }
    }
}

@Composable
fun Bullet(text: String) {
    Text("•  $text", style = MaterialTheme.typography.bodySmall, color = C.muted, modifier = Modifier.padding(vertical = 2.dp))
}

object AppIcons {
    val TrendingUp: ImageVector = ImageVector.Builder("TrendingUp", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.White)) {
            moveTo(16f, 6f); lineTo(18.29f, 8.29f); lineTo(13.41f, 13.17f); lineTo(9.41f, 9.17f)
            lineTo(2f, 16.59f); lineTo(3.41f, 18f); lineTo(9.41f, 12f); lineTo(13.41f, 16f)
            lineTo(19.71f, 9.71f); lineTo(22f, 12f); lineTo(22f, 6f); close()
        }
    }.build()

    val Bars: ImageVector = ImageVector.Builder("Bars", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.White)) {
            moveTo(4f, 12f); lineTo(8f, 12f); lineTo(8f, 20f); lineTo(4f, 20f); close()
            moveTo(10f, 4f); lineTo(14f, 4f); lineTo(14f, 20f); lineTo(10f, 20f); close()
            moveTo(16f, 9f); lineTo(20f, 9f); lineTo(20f, 20f); lineTo(16f, 20f); close()
        }
    }.build()
}
