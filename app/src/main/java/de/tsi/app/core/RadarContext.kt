package de.tsi.app.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Fasst alle Kennzahlen der App zu einer Aktie als Text für die KI-Einschätzung zusammen
 * (Kurs, Trend, Score mit Faktoren, Bewertung, Fundamentaldaten, Dividende, Termine, Marktumfeld, Backtest).
 */
object RadarContext {
    private val de = Locale.GERMANY
    private val day = DateTimeFormatter.ofPattern("dd.MM.yyyy").withZone(ZoneId.of("Europe/Berlin"))

    private fun pct(v: Double, d: Int = 1) = if (v.isNaN() || v.isInfinite()) "–" else String.format(de, "%+.${d}f %%", v * 100)
    private fun pts(v: Double, d: Int = 1) = if (v.isNaN() || v.isInfinite()) "–" else String.format(de, "%+.${d}f %%-Punkte", v * 100)
    private fun num(v: Double, d: Int = 2) = if (v.isNaN() || v.isInfinite()) "–" else String.format(de, "%,.${d}f", v)
    private fun big(v: Double, cur: String): String {
        if (v.isNaN()) return "–"
        val a = kotlin.math.abs(v)
        return when {
            a >= 1e12 -> num(v / 1e12, 2) + " Bio. $cur"
            a >= 1e9 -> num(v / 1e9, 1) + " Mrd. $cur"
            a >= 1e6 -> num(v / 1e6, 0) + " Mio. $cur"
            else -> num(v, 0) + " $cur"
        }.trim()
    }
    private fun date(sec: Long) = day.format(Instant.ofEpochSecond(sec))
    private fun date(d: LocalDate) = String.format(de, "%02d.%02d.%d", d.dayOfMonth, d.monthValue, d.year)

    fun factorText(f: Factor, raw: Double): String = when (f) {
        Factor.MOM -> "${pct(raw)} in 12 Monaten (ohne letzten Monat)"
        Factor.HIGH -> "${num((1 - raw) * 100, 1)} % unter dem 52-Wochen-Hoch"
        Factor.TREND -> "${pct(raw)} Abstand zur 200-Tage-Linie"
        Factor.LOWVOL -> "Schwankung ${num(raw * 100, 0)} % p. a."
        Factor.RS -> "${pts(raw)} ggü. Vergleichsindex in 6 Monaten"
        Factor.TSI -> "TSI ${num(raw, 1)}"
        Factor.QUALITY -> "Bruttogewinn/Bilanzsumme ${num(raw, 2)}"
        Factor.VALUE -> "Gewinnrendite ${pts(raw)} ggü. Richtwert"
        Factor.NEWS -> "frühere KI-Bewertung"
    }

