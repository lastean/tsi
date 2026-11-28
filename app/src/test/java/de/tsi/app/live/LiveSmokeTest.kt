package de.tsi.app.live

import de.tsi.app.core.Analysis
import de.tsi.app.core.Backtest
import de.tsi.app.core.Bench
import de.tsi.app.core.Benchmarks
import de.tsi.app.core.Cboe
import de.tsi.app.core.Fred
import de.tsi.app.core.GoogleNews
import de.tsi.app.core.Macro
import de.tsi.app.core.News
import de.tsi.app.core.Treasury
import de.tsi.app.core.Fundamentals
import de.tsi.app.core.MarketContext
import de.tsi.app.core.Net
import de.tsi.app.core.Prices
import de.tsi.app.core.Sec
import de.tsi.app.core.Settings
import de.tsi.app.core.StockData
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
        p("--- Neu in 1.2: Branche, Nachrichten, Termine, Dividenden, Kennzahlen")
        for (sym in listOf("AAPL", "SAP.DE", "ALV.DE")) {
            step("Branche $sym") { Yahoo.profile(sym)?.let { "${it.sector} / ${it.industry}" }.also { p("     $it") } ?: error("keine Branche im Suchergebnis") }
        }
        step("Yahoo-News AAPL") { Yahoo.news("AAPL").also { p("     ${it.size} Meldungen; erste: ${it.firstOrNull()?.let { n -> "${n.title} | ${n.publisher}" }}") }.size }
        step("Google News 'SAP Aktie'") { GoogleNews.search("SAP Aktie").also { p("     ${it.size} Meldungen; erste: ${it.firstOrNull()?.let { n -> "${n.title} | ${n.publisher} | ${n.time}" }}") }.size }
        step("News-Kette Siemens") { News.forStock("SIE.DE", "Siemens Aktiengesellschaft").size.also { p("     $it Meldungen zusammengeführt") } }
        step("Termine roh ohne Crumb AAPL") {
            val r = Net.request("https://query2.finance.yahoo.com" + Yahoo.calendarPath("AAPL"), mapOf("User-Agent" to Net.APP_UA))
            p("     HTTP ${r.code}: ${r.body.take(160)}")
        }
        for (sym in listOf("AAPL", "SAP.DE")) {
            step("Termine $sym") {
                val c = Yahoo.calendar(sym) ?: error("keine")
                p("     Zahlen ${c.earnings} geschätzt=${c.earningsEstimate} ExDiv=${c.exDividend} Zahltag=${c.dividendDate}")
            }
        }
        for (sym in listOf("AAPL", "SAP.DE")) {
            step("Dividenden $sym") { Yahoo.chart(sym, "2y").dividends.also { p("     ${it.size} Zahlungen, letzte ${if (it.size > 0) it.last() else "–"}") }.size }
            step("Kennzahlen $sym") {
                val f = Yahoo.fundamentals(sym, if (sym.endsWith(".DE")) "EUR" else "USD") ?: error("keine")
                p("     Umsatz=${f.revenue} Netto=${f.netIncome} EK=${f.equity} Aktien=${f.shares} EPS-Jahre=${f.epsAnnual} Ø=${f.epsNorm} letztesQuartal=${f.lastPeriod}")
            }
        }
        p("--- KI-News-Radar (Anthropic-SDK)")
        val radarNews = runCatching { News.forStock("SAP.DE", "SAP SE") }.getOrDefault(emptyList())
        step("Radar mit ungültigem Schlüssel (erwartet: 401, kostenlos)") {
            try {
                de.tsi.app.core.NewsRadar.analyze("sk-ant-ungueltig-ci-test", de.tsi.app.core.NewsRadar.MODEL_OPUS, "SAP SE", "SAP.DE", radarNews, "Testdaten")
                "unerwartet erfolgreich"
            } catch (e: de.tsi.app.core.RadarException) {
                p("     Meldung: ${e.message}"); if (e.message?.contains("401") != true) throw e; "ok"
            }
        }
        val realKey = System.getenv("ANTHROPIC_API_KEY").orEmpty()
        if (realKey.isBlank()) p("SKIP Radar mit echtem Schlüssel: Repository-Secret ANTHROPIC_API_KEY nicht gesetzt")
        else step("Radar mit echtem Schlüssel (SAP)") {
            val r = de.tsi.app.core.NewsRadar.analyze(realKey, de.tsi.app.core.NewsRadar.MODEL_OPUS, "SAP SE", "SAP.DE", radarNews)
            p("     ${r.tone} / Risiko ${r.risk} / Sicherheit ${r.confidence} · ${r.events.size} Ereignisse · ${r.inputTokens}+${r.outputTokens} Tokens ≈ ${"%.4f".format(r.costUsd)} $ · ${r.model}")
            p("     ${r.summary}")
            r.rec?.let { rec ->
                p("     Neueinstieg: ${rec.newPosition} · Im Depot: ${rec.existingPosition}")
                rec.reasons.forEach { p("     + [${it.basis}/${it.direction}] ${it.text}") }
                rec.counterpoints.forEach { p("     - $it") }
                p("     Beobachten: ${rec.watch}")
            }
        }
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
        val profiles = stocks.associate { it.symbol to runCatching { Yahoo.profile(it.symbol) }.getOrNull() }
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
                val a = Analysis.build(d, ctx, funds[d.symbol], s, profiles[d.symbol]) ?: error("zu wenig Daten")
                if (d.symbol == "SAP.DE") {
                    p("     ===== Datenpaket für die KI (SAP) =====")
                    de.tsi.app.core.RadarContext.text(a, null).lines().forEach { p("     | $it") }
                }
                a.valuation?.let { v -> p("     Bewertung: ${v.sectorDe} Richtwert=${v.refPe} KGV=${"%.1f".format(v.pe)} normalisiert=${v.normalized} roh=${"%.4f".format(v.raw)} · MCap=${"%.3g".format(a.marketCap)} KBV=${"%.2f".format(a.priceToBook)} DivRendite=${"%.4f".format(a.dividendYield)}") }
                p("     Score=${"%.1f".format(a.score)} ${a.rec?.label} | Faktoren ${a.result.used} | Stress=${a.result.stress} | " +
                    a.result.parts.joinToString { "${it.factor.key}=${"%.3f".format(it.raw)}" })
            }
        }
        step("Backtest") {
            val r = Backtest.run(stocks, ctx, s) ?: error("keine Daten")
            p("     Aktien=${r.stocks} Perioden=${r.periods} Beob=${r.obs} IC=${"%.3f".format(r.meanIc)} t=${"%.2f".format(r.icT)} " +
                "Treffer=${"%.3f".format(r.hitRate)} (n=${r.hitN}) Spread=${"%.4f".format(r.spreadMean)} TSI-IC=${"%.3f".format(r.tsiMeanIc)}")
        }
        p("--- Neu in 1.6: Top Potential (Spark-Kursabruf, Berichte)")
        for (region in de.tsi.app.core.Region.entries) {
            val syms = de.tsi.app.core.Universe.of(region).map { it.symbol } + de.tsi.app.core.Universe.benches(region)
            val data = HashMap<String, de.tsi.app.core.Series>()
            var fails = 0
            val t0 = System.currentTimeMillis()
            for (ch in syms.chunked(de.tsi.app.core.Spark.MAX_SYMBOLS)) {
                try { data.putAll(de.tsi.app.core.Spark.fetch(ch, "2y")) } catch (e: Exception) { fails++; if (fails <= 2) p("     Spark-Fehler: ${e.message}") }
            }
            p("     ${region.label}: ${data.size}/${syms.size} Reihen in ${System.currentTimeMillis() - t0} ms, $fails fehlgeschlagene Anfragen")
            step("Top Potential ${region.label}") {
                val scan = de.tsi.app.core.Discovery.evaluate(region, data, s)
                p("     Kandidaten ${scan.candidates.size}, übersprungen ${scan.skipped}, ausgeblendet (Kurs unbewegt) ${scan.candidates.count { it.pinned }}")
                scan.lookback.forEach { (h, lb) -> p("     Rückblick ${h.label}: ${lb?.let { "n=${it.periods} IC=${"%.3f".format(it.meanIc)} t=${"%.2f".format(it.t)} → ${it.verdict}" }}") }
                de.tsi.app.core.Horizon.entries.forEach { h ->
                    val top = scan.candidates.filter { !it.pinned }.map { it to de.tsi.app.core.Discovery.score(it, h, s, de.tsi.app.core.Discovery.stressFor(scan, it.entry, s, Double.NaN)).score }
                        .filter { !it.second.isNaN() }.sortedByDescending { it.second }.take(5)
                    p("     Top 5 ${h.label}: " + top.joinToString { "${it.first.symbol} ${"%.0f".format(it.second)}" })
                }
            }
            step("Berichte ${region.label}") {
                val items = de.tsi.app.core.Reports.fetch(region)
                val m = de.tsi.app.core.Reports.assign(items, de.tsi.app.core.Universe.of(region))
                p("     ${items.size} Schlagzeilen, ${m.size} Aktien zugeordnet; meistgenannt: " +
                    m.entries.sortedByDescending { it.value.count }.take(5).joinToString { "${it.key} ${it.value.count}" })
            }
        }
        runCatching { File("build/live-report.txt").apply { parentFile?.mkdirs() }.writeText(log.toString()) }
    }
}
