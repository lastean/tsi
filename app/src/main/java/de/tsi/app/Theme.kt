package de.tsi.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import de.tsi.app.core.Factor
import de.tsi.app.core.Rec
import de.tsi.app.core.TsiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object C {
    val bg = Color(0xFF0B1220)
    val card = Color(0xFF131C2E)
    val cardHi = Color(0xFF1C2740)
    val text = Color(0xFFE5E7EB)
    val muted = Color(0xFF94A3B8)
    val grid = Color(0xFF334155)
    val accent = Color(0xFF38BDF8)
    val signal = Color(0xFFFBBF24)
    val up = Color(0xFF22C55E)
    val down = Color(0xFFEF4444)
    val warn = Color(0xFFF59E0B)
}

fun recColor(r: Rec?): Color = when (r) {
    Rec.STRONG_POS -> Color(0xFF22C55E)
    Rec.POS -> Color(0xFF84CC16)
    Rec.NEUTRAL -> Color(0xFF94A3B8)
    Rec.NEG -> Color(0xFFF97316)
    Rec.STRONG_NEG -> Color(0xFFEF4444)
    null -> C.grid
}

/** Anzeige der KI-Einstufungen. */
object RadarUi {
    val toneLabel = mapOf(
        "stark_negativ" to "deutlich negativ", "negativ" to "eher negativ", "neutral" to "neutral",
        "positiv" to "eher positiv", "stark_positiv" to "deutlich positiv",
    )
    fun toneColor(v: Int): Color = when {
        v <= -2 -> Color(0xFFEF4444); v == -1 -> Color(0xFFF97316); v == 0 -> Color(0xFF94A3B8)
        v == 1 -> Color(0xFF84CC16); else -> Color(0xFF22C55E)
    }
    fun riskColor(r: String): Color = when (r) { "hoch" -> Color(0xFFEF4444); "mittel" -> Color(0xFFF59E0B); else -> Color(0xFF22C55E) }
    fun dirColor(d: String): Color = when (d) { "negativ" -> Color(0xFFEF4444); "positiv" -> Color(0xFF22C55E); else -> Color(0xFF94A3B8) }
    fun dirArrow(d: String): String = when (d) { "negativ" -> "▼"; "positiv" -> "▲"; else -> "●" }
    fun actionColor(a: String): Color = when (a) {
        "kaufen", "aufstocken" -> Color(0xFF22C55E)
        "abwarten", "halten" -> Color(0xFF38BDF8)
        "nicht_kaufen", "reduzieren" -> Color(0xFFF97316)
        "verkaufen" -> Color(0xFFEF4444)
        else -> Color(0xFF94A3B8)
    }
    fun newLabel(a: String) = de.tsi.app.core.NewsRadar.newPositions[a] ?: a
    fun heldLabel(a: String) = de.tsi.app.core.NewsRadar.heldPositions[a] ?: a
}

fun tsiColor(t: TsiState): Color = when (t) {
    TsiState.STRONG_UP -> Color(0xFF22C55E)
    TsiState.WEAK_UP -> Color(0xFFA3E635)
    TsiState.WEAK_DOWN -> Color(0xFFF59E0B)
    TsiState.STRONG_DOWN -> Color(0xFFEF4444)
}

@Composable
fun TsiTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.accent,
            onPrimary = Color(0xFF04121F),
            secondaryContainer = Color(0xFF0C4A6E),
            onSecondaryContainer = C.text,
            background = C.bg,
            onBackground = C.text,
            surface = C.card,
            onSurface = C.text,
            surfaceVariant = C.cardHi,
            onSurfaceVariant = C.muted,
            surfaceContainer = C.card,
            surfaceContainerHigh = C.cardHi,
            surfaceContainerHighest = C.cardHi,
            primaryContainer = Color(0xFF0C4A6E),
            onPrimaryContainer = C.text,
            outline = C.grid,
        ),
        content = content,
    )
}

