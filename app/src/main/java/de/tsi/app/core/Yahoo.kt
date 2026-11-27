package de.tsi.app.core

import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

data class SearchHit(val symbol: String, val name: String, val exchange: String, val type: String)

/** Inoffizielle, öffentliche Yahoo-Finance-Endpunkte (kein API-Schlüssel nötig). */
object Yahoo {
    private const val Q1 = "https://query1.finance.yahoo.com"
    private const val Q2 = "https://query2.finance.yahoo.com"

    // Cookie/Crumb-Ablauf (wie yfinance), falls Yahoo einfache Abrufe drosselt
    @Volatile private var cookie: String? = null
    @Volatile private var crumb: String? = null

    /** Zuletzt erfolgreiche Abrufvariante wird zuerst probiert. */
    @Volatile var preferred = 0
        private set
    val strategyNames = listOf("query2 + App-Kennung", "query1 + App-Kennung", "query2 + Cookie/Crumb", "query1 + Browser-Kennung")

    @Synchronized
    private fun ensureCrumb() {
        if (crumb != null) return
        val r1 = Net.request("https://fc.yahoo.com", mapOf("User-Agent" to Net.BROWSER_UA), followRedirects = false)
        val ck = r1.header("Set-Cookie").map { it.substringBefore(';') }.filter { it.contains('=') }.joinToString("; ")
        if (ck.isBlank()) throw IOException("Yahoo: kein Cookie erhalten")
        val r2 = Net.request("$Q1/v1/test/getcrumb", mapOf("User-Agent" to Net.BROWSER_UA, "Cookie" to ck))
        val c = r2.body.trim()
        if (r2.code !in 200..299 || c.isEmpty() || c.contains('<') || c.contains('{')) throw HttpException(r2.code, "Yahoo-Crumb: " + Net.message(r2.code))
        cookie = ck; crumb = c
    }

    /** Nur zur Diagnose: Cookie/Crumb-Ablauf einzeln prüfen. */
    fun crumbCheck(): String { crumb = null; cookie = null; ensureCrumb(); return "Crumb erhalten (${crumb?.length} Zeichen)" }

    private fun attempt(strategy: Int, path: String): String = when (strategy) {
        0 -> Net.get(Q2 + path, mapOf("User-Agent" to Net.APP_UA, "Accept" to "application/json"))
        1 -> Net.get(Q1 + path, mapOf("User-Agent" to Net.APP_UA, "Accept" to "application/json"))
        3 -> Net.get(Q1 + path, mapOf("User-Agent" to Net.BROWSER_UA, "Accept" to "application/json"))
        else -> {
            ensureCrumb()
            val sep = if (path.contains('?')) "&" else "?"
            try {
                Net.get(Q2 + path + sep + "crumb=" + URLEncoder.encode(crumb, "UTF-8"),
                    mapOf("User-Agent" to Net.BROWSER_UA, "Accept" to "application/json", "Cookie" to (cookie ?: "")))
            } catch (e: HttpException) {
                if (e.code == 401 || e.code == 403) { crumb = null; cookie = null }
                throw e
            }
        }
    }

    private fun getWithFallback(path: String): String {
        var last: Exception? = null
        val n = strategyNames.size
        val order = (0 until n).map { (preferred + it) % n }
        for (st in order) {
            try {
                return attempt(st, path).also { preferred = st }
            } catch (e: HttpException) {
                if (e.code == 404) throw e
                last = e
            } catch (e: IOException) {
                last = e
            }
        }
        throw last ?: IOException("Yahoo nicht erreichbar")
    }

    internal fun JSONObject.str(key: String): String =
        if (!has(key) || isNull(key)) "" else optString(key, "")

    fun chart(symbol: String, range: String): StockData {
        val enc = URLEncoder.encode(symbol, "UTF-8")
        return parseChart(getWithFallback("/v8/finance/chart/$enc?range=$range&interval=1d&includePrePost=false"), symbol)
    }

    fun parseChart(body: String, symbol: String): StockData {
        val root = JSONObject(body).getJSONObject("chart")
        val results = root.optJSONArray("result")
        if (results == null || results.length() == 0) {
            val err = root.optJSONObject("error")?.str("description")
            throw IOException(if (err.isNullOrBlank()) "Keine Daten" else err)
        }
        val r = results.getJSONObject(0)
        val meta = r.getJSONObject("meta")
        val ts = r.optJSONArray("timestamp") ?: throw IOException("Keine Kursdaten")
        val closeArr = r.getJSONObject("indicators").getJSONArray("quote").getJSONObject(0).getJSONArray("close")
        val t = ArrayList<Long>(ts.length())
        val c = ArrayList<Double>(ts.length())
        for (i in 0 until minOf(ts.length(), closeArr.length())) {
            if (closeArr.isNull(i)) continue
            val v = closeArr.optDouble(i, Double.NaN)
            if (v.isNaN() || v <= 0.0) continue
            val time = ts.getLong(i)
            if (t.isNotEmpty() && time <= t.last()) continue
            t.add(time); c.add(v)
        }
        if (t.size < 2) throw IOException("Keine Kursdaten")
        return StockData(
            symbol = meta.str("symbol").ifBlank { symbol },
            name = meta.str("longName").ifBlank { meta.str("shortName") }.ifBlank { symbol },
            currency = meta.str("currency"),
            exchange = meta.str("fullExchangeName").ifBlank { meta.str("exchangeName") },
            series = Series(t.toLongArray(), c.toDoubleArray()),
        )
    }

