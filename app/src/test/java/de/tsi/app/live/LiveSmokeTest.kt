package de.tsi.app.live

import de.tsi.app.core.Analysis
import de.tsi.app.core.Backtest
import de.tsi.app.core.Bench
import de.tsi.app.core.Fred
import de.tsi.app.core.MarketContext
import de.tsi.app.core.Sec
import de.tsi.app.core.Settings
import de.tsi.app.core.StockData
import de.tsi.app.core.Yahoo
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/**
 * Ruft echte Daten ab (nur in der CI mit LIVE_TESTS=1). Schlägt nie fehl, sondern protokolliert,
 * damit Ausfälle externer Dienste den APK-Build nicht blockieren.
 */
class LiveSmokeTest {
    private val log = StringBuilder()
    private fun p(s: String) { println(s); log.appendLine(s) }

    private inline fun <T> step(name: String, block: () -> T): T? = try {
        block().also { p("OK   $name") }
    } catch (e: Throwable) {
        p("FAIL $name -> ${e.javaClass.simpleName}: ${e.message}"); null
    }

    @Test fun live() {
        assumeTrue(System.getenv("LIVE_TESTS") == "1")
        val s = Settings()
        val syms = listOf("AAPL", "MSFT", "NVDA", "AMZN", "GOOGL", "SAP.DE", "SIE.DE")
        val stocks = syms.mapNotNull { sym -> step("Yahoo $sym") { Yahoo.chart(sym, "5y") }?.also { p("     ${it.name} | ${it.currency} | ${it.exchange} | ${it.series.size} Kurse") } }
        val benches = listOf("^GSPC", "^GDAXI").mapNotNull { b -> step("Yahoo $b") { Bench(b, Yahoo.chart(b, "5y").series) } }.associateBy { it.symbol }
        step("Yahoo-Suche 'BASF'") { Yahoo.search("BASF").take(3).also { p("     $it") } }
        val start = LocalDate.now().minusYears(5).toEpochDay()
        val vix = step("FRED VIXCLS") { Fred.fetch(Fred.VIX, start).also { p("     ${it.size} Werte, letzter ${it.last()}") } }
        val curve = step("FRED T10Y2Y") { Fred.fetch(Fred.CURVE, start).also { p("     ${it.size} Werte, letzter ${it.last()}") } }
        val tickers = step("SEC Ticker-Liste") { Sec.parseTickers(Sec.fetchTickerJson("")).also { p("     ${it.size} Ticker") } }
        val funds = HashMap<String, de.tsi.app.core.Fundamentals>()
        if (tickers != null) for (sym in listOf("AAPL", "AMZN", "GOOGL", "NVDA")) {
            val cik = tickers[sym] ?: continue
            step("SEC $sym") { Sec.fundamentals(cik, "") }?.let {
                funds[sym] = it
                p("     GP=${it.grossProfit} Assets=${it.assets} EPS=${it.eps} GP/A=${it.gpa} Stand=${it.asOf}")
            }
        }
        val ctx = MarketContext(benches, vix, curve)
        for (d: StockData in stocks) {
            step("Analyse ${d.symbol}") {
                val a = Analysis.build(d, ctx, funds[d.symbol], s)!!
                p("     Score=${"%.1f".format(a.score)} ${a.rec?.label} | Faktoren ${a.result.used} | Stress=${a.result.stress} | " +
                    a.result.parts.joinToString { "${it.factor.key}=${"%.3f".format(it.raw)}" })
            }
        }
        step("Backtest") {
            val r = Backtest.run(stocks, ctx, s)!!
            p("     Aktien=${r.stocks} Perioden=${r.periods} Beob=${r.obs} IC=${"%.3f".format(r.meanIc)} t=${"%.2f".format(r.icT)} " +
                "Treffer=${"%.3f".format(r.hitRate)} (n=${r.hitN}) Spread=${"%.4f".format(r.spreadMean)} TSI-IC=${"%.3f".format(r.tsiMeanIc)}")
        }
        runCatching { File("build/live-report.txt").apply { parentFile?.mkdirs() }.writeText(log.toString()) }
    }
}
