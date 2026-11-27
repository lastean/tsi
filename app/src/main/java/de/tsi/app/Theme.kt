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
    fun ago(days: Int) = when (days) { 0 -> "heute"; 1 -> "gestern"; else -> "vor $days Handelstagen" }
}

/** Rohwert eines Faktors verständlich formatiert. */
fun describe(f: Factor, raw: Double): String {
    if (raw.isNaN()) return if (f.fundamental) "keine Daten (nur US-Aktien)" else "zu wenig Historie"
    return when (f) {
        Factor.MOM -> Fmt.frac(raw) + " in 12 Monaten"
        Factor.HIGH -> if (raw >= 0.995) "am Jahreshoch" else Fmt.num((1 - raw) * 100, 1) + " % unter dem Hoch"
        Factor.TREND -> Fmt.frac(raw) + " zur 200-Tage-Linie"
        Factor.LOWVOL -> Fmt.num(raw * 100, 0) + " % Schwankung p. a."
        Factor.RS -> Fmt.signed(raw * 100, 1) + " %-Punkte ggü. Index"
        Factor.TSI -> "TSI " + Fmt.signed(raw, 1)
        Factor.QUALITY -> "Bruttogewinn/Bilanzsumme " + Fmt.num(raw, 2)
        Factor.VALUE -> "Gewinnrendite " + Fmt.num(raw * 100, 1) + " %" +
            (if (raw > 0) " (KGV " + Fmt.num(1 / raw, 0) + ")" else " (Verlust)")
    }
}
