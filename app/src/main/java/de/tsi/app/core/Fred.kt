package de.tsi.app.core

import java.time.LocalDate

/** FRED (Federal Reserve Bank of St. Louis): CSV-Download ohne API-Schlüssel. */
object Fred {
    const val VIX = "VIXCLS"
    const val CURVE = "T10Y2Y"

    fun fetch(id: String, startEpochDay: Long): Series {
        val url = "https://fred.stlouisfed.org/graph/fredgraph.csv?id=$id&cosd=${LocalDate.ofEpochDay(startEpochDay)}"
        return parseCsv(Net.get(url, mapOf("User-Agent" to Net.BROWSER_UA, "Accept" to "text/csv,*/*")))
    }

    /** Spalte 1 Datum (yyyy-MM-dd), Spalte 2 Wert; "." = fehlend. Zeitstempel 22:00 UTC (nach US-Börsenschluss). */
    fun parseCsv(body: String): Series {
        val t = ArrayList<Long>()
        val v = ArrayList<Double>()
        for (line in body.lineSequence()) {
            val p = line.trim().split(',')
            if (p.size < 2) continue
            val d = runCatching { LocalDate.parse(p[0].trim().removeSurrounding("\"")) }.getOrNull() ?: continue
            val x = p[1].trim().removeSurrounding("\"").toDoubleOrNull() ?: continue
            val time = d.toEpochDay() * Series.DAY + 22 * 3600
            if (t.isNotEmpty() && time <= t.last()) continue
            t += time; v += x
        }
        return Series(t.toLongArray(), v.toDoubleArray())
    }
}