    /** Rohabruf eines Pfads über alle Varianten (für Diagnose). */
    fun raw(path: String): String = getWithFallback(path)

    private val fundTypes = listOf(
        "trailingGrossProfit", "annualGrossProfit", "quarterlyTotalAssets", "annualTotalAssets",
        "trailingDilutedEPS", "annualDilutedEPS",
    )

    fun fundamentalsPath(symbol: String): String {
        val enc = URLEncoder.encode(symbol, "UTF-8")
        val now = System.currentTimeMillis() / 1000
        val p1 = now - 4L * 365 * 86_400
        return "/ws/fundamentals-timeseries/v1/finance/timeseries/$enc?symbol=$enc&type=${fundTypes.joinToString(",")}&period1=$p1&period2=$now"
    }

    /** Fundamentaldaten über die Zeitreihen-Schnittstelle (wie yfinance); null = keine Daten vorhanden. */
    fun fundamentals(symbol: String, priceCurrency: String): Fundamentals? =
        parseFundamentals(getWithFallback(fundamentalsPath(symbol)), priceCurrency)

    fun parseFundamentals(body: String, priceCurrency: String): Fundamentals? {
        val res = JSONObject(body).optJSONObject("timeseries")?.optJSONArray("result") ?: return null
        class Pt(val date: String, val v: Double, val cur: String)
        val latest = HashMap<String, Pt>()
        for (i in 0 until res.length()) {
            val o = res.optJSONObject(i) ?: continue
            val type = o.optJSONObject("meta")?.optJSONArray("type")?.optString(0) ?: continue
            if (type.isBlank()) continue
            val arr = o.optJSONArray(type) ?: continue
            for (j in 0 until arr.length()) {
                val e = arr.optJSONObject(j) ?: continue
                val raw = e.optJSONObject("reportedValue")?.optDouble("raw", Double.NaN) ?: Double.NaN
                if (raw.isNaN()) continue
                val d = e.str("asOfDate")
                val prev = latest[type]
                if (prev == null || d > prev.date) latest[type] = Pt(d, raw, e.str("currencyCode"))
            }
        }
        val gp = latest["trailingGrossProfit"] ?: latest["annualGrossProfit"]
        val assets = latest["quarterlyTotalAssets"] ?: latest["annualTotalAssets"]
        val eps = latest["trailingDilutedEPS"] ?: latest["annualDilutedEPS"]
        if (gp == null && assets == null && eps == null) return null
        // Kennzahlen nur verwenden, wenn die Währungen zusammenpassen (z. B. kein USD-Gewinn zu EUR-Kurs)
        val gpaOk = gp != null && assets != null && (gp.cur.isBlank() || assets.cur.isBlank() || gp.cur == assets.cur)
        val epsOk = eps != null && (eps.cur.isBlank() || priceCurrency.isBlank() || eps.cur == priceCurrency)
        val asOf = listOfNotNull(gp, assets, eps).maxOf { it.date }
        return Fundamentals(
            grossProfit = if (gpaOk) gp!!.v else Double.NaN,
            assets = if (gpaOk) assets!!.v else Double.NaN,
            eps = if (epsOk) eps!!.v else Double.NaN,
            asOf = asOf,
            source = "Yahoo Finance",
            currency = (gp?.cur ?: assets?.cur ?: eps?.cur ?: "").ifBlank { priceCurrency },
        )
    }

    fun search(query: String): List<SearchHit> {
        val enc = URLEncoder.encode(query, "UTF-8")
        return parseSearch(getWithFallback("/v1/finance/search?q=$enc&quotesCount=12&newsCount=0&listsCount=0&lang=de-DE&region=DE"))
    }

    fun parseSearch(body: String): List<SearchHit> {
        val quotes = JSONObject(body).optJSONArray("quotes") ?: return emptyList()
        val out = ArrayList<SearchHit>()
        for (i in 0 until quotes.length()) {
            val q = quotes.optJSONObject(i) ?: continue
            val sym = q.str("symbol")
            if (sym.isBlank()) continue
            val type = q.str("quoteType")
            if (type !in setOf("EQUITY", "ETF", "INDEX", "MUTUALFUND", "CRYPTOCURRENCY")) continue
            out += SearchHit(
                symbol = sym,
                name = q.str("longname").ifBlank { q.str("shortname") }.ifBlank { sym },
                exchange = q.str("exchDisp"),
                type = when (type) {
                    "EQUITY" -> "Aktie"; "ETF" -> "ETF"; "INDEX" -> "Index"
                    "MUTUALFUND" -> "Fonds"; else -> "Krypto"
                },
            )
        }
        return out
    }
}
