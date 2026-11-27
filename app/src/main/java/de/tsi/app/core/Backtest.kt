package de.tsi.app.core

import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

class BacktestResult(
    val horizonMonths: Int,
    val stocks: Int,
    val periods: Int,
    val obs: Int,
    val start: Long,
    val end: Long,
    /** Rang-IC je Stichtag (nur Stichtage mit mind. 4 Aktien) */
    val icSeries: List<Pair<Long, Double>>,
    val meanIc: Double,
    val icT: Double,
    val hitRate: Double,
    val hitN: Int,
    val hitZ: Double,
    /** Top-Drittel minus Flop-Drittel je Stichtag (Überrendite ggü. Index) */
    val spreadSeries: List<Pair<Long, Double>>,
    val spreadMean: Double,
    val spreadT: Double,
    val spreadAnn: Double,
    val avgPos: Double,
    val nPos: Int,
    val avgNeg: Double,
    val nNeg: Int,
    /** mittlere Überrendite: [unteres, mittleres, oberes Drittel] */
    val terciles: DoubleArray,
    val tsiMeanIc: Double,
    val tsiIcT: Double,
)

/**
 * Walk-forward-Backtest: an jedem Monatsende wird der Score nur aus damals bekannten Kursen berechnet
 * und mit der Überrendite gegenüber dem Vergleichsindex über die folgenden [Settings.horizonMonths] Monate
 * verglichen. Die Perioden überlappen nicht, damit die t-Werte nicht künstlich aufgebläht werden.
 * Fundamentaldaten fließen nicht ein (keine historischen Stände verfügbar).
 */
object Backtest {
    private const val DAY = Series.DAY
    private const val FRESH = 7 * DAY

    private class Prep(val d: StockData, val tsi: DoubleArray, val bench: Bench)
    private class Row(val score: Double, val tsiScore: Double, val excess: Double)

    private fun monthEnd(d: LocalDate): LocalDate = d.withDayOfMonth(d.lengthOfMonth())
    private fun epoch(d: LocalDate): Long = d.toEpochDay() * DAY + DAY - 1

    fun run(stocks: List<StockData>, ctx: MarketContext, s: Settings): BacktestResult? {
        val warm = Ind.tsiWarmup(s.tsiLong, s.tsiShort)
        val minIdx = max(Factors.MIN_HISTORY, warm)
        val prepared = stocks.filter { it.series.size > minIdx + 21 }.mapNotNull { d ->
            val b = ctx.bench(Benchmarks.forSymbol(d.symbol, s.benchmark)) ?: return@mapNotNull null
            Prep(d, Ind.tsi(d.series.values, s.tsiLong, s.tsiShort), b)
        }
        if (prepared.isEmpty()) return null

        val h = s.horizonMonths.coerceIn(1, 12)
        val tsiOnly = s.copy(weights = Factor.entries.map { if (it == Factor.TSI) 1.0 else 0.0 }, filterOn = false)
        val firstT = prepared.minOf { it.d.series.times[minIdx] }
        val lastT = prepared.maxOf { it.d.series.times.last() }

        val ic = ArrayList<Pair<Long, Double>>()
        val icTsi = ArrayList<Double>()
        val spread = ArrayList<Pair<Long, Double>>()
        val pos = ArrayList<Double>()
        val neg = ArrayList<Double>()
        val terc = Array(3) { ArrayList<Double>() }
        var hits = 0
        var hitN = 0
        var periods = 0
        var obs = 0
        var start = Long.MAX_VALUE
        var end = 0L

        var date = monthEnd(LocalDate.ofEpochDay(Math.floorDiv(firstT, DAY)))
        while (true) {
            val endDate = monthEnd(date.plusMonths(h.toLong()))
            val tD = epoch(date)
            val tE = epoch(endDate)
            if (tE > lastT + FRESH) break

            val rows = ArrayList<Row>()
            for (p in prepared) {
                val t = p.d.series.times
                val c = p.d.series.values
                val i = asOfIndex(t, tD)
                if (i < minIdx || tD - t[i] > FRESH) continue
                val k = asOfIndex(t, tE)
                if (k <= i || tE - t[k] > FRESH) continue
                val b0 = p.bench.series.valueAsOf(t[i])
                val b1 = p.bench.series.valueAsOf(t[k])
                if (b0.isNaN() || b1.isNaN() || b0 <= 0) continue
                val excess = (c[k] / c[i] - 1) - (b1 / b0 - 1)
                val raw = Factors.raw(c, t, p.tsi, warm, i, p.bench.series, null)
                val sc = Factors.score(raw, s, ctx.stressAt(t[i], p.bench, s)).score
                if (sc.isNaN()) continue
                rows += Row(sc, Factors.score(raw, tsiOnly, false).score, excess)
            }

            if (rows.isNotEmpty()) {
                periods++
                obs += rows.size
                start = min(start, tD)
                end = max(end, tE)
                for (r in rows) {
                    if (r.score >= 15 || r.score <= -15) {
                        hitN++
                        if ((r.score > 0) == (r.excess > 0)) hits++
                    }
                    if (r.score > 0) pos += r.excess else if (r.score < 0) neg += r.excess
                }
                if (rows.size >= 4) {
                    val v = Stats.spearman(rows.map { it.score }.toDoubleArray(), rows.map { it.excess }.toDoubleArray())
                    if (!v.isNaN()) ic += tD to v
                    val tr = rows.filter { !it.tsiScore.isNaN() }
                    if (tr.size >= 4) {
                        val vt = Stats.spearman(tr.map { it.tsiScore }.toDoubleArray(), tr.map { it.excess }.toDoubleArray())
                        if (!vt.isNaN()) icTsi += vt
                    }
                }
                if (rows.size >= 3) {
                    val sorted = rows.sortedBy { it.score }
                    val n3 = max(1, sorted.size / 3)
                    val bottom = sorted.take(n3).map { it.excess }
                    val top = sorted.takeLast(n3).map { it.excess }
                    val mid = sorted.subList(n3, sorted.size - n3).map { it.excess }
                    spread += tD to (top.average() - bottom.average())
                    terc[0] += bottom; terc[1] += mid; terc[2] += top
                }
            }
            date = endDate
        }
        if (periods == 0) return null

        val icVals = ic.map { it.second }
        val spVals = spread.map { it.second }
        val spMean = Stats.mean(spVals)
        return BacktestResult(
            horizonMonths = h,
            stocks = prepared.size,
            periods = periods,
            obs = obs,
            start = start,
            end = end,
            icSeries = ic,
            meanIc = Stats.mean(icVals),
            icT = Stats.tStat(icVals),
            hitRate = if (hitN > 0) hits.toDouble() / hitN else Double.NaN,
            hitN = hitN,
            hitZ = if (hitN > 0) (hits.toDouble() / hitN - 0.5) / sqrt(0.25 / hitN) else Double.NaN,
            spreadSeries = spread,
            spreadMean = spMean,
            spreadT = Stats.tStat(spVals),
            spreadAnn = if (spMean.isNaN() || spMean <= -1) Double.NaN else (1 + spMean).pow(12.0 / h) - 1,
            avgPos = Stats.mean(pos),
            nPos = pos.size,
            avgNeg = Stats.mean(neg),
            nNeg = neg.size,
            terciles = DoubleArray(3) { Stats.mean(terc[it]) },
            tsiMeanIc = Stats.mean(icTsi),
            tsiIcT = Stats.tStat(icTsi),
        )
    }
}