    fun text(a: Analysis, bt: BacktestResult?, nowSec: Long = System.currentTimeMillis() / 1000): String = buildString {
        val cur = a.currency
        a.profile?.let { appendLine("Branche: ${Sectors.german(it.sector)}${if (it.industry.isNotBlank()) " / " + it.industry else ""}") }
        appendLine("Kurs: ${num(a.price)} $cur (heute ${pct(a.changePct / 100, 2)}), Börse ${a.exchange.ifBlank { "unbekannt" }}")
        appendLine("Wertentwicklung: seit Jahresbeginn ${pct(a.perfYtd)}, 1 Jahr ${pct(a.perf1y)}")
        appendLine("52-Wochen-Spanne: ${num(a.low52)} – ${num(a.high52)} $cur (Kurs ${num((1 - a.price / a.high52) * 100, 1)} % unter dem Hoch)")

        val rec = a.rec?.label ?: "nicht berechenbar"
        appendLine("Empfehlungs-Score der App (−100 … +100): ${num(a.score, 0)} ($rec), ${a.result.used} Faktoren aktiv" +
            if (a.result.stress) ", Marktfilter aktiv (Trendfaktoren gedämpft)" else "")
        val parts = a.result.parts.filter { it.active && it.factor != Factor.NEWS }
        if (parts.isNotEmpty()) {
            appendLine("Faktoren (Beitrag −1 … +1):")
            parts.forEach { appendLine("- ${it.factor.label}: ${factorText(it.factor, it.raw)} → ${String.format(de, "%+.2f", it.contribution)}") }
        }
        appendLine("TSI (kurzfristiges Momentum): ${num(a.tsiNow, 1)}, ${a.tsiState.label}" +
            (a.lastCross?.let { c -> "; Signal-Kreuzung " + (if (c.up) "nach oben" else "nach unten") + " vor ${c.daysAgo} Handelstagen" } ?: ""))

        val v = a.valuation
        val f = a.fundamentals
        if (v != null) {
            appendLine("Bewertung: KGV ${num(v.pe, 1)} (" + (if (v.normalized) "auf Ø-Gewinn" else "auf Gewinn der letzten 12 Monate") +
                "), Richtwert-KGV ${v.refPe?.let { num(it, 0) } ?: "nicht sinnvoll"} (${if (v.sectorRelative) "Branche " + v.sectorDe else "Markt"})")
        }
        if (f != null) {
            val rc = f.currency.ifBlank { cur }
            appendLine("Fundamentaldaten (Stand ${f.asOf.ifBlank { "unbekannt" }}, Quelle ${f.source.ifBlank { "Yahoo Finance" }}): " +
                listOf(
                    "Umsatz 12 M ${big(f.revenue, rc)}",
                    "Nettogewinn 12 M ${big(f.netIncome, rc)}",
                    "Bruttomarge ${if (f.revenue > 0) num(f.grossProfit / f.revenue * 100, 1) + " %" else "–"}",
                    "Nettomarge ${if (f.revenue > 0) num(f.netIncome / f.revenue * 100, 1) + " %" else "–"}",
                    "Gewinn je Aktie 12 M ${num(f.eps)} $cur",
                    if (f.epsAnnual.isNotEmpty()) "Gewinn je Aktie der letzten Geschäftsjahre ${f.epsAnnual.takeLast(4).joinToString(" / ") { num(it) }}" else "",
                    "Kurs-Buchwert ${num(a.priceToBook, 1)}",
                    "Marktkapitalisierung ${big(a.marketCap, cur)}",
                ).filter { it.isNotBlank() && !Regex("(^| )–( |$)").containsMatchIn(it) }.joinToString("; "))
        }
        appendLine("Dividende: " + if (a.dividendTtm > 0) "${num(a.dividendTtm)} $cur in 12 Monaten (Rendite ${num(a.dividendYield * 100, 2)} %)" +
            (a.lastDividend?.let { (t, _) -> ", letzte Ausschüttung ${date(t)}" } ?: "") else "keine in den letzten 12 Monaten")

        val cal = a.calendar
        val next = cal?.nextEarnings(nowSec)
        val termine = mutableListOf<String>()
        if (next != null && cal != null) {
            termine += "nächste Quartalszahlen ${date(next)} (in ${(next - nowSec) / 86_400} Tagen, " + (if (cal.earningsEstimate) "von Yahoo geschätzt" else "bestätigt") + ")"
        } else {
            f?.lastPeriod?.let { Schedule.estimate(it) }?.let { w ->
                termine += "nächste Quartalszahlen voraussichtlich ${date(w.from)} – ${date(w.to)} (Schätzung aus dem Berichtsrhythmus)"
            }
        }
        cal?.exDividend?.let { termine += (if (it >= nowSec) "nächster" else "letzter") + " Ex-Dividenden-Tag ${date(it)}" }
        f?.lastPeriod?.takeIf { it.isNotBlank() }?.let { termine += "zuletzt berichtetes Quartal zum $it" }
        appendLine("Termine: " + termine.ifEmpty { listOf("keine bekannt") }.joinToString("; "))

        appendLine("Marktumfeld: Vergleichsindex ${Benchmarks.name(a.benchSymbol)}; Stressphase (Index unter 200-Tage-Linie oder VIX hoch): ${if (a.result.stress) "ja" else "nein"}")
        if (bt != null) {
            val verdict = when {
                bt.icSeries.size < 12 -> "zu wenige Stichtage für ein Urteil"
                bt.icT >= 2 -> "positiver Zusammenhang, aber kleine Stichprobe"
                bt.icT <= -2 -> "negativer Zusammenhang"
                else -> "kein belastbarer Zusammenhang"
            }
            appendLine("Backtest des Empfehlungs-Scores für die Watchlist (${bt.stocks} Aktien, ${bt.periods} Stichtage, ${bt.horizonMonths} Monate Horizont): " +
                "Informationskoeffizient ${num(bt.meanIc, 2)} (t ${num(bt.icT, 1)}), Trefferquote ${num(bt.hitRate * 100, 0)} % → $verdict")
        } else {
            appendLine("Backtest des Empfehlungs-Scores: nicht verfügbar")
        }
    }
}
