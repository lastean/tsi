package de.tsi.app.core

import org.json.JSONObject
import java.net.URLEncoder

/** Wertpapierkennnummern einer Aktie. */
class SecurityIds(val isin: String, val wkn: String, val name: String) {
    fun toJson(): JSONObject = JSONObject().put("i", isin).put("w", wkn).put("n", name)

    companion object {
        fun fromJson(o: JSONObject) = SecurityIds(o.optString("i"), o.optString("w"), o.optString("n"))
    }
}

/**
 * ISIN/WKN über die öffentliche Suche von onvista (ohne Schlüssel). Die Suche liefert bei deutschen Werten das
 * Xetra-Kürzel, bei US-Werten das Kürzel deutscher Börsen (Apple = APC); deshalb Zuordnung über Kürzel UND Namen.
 */
object Ids {
    private const val URL = "https://api.onvista.de/api/v1/instruments/search/facet?searchValue="

    class Hit(val isin: String, val wkn: String, val symbol: String, val name: String)

    fun search(q: String): List<Hit> =
        parse(Net.get(URL + URLEncoder.encode(q, "UTF-8"), mapOf("User-Agent" to Net.APP_UA, "Accept" to "application/json")))

    fun parse(body: String): List<Hit> {
        val facets = JSONObject(body).optJSONArray("facets") ?: return emptyList()
        val out = ArrayList<Hit>()
        for (i in 0 until facets.length()) {
            val f = facets.optJSONObject(i) ?: continue
            if (f.optString("type") != "STOCK") continue
            val res = f.optJSONArray("results") ?: continue
            for (k in 0 until res.length()) {
                val r = res.optJSONObject(k) ?: continue
                val isin = r.optString("isin", "")
                if (!isinValid(isin)) continue
                out += Hit(isin, if (r.isNull("wkn")) "" else r.optString("wkn", ""),
                    if (r.isNull("symbol")) "" else r.optString("symbol", ""), r.optString("name", ""))
            }
        }
        return out
    }

    /** Prüfziffer nach ISO 6166 (Buchstaben → Zahlen, dann Luhn). */
    fun isinValid(isin: String): Boolean {
        if (!Regex("^[A-Z]{2}[A-Z0-9]{9}[0-9]$").matches(isin)) return false
        val digits = buildString { isin.forEach { c -> if (c.isDigit()) append(c) else append(c - 'A' + 10) } }
        var sum = 0
        var dbl = true
        for (i in digits.length - 2 downTo 0) {
            var d = digits[i] - '0'
            if (dbl) { d *= 2; if (d > 9) d -= 9 }
            sum += d
            dbl = !dbl
        }
        return (10 - sum % 10) % 10 == digits.last() - '0'
    }

    private val legal = Regex("\\b(inc|corp|corporation|co|company|ag|se|sa|nv|plc|ltd|holdings?|group|kgaa|gmbh|reit|the|and|und|vz)\\b")

    /** Bedeutsame Namensteile in Kleinbuchstaben („Box, Inc.“ → [box]). */
    fun tokens(name: String): List<String> =
        name.lowercase().replace('&', ' ').replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(legal, " ")
            .split(' ').filter { it.length >= 2 }

    private fun nameMatch(ours: String, theirs: String): Boolean {
        val a = tokens(ours)
        val b = tokens(theirs)
        if (a.isEmpty() || b.isEmpty()) return false
        return a.first() in b || b.first() in a
    }

    /** Beste Zuordnung aus Suchtreffern; null, wenn nichts eindeutig passt. */
    fun pick(hits: List<Hit>, symbol: String, name: String): Hit? {
        val base = symbol.substringBefore('.').uppercase()
        val german = symbol.uppercase().endsWith(".DE")
        return hits.map { h ->
            val sym = h.symbol.equals(base, true)
            val nm = nameMatch(name, h.name)
            val deriv = Regex("\\b(ADR|CDR|ADS|GDR)\\b", RegexOption.IGNORE_CASE).containsMatchIn(h.name)
            // Deutsche Werte: Xetra-Kürzel ist verlässlich; US-Werte: Name muss passen (Kürzel unterscheiden sich)
            val ok = if (german) sym || nm else nm
            val score = (if (sym) 3 else 0) + (if (nm) 2 else 0) + (if (deriv) -2 else 1) +
                (if (!german && h.isin.startsWith("US")) 1 else 0)
            Triple(h, ok, score)
        }.filter { it.second }.maxByOrNull { it.third }?.first
    }

    /** Sucht erst nach dem Kürzel, dann nach dem Namen. */
    fun lookup(symbol: String, name: String): SecurityIds? {
        val base = symbol.substringBefore('.')
        val first = runCatching { search(base) }
        pick(first.getOrDefault(emptyList()), symbol, name)?.let { return SecurityIds(it.isin, it.wkn, it.name) }
        val q = News.queryName(name)
        if (q.isNotBlank() && !q.equals(base, true)) {
            pick(search(q), symbol, name)?.let { return SecurityIds(it.isin, it.wkn, it.name) }
        } else first.exceptionOrNull()?.let { throw it }
        return null
    }
}
