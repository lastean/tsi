package de.tsi.app.core

import org.json.JSONObject
import java.time.LocalDate

/** Branche/Sektor laut Yahoo. */
class Profile(val sector: String, val industry: String) {
    fun toJson(): JSONObject = JSONObject().put("s", sector).put("i", industry)
    companion object {
        fun fromJson(o: JSONObject) = Profile(o.optString("s", ""), o.optString("i", ""))
    }
}

/**
 * Grobe KGV-Richtwerte je Sektor (Yahoo-Sektornamen). Gerundete Näherungen, angelehnt an langfristige
 * Durchschnitte der S&P-500-Sektoren; keine exakten oder tagesaktuellen Daten. null = KGV wenig aussagekräftig
 * (z. B. Immobilien, die nach FFO bewertet werden).
 */
object Sectors {
    class Info(val de: String, val refPe: Double?)

    const val MARKET_PE = 20.0

    val table: Map<String, Info> = linkedMapOf(
        "Technology" to Info("Technologie", 25.0),
        "Communication Services" to Info("Kommunikation", 20.0),
        "Consumer Cyclical" to Info("Zyklischer Konsum", 22.0),
        "Consumer Defensive" to Info("Basiskonsum", 21.0),
        "Healthcare" to Info("Gesundheit", 21.0),
        "Financial Services" to Info("Finanzen", 14.0),
        "Industrials" to Info("Industrie", 21.0),
        "Energy" to Info("Energie", 14.0),
        "Basic Materials" to Info("Grundstoffe", 17.0),
        "Utilities" to Info("Versorger", 18.0),
        "Real Estate" to Info("Immobilien", null),
    )

    fun info(sector: String?): Info? = sector?.let { table[it] }
    fun german(sector: String?): String = info(sector)?.de ?: sector?.takeIf { it.isNotBlank() } ?: "unbekannt"
}

/** Ergebnis der Bewertungsrechnung für Anzeige und Score. */
class Valuation(
    val epsUsed: Double,
    val normalized: Boolean,
    val earningsYield: Double,
    /** verwendetes Referenz-KGV; null = Branche ohne sinnvollen KGV-Vergleich */
    val refPe: Double?,
    val sectorRelative: Boolean,
    val sectorDe: String,
    /** Rohwert für den Faktor: Gewinnrendite − 1/Referenz-KGV */
    val raw: Double,
) {
    val pe: Double get() = if (earningsYield > 0) 1 / earningsYield else Double.NaN
}

object Value {
    fun compute(f: Fundamentals?, price: Double, profile: Profile?, s: Settings): Valuation? {
        if (f == null || price <= 0 || price.isNaN()) return null
        val norm = s.normalizeEps && !f.epsNorm.isNaN()
        val eps = if (norm) f.epsNorm else f.eps
        if (eps.isNaN()) return null
        val info = Sectors.info(profile?.sector)
        val ref: Double? = if (s.sectorRelative && info != null) info.refPe else Sectors.MARKET_PE
        val ep = eps / price
        return Valuation(
            epsUsed = eps,
            normalized = norm,
            earningsYield = ep,
            refPe = ref,
            sectorRelative = s.sectorRelative && info != null,
            sectorDe = Sectors.german(profile?.sector),
            raw = if (ref == null) Double.NaN else ep - 1.0 / ref,
        )
    }
}

/** Unternehmenstermine laut Yahoo (Unix-Sekunden). */
class EventCalendar(
    val earnings: List<Long>,
    val earningsEstimate: Boolean,
    val exDividend: Long?,
    val dividendDate: Long?,
) {
    fun nextEarnings(nowSec: Long): Long? = earnings.filter { it >= nowSec - Series.DAY }.minOrNull()

    fun toJson(): JSONObject = JSONObject()
        .put("e", org.json.JSONArray(earnings)).put("est", earningsEstimate)
        .put("ex", exDividend ?: 0L).put("div", dividendDate ?: 0L)

    companion object {
        fun fromJson(o: JSONObject): EventCalendar {
            val a = o.optJSONArray("e")
            return EventCalendar(
                if (a == null) emptyList() else (0 until a.length()).map { a.optLong(it) }.filter { it > 0 },
                o.optBoolean("est", false),
                o.optLong("ex", 0L).takeIf { it > 0 },
                o.optLong("div", 0L).takeIf { it > 0 },
            )
        }
    }
}

/** Schätzung des nächsten Berichtstermins aus dem Quartalsrhythmus (wenn Yahoo keinen Termin liefert). */
object Schedule {
    class Window(val periodEnd: LocalDate, val from: LocalDate, val to: LocalDate)

    /** Zahlen erscheinen bei großen Unternehmen meist 3–8 Wochen nach Quartalsende. */
    fun estimate(lastPeriod: String, today: LocalDate = LocalDate.now()): Window? {
        val lp = runCatching { LocalDate.parse(lastPeriod) }.getOrNull() ?: return null
        var end = monthEnd(lp.plusMonths(3))
        repeat(8) {
            val w = Window(end, end.plusDays(21), end.plusDays(56))
            if (!w.to.isBefore(today)) return w
            end = monthEnd(end.plusMonths(3))
        }
        return null
    }

    private fun monthEnd(d: LocalDate) = d.withDayOfMonth(d.lengthOfMonth())
}
