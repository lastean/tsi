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
    val profile: Profile? = null,
    val valuation: Valuation? = null,
    val calendar: EventCalendar? = null,
    val radar: NewsRadar.Result? = null,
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

    // ---------- Eckdaten
    private val lastT: Long get() = times.last()
    val high52: Double get() = closes.copyOfRange(maxOf(0, closes.size - 252), closes.size).max()
    val low52: Double get() = closes.copyOfRange(maxOf(0, closes.size - 252), closes.size).min()
    val perf1y: Double get() = if (closes.size > 252) price / closes[closes.size - 253] - 1 else Double.NaN
    val perfYtd: Double
        get() {
            val year = java.time.Instant.ofEpochSecond(lastT).atZone(java.time.ZoneOffset.UTC).year
            val start = java.time.LocalDate.of(year, 1, 1).toEpochDay() * Series.DAY
            val i = asOfIndex(times, start - 1)
            return if (i < 0) Double.NaN else price / closes[i] - 1
        }
    val dividendTtm: Double
        get() {
            val d = data.dividends
            var sum = 0.0
            for (k in 0 until d.size) if (d.times[k] > lastT - 365 * Series.DAY) sum += d.values[k]
            return sum
        }
    val dividendYield: Double get() = if (price > 0) dividendTtm / price else Double.NaN
    val lastDividend: Pair<Long, Double>?
        get() = data.dividends.takeIf { it.size > 0 }?.let { it.times.last() to it.values.last() }
    val marketCap: Double get() = fundamentals?.shares?.takeIf { !it.isNaN() }?.let { it * price } ?: Double.NaN
    /** Kurs-Buchwert-Verhältnis (nur bei gleicher Währung von Kurs und Bilanz). */
    val priceToBook: Double
        get() {
            val f = fundamentals ?: return Double.NaN
            if (f.currency.isNotBlank() && currency.isNotBlank() && f.currency != currency) return Double.NaN
            return if (f.equity > 0 && !marketCap.isNaN()) marketCap / f.equity else Double.NaN
        }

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
        fun build(
            d: StockData, ctx: MarketContext, f: Fundamentals?, s: Settings,
            profile: Profile? = null, calendar: EventCalendar? = null, radar: NewsRadar.Result? = null,
        ): Analysis? {
            val c = d.series.values
            val t = d.series.times
            val warm = Ind.tsiWarmup(s.tsiLong, s.tsiShort)
            if (c.size < warm + 30) return null
            val tsi = Ind.tsi(c, s.tsiLong, s.tsiShort)
            val sig = Ind.ema(tsi, s.tsiSignal)
            val benchSym = Benchmarks.forSymbol(d.symbol, s.benchmark)
            val bench = ctx.bench(benchSym)
            val i = c.size - 1
            val valuation = Value.compute(f, c[i], profile, s)
            val newsRaw = radar?.takeIf { it.isFresh(System.currentTimeMillis() / 1000) }?.toneValue?.toDouble() ?: Double.NaN
            val raw = Factors.raw(c, t, tsi, warm, i, bench?.series, f, valuation?.raw ?: Double.NaN, newsRaw)
            val res = Factors.score(raw, s, ctx.stressAt(t[i], bench, s))
            return Analysis(d, tsi, sig, Ind.sma(c, 200), warm, res, f, benchSym, (c[i] / c[i - 1] - 1) * 100,
                profile, valuation, calendar, radar)
        }
    }
}
