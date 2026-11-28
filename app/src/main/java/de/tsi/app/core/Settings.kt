package de.tsi.app.core

import org.json.JSONArray
import org.json.JSONObject

/** Alle Stellschrauben der App. */
data class Settings(
    val weights: List<Double> = Factor.entries.map { it.defaultWeight },
    val filterOn: Boolean = true,
    val damp: Double = 0.5,
    val vixThreshold: Double = 30.0,
    val tsiLong: Int = 25,
    val tsiShort: Int = 13,
    val tsiSignal: Int = 7,
    val horizonMonths: Int = 3,
    val historyYears: Int = 5,
    val benchmark: String = Benchmarks.AUTO,
    val useSec: Boolean = true,
    val secContact: String = "",
    val useFred: Boolean = true,
    /**
     * Bewertung mit Ø-Gewinn mehrerer Geschäftsjahre. Standard aus: Die Richtwert-KGVs beziehen sich auf
     * aktuelle Gewinne; der Ø-Gewinn bläht das KGV bei Wachstum und Einmaleffekten auf (CI-Daten 11/2026:
     * Apple 41 → 50, SAP 28 → 49). Sinnvoll vor allem für Zykliker.
     */
    val normalizeEps: Boolean = false,
    /** Bewertung relativ zum Branchen-Richtwert statt KGV 20 */
    val sectorRelative: Boolean = true,
    val newsOn: Boolean = true,
    val calendarOn: Boolean = true,
    /** Modell für das KI-News-Radar (der API-Schlüssel liegt getrennt und verschlüsselt im Android-Keystore) */
    val radarModel: String = NewsRadar.MODEL_OPUS,
) {
    fun weight(f: Factor): Double = weights.getOrElse(f.ordinal) { f.defaultWeight }

    fun withWeight(f: Factor, w: Double): Settings =
        copy(weights = Factor.entries.map { if (it == f) w else weight(it) })

    fun toJson(): String = JSONObject()
        .put("w", JSONArray(Factor.entries.map { weight(it) }))
        .put("filterOn", filterOn).put("damp", damp).put("vix", vixThreshold)
        .put("tl", tsiLong).put("ts", tsiShort).put("tg", tsiSignal)
        .put("h", horizonMonths).put("y", historyYears).put("b", benchmark)
        .put("sec", useSec).put("secContact", secContact).put("fred", useFred)
        .put("ne", normalizeEps).put("sr", sectorRelative).put("news", newsOn).put("cal", calendarOn).put("rm", radarModel)
        .toString()

    companion object {
        fun fromJson(s: String?): Settings {
            if (s.isNullOrBlank()) return Settings()
            return try {
                val o = JSONObject(s)
                val d = Settings()
                val arr = o.optJSONArray("w")
                Settings(
                    weights = Factor.entries.map { f ->
                        if (arr != null && f.ordinal < arr.length()) arr.optDouble(f.ordinal, f.defaultWeight) else f.defaultWeight
                    },
                    filterOn = o.optBoolean("filterOn", d.filterOn),
                    damp = o.optDouble("damp", d.damp),
                    vixThreshold = o.optDouble("vix", d.vixThreshold),
                    tsiLong = o.optInt("tl", d.tsiLong),
                    tsiShort = o.optInt("ts", d.tsiShort),
                    tsiSignal = o.optInt("tg", d.tsiSignal),
                    horizonMonths = o.optInt("h", d.horizonMonths),
                    historyYears = o.optInt("y", d.historyYears),
                    benchmark = o.optString("b", d.benchmark),
                    useSec = o.optBoolean("sec", d.useSec),
                    secContact = o.optString("secContact", ""),
                    useFred = o.optBoolean("fred", d.useFred),
                    normalizeEps = o.optBoolean("ne", d.normalizeEps),
                    sectorRelative = o.optBoolean("sr", d.sectorRelative),
                    newsOn = o.optBoolean("news", d.newsOn),
                    calendarOn = o.optBoolean("cal", d.calendarOn),
                    radarModel = o.optString("rm", d.radarModel).takeIf { it in NewsRadar.models.keys } ?: d.radarModel,
                )
            } catch (e: Exception) {
                Settings()
            }
        }
    }
}

object Benchmarks {
    const val AUTO = "auto"

    val names = linkedMapOf(
        "^GDAXI" to "DAX",
        "^GSPC" to "S&P 500",
        "^STOXX50E" to "Euro Stoxx 50",
        "^FTSE" to "FTSE 100",
        "^SSMI" to "SMI",
        "^N225" to "Nikkei 225",
        "^HSI" to "Hang Seng",
        "^MDAXI" to "MDAX",
        "^SDAXI" to "SDAX",
        "^SP600" to "S&P SmallCap 600",
    )

    /** Auswahl in den Einstellungen. */
    val choices = listOf(AUTO, "^GDAXI", "^GSPC", "^STOXX50E")

    fun name(symbol: String) = names[symbol] ?: symbol

    fun forSymbol(symbol: String, setting: String): String {
        if (setting != AUTO) return setting
        // Nebenwerte aus dem Top-Potential-Universum mit ihrem eigenen Index vergleichen (größengerechter Maßstab)
        Universe.find(symbol)?.let { return it.bench }
        val s = symbol.uppercase()
        val suffix = s.substringAfterLast('.', "")
        return when (suffix) {
            "DE", "F", "DU", "MU", "SG", "HM", "BE", "HA" -> "^GDAXI"
            "PA", "AS", "MI", "MC", "BR", "LS", "HE", "VI", "IR" -> "^STOXX50E"
            "L" -> "^FTSE"
            "SW" -> "^SSMI"
            "T" -> "^N225"
            "HK" -> "^HSI"
            else -> "^GSPC"
        }
    }
}
