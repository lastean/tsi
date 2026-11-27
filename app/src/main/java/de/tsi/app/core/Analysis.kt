package de.tsi.app.core

enum class TsiState(val label: String, val explain: String) {
    STRONG_UP("Aufwärtstrend", "TSI über 0 und über seiner Signallinie: positives Momentum, das zunimmt."),
    WEAK_UP("Aufwärtstrend lässt nach", "TSI über 0, aber unter der Signallinie: positives Momentum, das sich abschwächt."),
    WEAK_DOWN("Abwärtstrend lässt nach", "TSI unter 0, aber über der Signallinie: negatives Momentum, das sich abschwächt."),
    STRONG_DOWN("Abwärtstrend", "TSI unter 0 und unter der Signallinie: negatives Momentum, das zunimmt.");

    companion object {
        fun of(tsi: Double, signal: Double): TsiState = when {
            tsi >= 0 && tsi >= signal -> STRONG_UP
            tsi >= 0 -> WEAK_UP
            tsi >= signal -> WEAK_DOWN
            else -> STRONG_DOWN
        }
    }
}

data class Cross(val daysAgo: Int, val up: Boolean)

/** Vollständig ausgewertete Aktie. */
class Analysis(
    val data: StockData,
    val tsi: DoubleArray,
    val signal: DoubleArray,
    val sma200: DoubleArray,
    val warmup: Int,
    val result: ScoreResult,
    val fundamentals: Fundamentals?,
    val benchSymbol: String,
    val changePct: Double,
) {
    val symbol: String get() = data.symbol
    val name: String get() = data.name
    val currency: String get() = data.currency
    val exchange: String get() = data.exchange
    val times: LongArray get() = data.series.times
    val closes: DoubleArray get() = data.series.values
    val price: Double get() = closes.last()
    val tsiNow: Double get() = tsi.last()
    val signalNow: Double get() = signal.last()
    val tsiState: TsiState get() = TsiState.of(tsiNow, signalNow)
    val score: Double get() = result.score
    val rec: Rec? get() = result.rec

    val lastCross: Cross? by lazy {
        val n = tsi.size
        for (back in 0 until minOf(10, n - 1 - warmup)) {
            val i = n - 1 - back
            val before = tsi[i - 1] - signal[i - 1]
            val now = tsi[i] - signal[i]
            if (before <= 0 && now > 0) return@lazy Cross(back, true)
            if (before >= 0 && now < 0) return@lazy Cross(back, false)
        }
        null
    }

    companion object {
        fun build(d: StockData, ctx: MarketContext, f: Fundamentals?, s: Settings): Analysis? {
            val c = d.series.values
            val t = d.series.times
            val warm = Ind.tsiWarmup(s.tsiLong, s.tsiShort)
            if (c.size < warm + 30) return null
            val tsi = Ind.tsi(c, s.tsiLong, s.tsiShort)
            val sig = Ind.ema(tsi, s.tsiSignal)
            val benchSym = Benchmarks.forSymbol(d.symbol, s.benchmark)
            val bench = ctx.bench(benchSym)
            val i = c.size - 1
            val raw = Factors.raw(c, t, tsi, warm, i, bench?.series, f)
            val res = Factors.score(raw, s, ctx.stressAt(t[i], bench, s))
            return Analysis(d, tsi, sig, Ind.sma(c, 200), warm, res, f, benchSym, (c[i] / c[i - 1] - 1) * 100)
        }
    }
}
