package de.tsi.app.core

/** Zeitreihe: Unix-Sekunden + Werte, aufsteigend sortiert. */
class Series(val times: LongArray, val values: DoubleArray) {
    init { require(times.size == values.size) { "times/values ungleich lang" } }

    val size: Int get() = times.size
    fun isEmpty() = times.isEmpty()
    fun last(): Double = values.last()

    /** Index des letzten Werts mit Zeitstempel <= t, sonst -1. */
    fun asOf(t: Long): Int = asOfIndex(times, t)

    /** Wert zum Zeitpunkt t (letzter bekannter Wert), NaN wenn älter als [maxAgeSec]. */
    fun valueAsOf(t: Long, maxAgeSec: Long = MAX_AGE): Double {
        val i = asOf(t)
        if (i < 0 || t - times[i] > maxAgeSec) return Double.NaN
        return values[i]
    }

    /** Die letzten [n] Werte. */
    fun takeLast(n: Int): Series {
        val from = maxOf(0, size - n)
        return Series(times.copyOfRange(from, size), values.copyOfRange(from, size))
    }

    companion object {
        const val DAY = 86_400L
        const val MAX_AGE = 10 * DAY
        val EMPTY = Series(LongArray(0), DoubleArray(0))
    }
}

fun asOfIndex(times: LongArray, t: Long): Int {
    var lo = 0
    var hi = times.size - 1
    var ans = -1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (times[mid] <= t) { ans = mid; lo = mid + 1 } else hi = mid - 1
    }
    return ans
}

/** Kursdaten einer Aktie bzw. eines Index. */
data class StockData(
    val symbol: String,
    val name: String,
    val currency: String,
    val exchange: String,
    val series: Series,
    /** Dividendenzahlungen (Zeitpunkt, Betrag je Aktie) */
    val dividends: Series = Series.EMPTY,
)
