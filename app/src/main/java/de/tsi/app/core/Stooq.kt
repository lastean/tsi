package de.tsi.app.core

import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Stooq.com: kostenlose Tageskurse als CSV (ohne Schlüssel). Dient als Ersatz, wenn Yahoo nicht liefert.
 * Abgedeckt: US-Aktien, deutsche Aktien (Xetra) und die wichtigsten Indizes. Liefert keine Firmennamen.
 */
object Stooq {
    private val indexMap = mapOf(
        "^GSPC" to "^spx", "^GDAXI" to "^dax", "^FTSE" to "^ukx", "^N225" to "^nkx",
        "^HSI" to "^hsi", "^SSMI" to "^smi", "^STOXX50E" to "^stx",
    )

    /** Yahoo-Symbol → Stooq-Symbol, null wenn nicht abgedeckt. */
    fun map(symbol: String): String? {
        val s = symbol.uppercase()
        indexMap[s]?.let { return it }
        if (s.startsWith("^")) return null
        return when {
            s.endsWith(".DE") -> s.removeSuffix(".DE").lowercase() + ".de"
            !s.contains('.') && !s.endsWith("-USD") -> s.lowercase() + ".us"
            else -> null
        }
    }

    fun currencyFor(symbol: String): String = when {
        symbol.uppercase().endsWith(".DE") || symbol == "^GDAXI" || symbol == "^STOXX50E" -> "EUR"
        symbol.startsWith("^") -> ""
        else -> "USD"
    }

    fun chart(symbol: String, years: Int, name: String): StockData {
        val code = map(symbol) ?: throw IOException("Stooq: Symbol nicht abgedeckt")
        val f = DateTimeFormatter.BASIC_ISO_DATE
        val today = LocalDate.now()
        val url = "https://stooq.com/q/d/l/?s=$code&d1=${today.minusYears(years.toLong()).minusMonths(1).format(f)}&d2=${today.format(f)}&i=d"
        val body = Net.get(url, mapOf("User-Agent" to Net.APP_UA, "Accept" to "text/csv,*/*"))
        if (!body.trimStart().startsWith("Date", ignoreCase = true)) {
            // Stooq antwortet mit Text statt CSV (z. B. Limit erreicht oder Schlüssel nötig): Meldung weitergeben
            val msg = body.replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim().take(120)
            throw IOException("Stooq: " + msg.ifBlank { "leere Antwort" })
        }
        val series = parseCsv(body)
        if (series.size < 2) throw IOException("Stooq: keine Daten")
        return StockData(symbol, name.ifBlank { symbol }, currencyFor(symbol), "Kurse: Stooq", series)
    }

    /** Format: Date,Open,High,Low,Close,Volume. Zeitstempel 12:00 UTC. */
    fun parseCsv(body: String): Series {
        val t = ArrayList<Long>()
        val v = ArrayList<Double>()
        val lines = body.lineSequence().toList()
        val header = lines.firstOrNull()?.split(',')?.map { it.trim().lowercase() } ?: return Series(LongArray(0), DoubleArray(0))
        val ci = header.indexOf("close").takeIf { it >= 0 } ?: 4
        for (line in lines.drop(1)) {
            val p = line.trim().split(',')
            if (p.size <= ci) continue
            val d = runCatching { LocalDate.parse(p[0].trim()) }.getOrNull() ?: continue
            val x = p[ci].trim().toDoubleOrNull() ?: continue
            if (x <= 0) continue
            val time = d.toEpochDay() * Series.DAY + 12 * 3600
            if (t.isNotEmpty() && time <= t.last()) continue
            t += time; v += x
        }
        return Series(t.toLongArray(), v.toDoubleArray())
    }
}

/** Kurse mit Ersatzquelle: erst Yahoo, dann Stooq. */
object Prices {
    fun chart(symbol: String, years: Int, knownName: String): StockData {
        val yahooErr = try {
            return Yahoo.chart(symbol, "${years}y")
        } catch (e: Exception) {
            e
        }
        if (yahooErr is HttpException && yahooErr.code == 404) throw yahooErr
        try {
            return Stooq.chart(symbol, years, knownName)
        } catch (e: Exception) {
            throw IOException("Yahoo: ${yahooErr.message} · Stooq: ${e.message}")
        }
    }
}
