package de.tsi.app.core

/** Vergleichsindex mit 200-Tage-Linie. */
class Bench(val symbol: String, val series: Series) {
    val sma200: DoubleArray = Ind.sma(series.values, 200)

    /** true = Index unter seiner 200-Tage-Linie, null = unbekannt. */
    fun belowSma(t: Long): Boolean? {
        val j = series.asOf(t)
        if (j < 199 || t - series.times[j] > Series.MAX_AGE) return null
        return series.values[j] < sma200[j]
    }
}

/** Alles, was über die einzelne Aktie hinaus für Score und Backtest gebraucht wird. */
class MarketContext(
    val benches: Map<String, Bench>,
    /** CBOE-Volatilitätsindex (FRED VIXCLS) */
    val vix: Series?,
    /** Zinsdifferenz langer minus kurzer US-Staatsanleihen */
    val curve: Series?,
    val curveLabel: String = "",
) {
    fun bench(symbol: String): Bench? = benches[symbol]

    /**
     * Stressregime: Vergleichsindex unter 200-Tage-Linie ODER VIX über Schwelle.
     * Begründung: Momentum-Strategien brechen gerade in solchen Phasen ein
     * (Daniel & Moskowitz 2016; Barroso & Santa-Clara 2015).
     */
    fun stressAt(t: Long, bench: Bench?, s: Settings): Boolean {
        if (!s.filterOn) return false
        val below = bench?.belowSma(t) == true
        val v = vix?.valueAsOf(t) ?: Double.NaN
        return below || (!v.isNaN() && v > s.vixThreshold)
    }

    companion object {
        val EMPTY = MarketContext(emptyMap(), null, null)
    }
}

class BenchView(
    val symbol: String,
    val name: String,
    val series: Series,
    val sma: DoubleArray,
    val vsSma: Double,
    val below: Boolean?,
    val change1d: Double,
)

/** Aufbereitete Daten für den Reiter „Markt“. */
class MarketView(
    val benches: List<BenchView>,
    val vix: Series?,
    val curve: Series?,
    val filterOn: Boolean,
    val vixThreshold: Double,
    val damp: Double,
    val curveLabel: String = "",
) {
    val vixNow: Double get() = vix?.takeIf { it.size > 0 }?.last() ?: Double.NaN
    val curveNow: Double get() = curve?.takeIf { it.size > 0 }?.last() ?: Double.NaN
    val vixHigh: Boolean get() = !vixNow.isNaN() && vixNow > vixThreshold
    fun stressFor(b: BenchView): Boolean = filterOn && (b.below == true || vixHigh)

    companion object {
        fun build(ctx: MarketContext, s: Settings, order: List<String>): MarketView {
            val syms = (order + ctx.benches.keys).distinct().filter { ctx.benches.containsKey(it) }
            val views = syms.map { sym ->
                val b = ctx.benches.getValue(sym)
                val n = b.series.size
                val from = maxOf(0, n - 252)
                val lastT = b.series.times.last()
                val sma = b.sma200[n - 1]
                BenchView(
                    symbol = sym,
                    name = Benchmarks.name(sym),
                    series = Series(b.series.times.copyOfRange(from, n), b.series.values.copyOfRange(from, n)),
                    sma = b.sma200.copyOfRange(from, n),
                    vsSma = if (sma.isNaN()) Double.NaN else b.series.values[n - 1] / sma - 1,
                    below = b.belowSma(lastT),
                    change1d = if (n >= 2) b.series.values[n - 1] / b.series.values[n - 2] - 1 else Double.NaN,
                )
            }
            return MarketView(views, ctx.vix?.takeLast(260), ctx.curve?.takeLast(520), s.filterOn, s.vixThreshold, s.damp, ctx.curveLabel)
        }
    }
}
