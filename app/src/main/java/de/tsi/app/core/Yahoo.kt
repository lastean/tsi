package de.tsi.app.core

import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

data class SearchHit(val symbol: String, val name: String, val exchange: String, val type: String)

/** Inoffizielle, öffentliche Yahoo-Finance-Endpunkte (kein API-Schlüssel nötig). */
object Yahoo {
    private val headers = mapOf("User-Agent" to Net.BROWSER_UA, "Accept" to "application/json")

    private fun getWithFallback(path: String): String = try {
        Net.get("https://query1.finance.yahoo.com$path", headers)
    } catch (e: HttpException) {
        if (e.code == 404) throw e
        Net.get("https://query2.finance.yahoo.com$path", headers)
    } catch (e: IOException) {
        Net.get("https://query2.finance.yahoo.com$path", headers)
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
