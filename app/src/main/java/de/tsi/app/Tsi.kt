package de.tsi.app

import androidx.compose.ui.graphics.Color
import kotlin.math.abs

/**
 * True Strength Index nach William Blau (1991):
 *   m_t   = P_t - P_{t-1}
 *   TSI_t = 100 * EMA_s(EMA_r(m)) / EMA_s(EMA_r(|m|))
 *   Signal = EMA_q(TSI)
 * Standardparameter r = 25, s = 13, q = 7. Wertebereich [-100, 100].
 */
object TsiCalc {
    const val LONG = 25
    const val SHORT = 13
    const val SIGNAL = 7

    /** EMA mit alpha = 2/(n+1), initialisiert mit dem ersten Wert. */
    fun ema(values: DoubleArray, period: Int): DoubleArray {
        val out = DoubleArray(values.size)
        if (values.isEmpty()) return out
        val k = 2.0 / (period + 1)
        out[0] = values[0]
        for (i in 1 until values.size) out[i] = values[i] * k + out[i - 1] * (1 - k)
        return out
    }

    class Raw(val tsi: DoubleArray, val signal: DoubleArray)

    /** Ergebnis-Index i gehört zum Schlusskurs closes[i + 1]. */
    fun compute(closes: DoubleArray, long: Int = LONG, short: Int = SHORT, sig: Int = SIGNAL): Raw? {
        if (closes.size < 3) return null
        val n = closes.size - 1
        val m = DoubleArray(n) { closes[it + 1] - closes[it] }
        val a = DoubleArray(n) { abs(m[it]) }
        val num = ema(ema(m, long), short)
        val den = ema(ema(a, long), short)
        val tsi = DoubleArray(n) { if (den[it] == 0.0) 0.0 else 100.0 * num[it] / den[it] }
        return Raw(tsi, ema(tsi, sig))
    }

    /** Einschwingphase, die verworfen wird, damit der Startwert der EMA kaum noch Einfluss hat. */
    const val WARMUP = 2 * (LONG + SHORT)
}

enum class Trend(val label: String, val color: Color, val explain: String) {
    STRONG_UP(
        "Starker Aufwärtstrend", Color(0xFF22C55E),
        "TSI über 0 und über seiner Signallinie: das Momentum ist positiv und nimmt zu."
    ),
    WEAK_UP(
        "Aufwärtstrend lässt nach", Color(0xFFA3E635),
        "TSI über 0, aber unter der Signallinie: positives Momentum, das sich abschwächt."
    ),
    WEAK_DOWN(
        "Abwärtstrend lässt nach", Color(0xFFF59E0B),
        "TSI unter 0, aber über der Signallinie: negatives Momentum, das sich abschwächt."
    ),
    STRONG_DOWN(
        "Starker Abwärtstrend", Color(0xFFEF4444),
        "TSI unter 0 und unter der Signallinie: das Momentum ist negativ und nimmt zu."
    );

    companion object {
        fun of(tsi: Double, signal: Double): Trend = when {
            tsi >= 0 && tsi >= signal -> STRONG_UP
            tsi >= 0 -> WEAK_UP
            tsi >= signal -> WEAK_DOWN
            else -> STRONG_DOWN
        }
    }
}

/** Kreuzung TSI/Signal innerhalb der letzten Tage. */
data class Cross(val daysAgo: Int, val up: Boolean)

/** Fertig ausgewertete Aktie; alle Arrays sind gleich lang und zeitlich ausgerichtet. */
class Analysis(
    val symbol: String,
    val name: String,
    val currency: String,
    val exchange: String,
    val times: LongArray,
    val closes: DoubleArray,
    val tsi: DoubleArray,
    val signal: DoubleArray,
    val changePct: Double,
) {
    val price get() = closes.last()
    val tsiNow get() = tsi.last()
    val signalNow get() = signal.last()
    val trend get() = Trend.of(tsiNow, signalNow)

    val lastCross: Cross? by lazy {
        val n = tsi.size
        for (back in 0 until minOf(10, n - 1)) {
            val i = n - 1 - back
            val before = tsi[i - 1] - signal[i - 1]
            val now = tsi[i] - signal[i]
            if (before <= 0 && now > 0) return@lazy Cross(back, true)
            if (before >= 0 && now < 0) return@lazy Cross(back, false)
        }
        null
    }

    companion object {
        fun from(d: ChartData, name: String): Analysis? {
            val c = d.closes
            val raw = TsiCalc.compute(c) ?: return null
            val w = TsiCalc.WARMUP
            if (raw.tsi.size < w + 30) return null
            val count = raw.tsi.size - w
            val off = c.size - count
            return Analysis(
                symbol = d.symbol,
                name = name,
                currency = d.currency,
                exchange = d.exchange,
                times = LongArray(count) { d.times[off + it] },
                closes = DoubleArray(count) { c[off + it] },
                tsi = DoubleArray(count) { raw.tsi[w + it] },
                signal = DoubleArray(count) { raw.signal[w + it] },
                changePct = (c[c.size - 1] / c[c.size - 2] - 1.0) * 100.0,
            )
        }
    }
}
