package de.tsi.app.core

import java.time.LocalDate

/** FRED (Federal Reserve Bank of St. Louis): CSV-Download ohne API-Schlüssel. */
object Fred {
    const val VIX = "VIXCLS"
    const val CURVE = "T10Y2Y"

    fun fetch(id: String, startEpochDay: Long): Series {
        val url = "https://fred.stlouisfed.org/graph/fredgraph.csv?id=$id&cosd=${LocalDate.ofEpochDay(startEpochDay)}"
        return parseCsv(Net.get(url, mapOf("User-Agent" to Net.APP_UA, "Accept" to "text/csv,*/*"), readTimeoutMs = 40_000))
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

/** CBOE: offizielle VIX-Historie als CSV (DATE,OPEN,HIGH,LOW,CLOSE; Datum MM/DD/YYYY). */
object Cboe {
    private val fmt = java.time.format.DateTimeFormatter.ofPattern("MM/dd/yyyy")

    fun vix(startEpochDay: Long): Series {
        val body = Net.get("https://cdn.cboe.com/api/global/us_indices/daily_prices/VIX_History.csv",
            mapOf("User-Agent" to Net.APP_UA, "Accept" to "text/csv,*/*"))
        return parseCsv(body, startEpochDay)
    }

    fun parseCsv(body: String, startEpochDay: Long = 0): Series {
        val t = ArrayList<Long>()
        val v = ArrayList<Double>()
        for (line in body.lineSequence()) {
            val p = line.trim().split(',')
            if (p.size < 5) continue
            val d = runCatching { LocalDate.parse(p[0].trim(), fmt) }.getOrNull() ?: continue
            if (d.toEpochDay() < startEpochDay) continue
            val x = p[4].trim().toDoubleOrNull() ?: continue
            val time = d.toEpochDay() * Series.DAY + 22 * 3600
            if (t.isNotEmpty() && time <= t.last()) continue
            t += time; v += x
        }
        return Series(t.toLongArray(), v.toDoubleArray())
    }
}

/** VIX: zuerst CBOE (Originalquelle), dann FRED. */
object Macro {
    fun vix(startEpochDay: Long): Series {
        val first = try {
            return Cboe.vix(startEpochDay).also { if (it.size < 2) throw java.io.IOException("CBOE: keine Daten") }
        } catch (e: Exception) { e }
        try {
            return Fred.fetch(Fred.VIX, startEpochDay)
        } catch (e: Exception) {
            throw java.io.IOException("CBOE: ${first.message} · FRED: ${e.message}")
        }
    }
}
