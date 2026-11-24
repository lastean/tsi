package de.tsi.app

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class ChartData(
    val symbol: String,
    val longName: String,
    val currency: String,
    val exchange: String,
    val times: LongArray,
    val closes: DoubleArray,
)

data class SearchHit(val symbol: String, val name: String, val exchange: String, val type: String)

/** Inoffizielle, öffentliche Yahoo-Finance-Endpunkte (kein API-Schlüssel nötig). */
object YahooApi {
    private const val UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 15_000
        conn.setRequestProperty("User-Agent", UA)
        conn.setRequestProperty("Accept", "application/json")
        try {
            val code = conn.responseCode
            if (code == 404) throw IOException("Symbol nicht gefunden")
            if (code !in 200..299) throw IOException("Serverfehler (HTTP $code)")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun getWithFallback(path: String): String = try {
        get("https://query1.finance.yahoo.com$path")
    } catch (e: IOException) {
        if (e.message == "Symbol nicht gefunden") throw e
        get("https://query2.finance.yahoo.com$path")
    }

    private fun JSONObject.str(key: String): String =
        if (!has(key) || isNull(key)) "" else optString(key, "")

    fun chart(symbol: String, range: String = "2y"): ChartData {
        val enc = URLEncoder.encode(symbol, "UTF-8")
        val body = getWithFallback("/v8/finance/chart/$enc?range=$range&interval=1d&includePrePost=false")
        val root = JSONObject(body).getJSONObject("chart")
        val results = root.optJSONArray("result")
        if (results == null || results.length() == 0) {
            val err = root.optJSONObject("error")?.str("description")
            throw IOException(if (err.isNullOrBlank()) "Keine Daten" else err)
        }
        val r = results.getJSONObject(0)
        val meta = r.getJSONObject("meta")
        val ts = r.optJSONArray("timestamp") ?: throw IOException("Keine Kursdaten")
        val closeArr = r.getJSONObject("indicators").getJSONArray("quote")
            .getJSONObject(0).getJSONArray("close")
        val t = ArrayList<Long>(ts.length())
        val c = ArrayList<Double>(ts.length())
        for (i in 0 until minOf(ts.length(), closeArr.length())) {
            if (closeArr.isNull(i)) continue
            val v = closeArr.optDouble(i, Double.NaN)
            if (v.isNaN() || v <= 0.0) continue
            t.add(ts.getLong(i)); c.add(v)
        }
        val name = meta.str("longName").ifBlank { meta.str("shortName") }.ifBlank { symbol }
        return ChartData(
            symbol = meta.str("symbol").ifBlank { symbol },
            longName = name,
            currency = meta.str("currency"),
            exchange = meta.str("fullExchangeName").ifBlank { meta.str("exchangeName") },
            times = t.toLongArray(),
            closes = c.toDoubleArray(),
        )
    }

    fun search(query: String): List<SearchHit> {
        val enc = URLEncoder.encode(query, "UTF-8")
        val body = getWithFallback(
            "/v1/finance/search?q=$enc&quotesCount=12&newsCount=0&listsCount=0&lang=de-DE&region=DE"
        )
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
