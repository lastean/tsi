package de.tsi.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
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
}

@Composable
fun TsiTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.accent,
            onPrimary = Color(0xFF04121F),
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
        ),
        content = content,
    )
}

object Fmt {
    private val de = Locale.GERMANY
    fun num(v: Double, dec: Int = 2) = String.format(de, "%,.${dec}f", v)
    fun signed(v: Double, dec: Int = 1) = (if (v > 0) "+" else "") + String.format(de, "%.${dec}f", v)
    fun pct(v: Double) = signed(v, 2) + " %"
    fun cur(code: String) = when (code) {
        "EUR" -> "€"; "USD" -> "$"; "GBP" -> "£"; "GBp" -> "p"; "CHF" -> "CHF"; "JPY" -> "¥"; else -> code
    }
    fun price(v: Double, code: String) = num(v) + " " + cur(code)
    fun date(epochSec: Long): String = SimpleDateFormat("dd.MM.yy", de).format(Date(epochSec * 1000))
    fun time(ms: Long): String = SimpleDateFormat("HH:mm", de).format(Date(ms))
    fun ago(days: Int) = when (days) { 0 -> "heute"; 1 -> "gestern"; else -> "vor $days Handelstagen" }
}
