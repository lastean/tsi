package de.tsi.app.core

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

object Ind {
    /** EMA mit alpha = 2/(n+1), initialisiert mit dem ersten Wert. */
    fun ema(values: DoubleArray, period: Int): DoubleArray {
        val out = DoubleArray(values.size)
        if (values.isEmpty()) return out
        val k = 2.0 / (period + 1)
        out[0] = values[0]
        for (i in 1 until values.size) out[i] = values[i] * k + out[i - 1] * (1 - k)
        return out
    }

    /**
     * True Strength Index (Blau 1991), auf die Schlusskurse ausgerichtet:
     * out[i] gehört zu closes[i]; out[0] = 0.
     */
    fun tsi(closes: DoubleArray, long: Int, short: Int): DoubleArray {
        val n = closes.size
        val out = DoubleArray(n)
        if (n < 2) return out
        val m = DoubleArray(n - 1) { closes[it + 1] - closes[it] }
        val a = DoubleArray(n - 1) { abs(m[it]) }
        val num = ema(ema(m, long), short)
        val den = ema(ema(a, long), short)
        for (j in 0 until n - 1) out[j + 1] = if (den[j] == 0.0) 0.0 else 100.0 * num[j] / den[j]
        return out
    }

    /** Einschwingphase des TSI, die verworfen wird. */
    fun tsiWarmup(long: Int, short: Int) = 2 * (long + short)

    /** Gleitender Durchschnitt; NaN, solange zu wenige Werte vorliegen. */
    fun sma(values: DoubleArray, period: Int): DoubleArray {
        val out = DoubleArray(values.size) { Double.NaN }
        var sum = 0.0
        for (i in values.indices) {
            sum += values[i]
            if (i >= period) sum -= values[i - period]
            if (i >= period - 1) out[i] = sum / period
        }
        return out
    }

    fun maxIn(v: DoubleArray, from: Int, to: Int): Double {
        var m = Double.NEGATIVE_INFINITY
        for (k in from..to) if (v[k] > m) m = v[k]
        return m
    }

    /** Annualisierte Volatilität der log-Renditen der letzten [window] Tage bis einschließlich i. */
    fun annVol(c: DoubleArray, i: Int, window: Int): Double {
        if (i < window || window < 2) return Double.NaN
        var s = 0.0
        var s2 = 0.0
        for (k in i - window + 1..i) {
            val r = ln(c[k] / c[k - 1])
            s += r; s2 += r * r
        }
        val mean = s / window
        val variance = (s2 - window * mean * mean) / (window - 1)
        return sqrt(max(variance, 0.0) * 252.0)
    }
}

object Stats {
    fun mean(x: List<Double>): Double = if (x.isEmpty()) Double.NaN else x.sum() / x.size

    fun sd(x: List<Double>): Double {
        if (x.size < 2) return Double.NaN
        val m = mean(x)
        return sqrt(x.sumOf { (it - m) * (it - m) } / (x.size - 1))
    }

    /** t-Statistik des Mittelwerts (H0: Mittelwert = 0). */
    fun tStat(x: List<Double>): Double {
        val s = sd(x)
        if (s.isNaN() || s == 0.0) return Double.NaN
        return mean(x) / (s / sqrt(x.size.toDouble()))
    }

    /** Ränge 1..n, Bindungen erhalten den mittleren Rang. */
    fun ranks(x: DoubleArray): DoubleArray {
        val idx = x.indices.sortedBy { x[it] }
        val r = DoubleArray(x.size)
        var i = 0
        while (i < idx.size) {
            var j = i
            while (j + 1 < idx.size && x[idx[j + 1]] == x[idx[i]]) j++
            val avg = (i + j) / 2.0 + 1.0
            for (k in i..j) r[idx[k]] = avg
            i = j + 1
        }
        return r
    }

    fun pearson(a: DoubleArray, b: DoubleArray): Double {
        val n = a.size
        if (n < 2 || b.size != n) return Double.NaN
        val ma = a.average(); val mb = b.average()
        var sab = 0.0; var saa = 0.0; var sbb = 0.0
        for (i in 0 until n) {
            val da = a[i] - ma; val db = b[i] - mb
            sab += da * db; saa += da * da; sbb += db * db
        }
        if (saa == 0.0 || sbb == 0.0) return Double.NaN
        return sab / sqrt(saa * sbb)
    }

    /** Rangkorrelation nach Spearman. */
    fun spearman(a: DoubleArray, b: DoubleArray): Double = pearson(ranks(a), ranks(b))
}
