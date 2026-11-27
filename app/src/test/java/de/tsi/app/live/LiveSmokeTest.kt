package de.tsi.app.live

import de.tsi.app.core.Analysis
import de.tsi.app.core.Backtest
import de.tsi.app.core.Bench
import de.tsi.app.core.Benchmarks
import de.tsi.app.core.Cboe
import de.tsi.app.core.Fred
import de.tsi.app.core.Macro
import de.tsi.app.core.Treasury
import de.tsi.app.core.Fundamentals
import de.tsi.app.core.MarketContext
import de.tsi.app.core.Net
import de.tsi.app.core.Prices
import de.tsi.app.core.Sec
import de.tsi.app.core.Settings
import de.tsi.app.core.StockData
import de.tsi.app.core.Stooq
import de.tsi.app.core.Yahoo
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/**
 * Diagnose gegen die echten Quellen (nur CI, LIVE_TESTS=1). Schlägt nie fehl, sondern protokolliert.
 * Achtung: Die CI läuft in einem Rechenzentrum; dort sperren Anbieter häufiger als bei Mobilfunk-IPs.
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
        p("--- Yahoo")
        val path = "/v8/finance/chart/AAPL?range=5d&interval=1d"
        step("Yahoo query2 + App-UA") { Net.get("https://query2.finance.yahoo.com$path", mapOf("User-Agent" to Net.APP_UA)).length }
        step("Yahoo query1 + App-UA") { Net.get("https://query1.finance.yahoo.com$path", mapOf("User-Agent" to Net.APP_UA)).length }
        step("Yahoo query1 + Browser-UA") { Net.get("https://query1.finance.yahoo.com$path", mapOf("User-Agent" to Net.BROWSER_UA)).length }
        step("Yahoo Cookie/Crumb-Ablauf") { Yahoo.crumbCheck().also { p("     $it") } }
        step("Yahoo kombiniert") { Yahoo.chart("AAPL", "5d").series.size.also { p("     Variante: ${Yahoo.strategyNames[Yahoo.preferred]}") } }
        step("Yahoo-Suche 'BASF'") { Yahoo.search("BASF").take(3).also { p("     $it") } }
        for (sym in listOf("AAPL", "SAP.DE", "JPM")) {
            step("Yahoo-Fundamentaldaten roh $sym") { Yahoo.raw(Yahoo.fundamentalsPath(sym)).also { p("     ${it.take(260)}") }.length }
            step("Yahoo-Fundamentaldaten $sym") {
                val f = Yahoo.fundamentals(sym, if (sym.endsWith(".DE")) "EUR" else "USD")
                p("     ${f?.let { "GP=${it.grossProfit} Assets=${it.assets} EPS=${it.eps} GP/A=${it.gpa} Stand=${it.asOf} ${it.currency}" } ?: "keine Daten"}")
            }
        }
        p("--- Stooq (Rohantwort)")
        step("Stooq roh aapl.us") {
            val r = Net.request("https://stooq.com/q/d/l/?s=aapl.us&i=d", mapOf("User-Agent" to Net.APP_UA))
            p("     HTTP ${r.code}: ${r.body.take(200).replace("\n", " | ")}")
        }
        step("Stooq AAPL") { Stooq.chart("AAPL", 1, "").series.size }
        p("--- VIX und Zinsstruktur")
        val start = LocalDate.now().minusYears(5).toEpochDay()
        step("CBOE VIX") { Cboe.vix(start).also { p("     ${it.size} Werte, letzter ${it.last()}") } }
        step("Treasury 10J-2J") { Treasury.curve10y2y(LocalDate.now().minusYears(2).toEpochDay()).also { p("     ${it.size} Werte, letzter ${it.last()}") } }
        step("FRED T10Y2Y") { Fred.fetch(Fred.CURVE, start).also { p("     ${it.size} Werte") } }
        val vix = step("VIX-Kette") { Macro.vix(start).also { p("     ${it.size} Werte") } }
        val curveP = step("Zinskurven-Kette") { Macro.curve(LocalDate.now().minusYears(2).toEpochDay()).also { p("     ${it.second}: ${it.first.size} Werte, letzter ${it.first.last()}") } }
        val curve = curveP?.first

        p("--- Gesamtkette wie in der App")
        val syms = listOf("AAPL", "MSFT", "NVDA", "AMZN", "GOOGL", "SAP.DE", "SIE.DE", "ALV.DE")
        val stocks = syms.mapNotNull { sym ->
            step("Kurse $sym") { Prices.chart(sym, 5, "") }?.also { p("     ${it.name} | ${it.currency} | ${it.exchange} | ${it.series.size} Kurse") }
        }
        val benches = listOf("^GSPC", "^GDAXI").mapNotNull { b -> step("Index $b") { Bench(b, Prices.chart(b, 5, Benchmarks.name(b)).series) } }
            .associateBy { it.symbol }

        val contact = System.getenv("SEC_CONTACT").orEmpty()
        val funds = HashMap<String, Fundamentals>()
        for (d in stocks) step("Fundamentaldaten ${d.symbol}") { Yahoo.fundamentals(d.symbol, d.currency)?.let { funds[d.symbol] = it } ?: error("keine") }
        step("SEC ohne Kontakt-E-Mail (erwartet: 403)") { Sec.fetchTickerJson("").length }
        if (contact.isBlank()) {
            p("SKIP SEC mit Kontakt: Repository-Secret SEC_CONTACT nicht gesetzt")
        } else {
            val tickers = step("SEC Ticker-Liste (mit Kontakt)") { Sec.parseTickers(Sec.fetchTickerJson(contact)).also { p("     ${it.size} Ticker") } }
            if (tickers != null) for (sym in listOf("AAPL", "AMZN", "GOOGL", "NVDA")) {
                val cik = tickers[sym] ?: continue
                step("SEC $sym") { Sec.fundamentals(cik, contact) }?.let {
                    p("     GP=${it.grossProfit} Assets=${it.assets} EPS=${it.eps} GP/A=${it.gpa} Stand=${it.asOf}")
                }
            }
        }
        val ctx = MarketContext(benches, vix, curve, curveP?.second ?: "")
        for (d: StockData in stocks) {
            step("Analyse ${d.symbol}") {
                val a = Analysis.build(d, ctx, funds[d.symbol], s) ?: error("zu wenig Daten")
                p("     Score=${"%.1f".format(a.score)} ${a.rec?.label} | Faktoren ${a.result.used} | Stress=${a.result.stress} | " +
                    a.result.parts.joinToString { "${it.factor.key}=${"%.3f".format(it.raw)}" })
            }
        }
        step("Backtest") {
            val r = Backtest.run(stocks, ctx, s) ?: error("keine Daten")
            p("     Aktien=${r.stocks} Perioden=${r.periods} Beob=${r.obs} IC=${"%.3f".format(r.meanIc)} t=${"%.2f".format(r.icT)} " +
                "Treffer=${"%.3f".format(r.hitRate)} (n=${r.hitN}) Spread=${"%.4f".format(r.spreadMean)} TSI-IC=${"%.3f".format(r.tsiMeanIc)}")
        }
        runCatching { File("build/live-report.txt").apply { parentFile?.mkdirs() }.writeText(log.toString()) }
    }
}
