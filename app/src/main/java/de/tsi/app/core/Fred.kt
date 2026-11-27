package de.tsi.app.core

import java.time.LocalDate

/** FRED (Federal Reserve Bank of St. Louis): CSV-Download ohne API-Schlüssel. */
object Fred {
    const val VIX = "VIXCLS"
    const val CURVE = "T10Y2Y"

    fun fetch(id: String, startEpochDay: Long): Series {
        val url = "https://fred.stlouisfed.org/graph/fredgraph.csv?id=$id&cosd=${LocalDate.ofEpochDay(startEpochDay)}"
        return parseCsv(Net.get(url, mapOf("User-Agent" to Net.APP_UA, "Accept" to "text/csv,*/*"), readTimeoutMs = 15_000))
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

/** US-Finanzministerium: Daily Treasury Par Yield Curve Rates (CSV je Jahr, ohne Schlüssel). */
object Treasury {
    private val fmt = java.time.format.DateTimeFormatter.ofPattern("MM/dd/yyyy")

    private fun url(year: Int) =
        "https://home.treasury.gov/resource-center/data-chart-center/interest-rates/daily-treasury-rates.csv/$year/all" +
            "?type=daily_treasury_yield_curve&field_tdr_date_value=$year&page&_format=csv"

    /** Zinsdifferenz 10 J − 2 J in Prozentpunkten. */
    fun curve10y2y(startEpochDay: Long): Series {
        val pts = java.util.TreeMap<Long, Double>()
        var lastErr: Exception? = null
        for (y in LocalDate.ofEpochDay(startEpochDay).year..LocalDate.now().year) {
            try {
                parseCsv(Net.get(url(y), mapOf("User-Agent" to Net.APP_UA, "Accept" to "text/csv,*/*")), pts)
            } catch (e: Exception) {
                lastErr = e
            }
        }
        if (pts.size < 2) throw lastErr ?: java.io.IOException("Treasury: keine Daten")
        return Series(pts.keys.toLongArray(), pts.values.toDoubleArray())
    }

    fun parseCsv(body: String, into: MutableMap<Long, Double>) {
        val lines = body.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.isEmpty()) return
        val header = lines.first().split(',').map { it.trim().trim('"') }
        val i2 = header.indexOf("2 Yr")
        val i10 = header.indexOf("10 Yr")
        if (i2 < 0 || i10 < 0) throw java.io.IOException("Treasury: unbekanntes Format")
        for (l in lines.drop(1)) {
            val p = l.split(',').map { it.trim().trim('"') }
            if (p.size <= maxOf(i2, i10)) continue
            val d = runCatching { LocalDate.parse(p[0], fmt) }.getOrNull() ?: continue
            val v2 = p[i2].toDoubleOrNull() ?: continue
            val v10 = p[i10].toDoubleOrNull() ?: continue
            into[d.toEpochDay() * Series.DAY + 22 * 3600] = v10 - v2
        }
    }
}

/** VIX und Zinsstruktur mit mehreren Quellen. */
object Macro {
    fun vix(startEpochDay: Long): Series {
        val errs = ArrayList<String>()
        try {
            return Cboe.vix(startEpochDay).also { if (it.size < 2) throw java.io.IOException("keine Daten") }
        } catch (e: Exception) { errs += "CBOE: ${e.message}" }
        try {
            return Fred.fetch(Fred.VIX, startEpochDay)
        } catch (e: Exception) { errs += "FRED: ${e.message}" }
        try {
            return Yahoo.chart("^VIX", "5y").series
        } catch (e: Exception) { errs += "Yahoo: ${e.message}" }
        throw java.io.IOException(errs.joinToString(" · "))
    }

    /** Zinsstruktur: Treasury (10 J − 2 J) → FRED (10 J − 2 J) → Yahoo (10 J − 3 M). */
    fun curve(startEpochDay: Long): Pair<Series, String> {
        val errs = ArrayList<String>()
        try {
            return Treasury.curve10y2y(startEpochDay) to "10 J − 2 J · US-Finanzministerium"
        } catch (e: Exception) { errs += "Treasury: ${e.message}" }
        try {
            return Fred.fetch(Fred.CURVE, startEpochDay) to "10 J − 2 J · FRED"
        } catch (e: Exception) { errs += "FRED: ${e.message}" }
        try {
            val tnx = Yahoo.chart("^TNX", "2y").series
            val irx = Yahoo.chart("^IRX", "2y").series
            val t = ArrayList<Long>(); val v = ArrayList<Double>()
            for (i in 0 until tnx.size) {
                val s = irx.valueAsOf(tnx.times[i], 5 * Series.DAY)
                if (!s.isNaN()) { t += tnx.times[i]; v += tnx.values[i] - s }
            }
            if (t.size < 2) throw java.io.IOException("keine Daten")
            return Series(t.toLongArray(), v.toDoubleArray()) to "10 J − 3 M · Yahoo Finance"
        } catch (e: Exception) { errs += "Yahoo: ${e.message}" }
        throw java.io.IOException(errs.joinToString(" · "))
    }
}
