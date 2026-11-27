package de.tsi.app.core

import org.json.JSONObject
import java.time.LocalDate
import kotlin.math.abs

/**
 * SEC EDGAR XBRL-API (data.sec.gov): offizielle, kostenlose US-Fundamentaldaten.
 * Die SEC verlangt einen aussagekräftigen User-Agent; eine Kontakt-E-Mail ist optional einstellbar.
 */
object Sec {
    fun userAgent(contact: String): String =
        if (contact.isBlank()) "TSI-Trends/1.2 (Android app; private non-commercial use)"
        else "TSI-Trends/1.2 ${contact.trim()}"

    private fun headers(contact: String) = mapOf("User-Agent" to userAgent(contact), "Accept" to "application/json")

    fun fetchTickerJson(contact: String): String =
        Net.get("https://www.sec.gov/files/company_tickers.json", headers(contact))

    fun parseTickers(body: String): Map<String, Long> {
        val o = JSONObject(body)
        val m = HashMap<String, Long>()
        for (k in o.keys()) {
            val e = o.optJSONObject(k) ?: continue
            val t = e.optString("ticker", "").uppercase()
            if (t.isNotEmpty() && !m.containsKey(t)) m[t] = e.optLong("cik_str")
        }
        return m
    }

    /** Datumsangaben als Epoch-Tage. */
    class Fact(val start: Long?, val end: Long, val value: Double, val filed: Long)
    class Value(val v: Double, val end: Long) {
        val endDate: String get() = LocalDate.ofEpochDay(end).toString()
    }

    private fun day(s: String): Long? = runCatching { LocalDate.parse(s).toEpochDay() }.getOrNull()

    fun parseFacts(body: String, unit: String): List<Fact> {
        val units = JSONObject(body).optJSONObject("units") ?: return emptyList()
        val arr = units.optJSONArray(unit) ?: return emptyList()
        val out = ArrayList<Fact>(arr.length())
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val end = day(e.optString("end", "")) ?: continue
            val v = e.optDouble("val", Double.NaN)
            if (v.isNaN()) continue
            out += Fact(if (e.has("start")) day(e.optString("start")) else null, end, v, day(e.optString("filed", "")) ?: 0L)
        }
        return out
    }

    /**
     * Wert der letzten 12 Monate (TTM) einer Stromgröße:
     * letztes Geschäftsjahr + laufendes Jahr bis dato − Vorjahreszeitraum. Fallback: letztes Geschäftsjahr.
     */
    fun ttm(facts: List<Fact>): Value? {
        val dur = facts.filter { it.start != null }
            .groupBy { it.start to it.end }
            .map { (_, g) -> g.maxBy { it.filed } }
        fun days(f: Fact) = f.end - f.start!!
        val annual = dur.filter { days(it) in 350..380 }.maxByOrNull { it.end } ?: return null
        val ytd = dur.filter { days(it) in 80..300 && it.end > annual.end && (it.start!! - annual.end) in 0..10 }
            .maxByOrNull { it.end }
        if (ytd != null) {
            val target = ytd.end - 365
            val prior = dur.filter { abs(days(it) - days(ytd)) <= 10 && abs(it.end - target) <= 10 }
                .minByOrNull { abs(it.end - target) }
            if (prior != null) return Value(annual.value + ytd.value - prior.value, ytd.end)
        }
        return Value(annual.value, annual.end)
    }

    fun latestInstant(facts: List<Fact>): Value? =
        facts.filter { it.start == null }.maxWithOrNull(compareBy<Fact> { it.end }.thenBy { it.filed })
            ?.let { Value(it.value, it.end) }

    private fun concept(cik: Long, tag: String, contact: String): String? = try {
        Net.get("https://data.sec.gov/api/xbrl/companyconcept/CIK${"%010d".format(cik)}/us-gaap/$tag.json", headers(contact))
    } catch (e: HttpException) {
        if (e.code == 404) null else throw e
    }

    private fun newest(cik: Long, tags: List<String>, unit: String, contact: String, today: Long, f: (List<Fact>) -> Value?): Value? {
        var best: Value? = null
        for (tag in tags) {
            val v = concept(cik, tag, contact)?.let { f(parseFacts(it, unit)) } ?: continue
            if (best == null || v.end > best.end) best = v
            if (today - v.end < 200) break
        }
        return best
    }

    fun fundamentals(cik: Long, contact: String, today: Long = LocalDate.now().toEpochDay()): Fundamentals {
        var gp = newest(cik, listOf("GrossProfit"), "USD", contact, today, ::ttm)
        if (gp == null || today - gp.end > 200) {
            val rev = newest(
                cik, listOf("RevenueFromContractWithCustomerExcludingAssessedTax", "Revenues", "SalesRevenueNet"),
                "USD", contact, today, ::ttm,
            )
            val cost = if (rev == null) null else newest(
                cik, listOf("CostOfRevenue", "CostOfGoodsAndServicesSold", "CostOfGoodsSold"), "USD", contact, today, ::ttm,
            )
            if (rev != null && cost != null && abs(rev.end - cost.end) <= 10 && (gp == null || rev.end > gp.end)) {
                gp = Value(rev.v - cost.v, rev.end)
            }
        }
        val assets = newest(cik, listOf("Assets"), "USD", contact, today, ::latestInstant)
        val eps = newest(cik, listOf("EarningsPerShareDiluted", "EarningsPerShareBasic"), "USD/shares", contact, today, ::ttm)
        val asOf = listOfNotNull(gp, assets, eps).maxByOrNull { it.end }?.endDate ?: ""
        return Fundamentals(gp?.v ?: Double.NaN, assets?.v ?: Double.NaN, eps?.v ?: Double.NaN, asOf, "SEC EDGAR", "USD")
    }
}