object Fmt {
    private val de = Locale.GERMANY
    fun num(v: Double, dec: Int = 2): String = if (v.isNaN()) "–" else String.format(de, "%,.${dec}f", v)
    fun signed(v: Double, dec: Int = 1): String =
        if (v.isNaN()) "–" else (if (v > 0) "+" else "") + String.format(de, "%.${dec}f", v)
    fun pct(v: Double): String = if (v.isNaN()) "–" else signed(v, 2) + " %"
    /** Anteil (0,05) als Prozent (+5,0 %). */
    fun frac(v: Double, dec: Int = 1): String = if (v.isNaN()) "–" else signed(v * 100, dec) + " %"
    fun score(v: Double): String = if (v.isNaN()) "–" else signed(v, 0)
    fun cur(code: String) = when (code) {
        "EUR" -> "€"; "USD" -> "$"; "GBP" -> "£"; "GBp" -> "p"; "CHF" -> "CHF"; "JPY" -> "¥"; else -> code
    }
    fun price(v: Double, code: String) = num(v) + " " + cur(code)
    fun date(epochSec: Long): String = SimpleDateFormat("dd.MM.yy", de).format(Date(epochSec * 1000))
    fun month(epochSec: Long): String = SimpleDateFormat("MM/yy", de).format(Date(epochSec * 1000))
    fun time(ms: Long): String = SimpleDateFormat("HH:mm", de).format(Date(ms))
    /** Große Beträge: 1,23 Bio. / Mrd. / Mio. */
    fun big(v: Double, cur: String = ""): String {
        if (v.isNaN()) return "–"
        val a = kotlin.math.abs(v)
        val c = if (cur.isBlank()) "" else " " + cur(cur)
        return when {
            a >= 1e12 -> num(v / 1e12, 2) + " Bio." + c
            a >= 1e9 -> num(v / 1e9, 1) + " Mrd." + c
            a >= 1e6 -> num(v / 1e6, 0) + " Mio." + c
            else -> num(v, 0) + c
        }
    }
    fun ratio(v: Double, dec: Int = 1): String = if (v.isNaN() || v.isInfinite()) "–" else num(v, dec)
    fun pctPlain(v: Double, dec: Int = 1): String = if (v.isNaN()) "–" else num(v * 100, dec) + " %"
    fun day(epochSec: Long): String = SimpleDateFormat("EE, dd.MM.yyyy", de).format(Date(epochSec * 1000))
    fun localDate(d: java.time.LocalDate): String = String.format(de, "%02d.%02d.%d", d.dayOfMonth, d.monthValue, d.year)
    /** „vor 5 Min.“, „vor 3 Std.“, „vor 2 Tagen“ */
    fun since(epochSec: Long): String {
        if (epochSec <= 0) return ""
        val d = System.currentTimeMillis() / 1000 - epochSec
        return when {
            d < 3600 -> "vor ${maxOf(1, d / 60)} Min."
            d < 86_400 -> "vor ${d / 3600} Std."
            d < 7 * 86_400 -> "vor ${d / 86_400} ${if (d / 86_400 == 1L) "Tag" else "Tagen"}"
            else -> date(epochSec)
        }
    }
    /** Tage bis zu einem Zeitpunkt (0 = heute). */
    fun daysUntil(epochSec: Long): Long = Math.floorDiv(epochSec, 86_400L) - Math.floorDiv(System.currentTimeMillis() / 1000, 86_400L)
    fun inDays(epochSec: Long): String = when (val n = daysUntil(epochSec)) {
        0L -> "heute"; 1L -> "morgen"; else -> if (n > 0) "in $n Tagen" else "vor ${-n} Tagen"
    }
    fun ago(days: Int) = when (days) { 0 -> "heute"; 1 -> "gestern"; else -> "vor $days Handelstagen" }
}

/** Rohwert eines Faktors verständlich formatiert. */
fun describe(f: Factor, raw: Double): String {
    if (raw.isNaN()) return when {
        f == Factor.NEWS -> "nicht bewertet (Reiter Analyse → KI-Einschätzung)"
        f.fundamental -> "keine Fundamentaldaten"
        else -> "zu wenig Historie"
    }
    return when (f) {
        Factor.MOM -> Fmt.frac(raw) + " in 12 Monaten"
        Factor.HIGH -> if (raw >= 0.995) "am Jahreshoch" else Fmt.num((1 - raw) * 100, 1) + " % unter dem Hoch"
        Factor.TREND -> Fmt.frac(raw) + " zur 200-Tage-Linie"
        Factor.LOWVOL -> Fmt.num(raw * 100, 0) + " % Schwankung p. a."
        Factor.RS -> Fmt.signed(raw * 100, 1) + " %-Punkte ggü. Index"
        Factor.TSI -> "TSI " + Fmt.signed(raw, 1)
        Factor.QUALITY -> "Bruttogewinn/Bilanzsumme " + Fmt.num(raw, 2)
        Factor.VALUE -> Fmt.signed(raw * 100, 1) + " %-Pkt. Gewinnrendite ggü. Richtwert"
        Factor.NEWS -> "Nachrichtenlage " + (RadarUi.toneLabel[de.tsi.app.core.NewsRadar.toneScale.getOrNull(raw.toInt() + 2)] ?: Fmt.signed(raw, 0))
    }
}
