package de.tsi.app.core

import kotlin.math.tanh

/**
 * Faktoren des Empfehlungs-Scores. Jeder Rohwert wird über
 *   s = tanh(richtung * (roh - zentrum) / skala)
 * auf (-1, 1) abgebildet. Zentrum/Skala sind feste, dokumentierte Referenzwerte,
 * damit der Score einer Aktie nicht von der Zusammensetzung der Watchlist abhängt.
 */
enum class Factor(
    val key: String,
    val label: String,
    val short: String,
    val explain: String,
    /** Trend-/Momentum-Faktor: wird vom Marktfilter gedämpft. */
    val momentum: Boolean,
    /** Braucht Fundamentaldaten (Yahoo bzw. SEC). */
    val fundamental: Boolean,
    private val center: Double,
    private val scale: Double,
    private val direction: Double,
    val defaultWeight: Double,
) {
    MOM(
        "mom", "Momentum 12-1", "Rendite der letzten 12 Monate ohne den letzten Monat",
        "Gewinner der letzten 12 Monate liefen im Mittel 3–12 Monate weiter besser (Jegadeesh & Titman 1993). Der letzte Monat wird ausgelassen, weil er kurzfristig eher dreht.",
        true, false, 0.0, 0.25, 1.0, 1.0,
    ),
    HIGH(
        "high52", "Nähe zum 52-Wochen-Hoch", "Abstand des Kurses zum Jahreshoch",
        "Aktien nahe ihrem Jahreshoch entwickelten sich überdurchschnittlich (George & Hwang 2004).",
        true, false, 0.85, 0.08, 1.0, 1.0,
    ),
    TREND(
        "trend200", "Trend (200-Tage-Linie)", "Kurs über oder unter dem 200-Tage-Durchschnitt",
        "Klassischer Trendfilter (Faber 2007). Er verringert vor allem Verluste in langen Abwärtsphasen.",
        true, false, 0.0, 0.08, 1.0, 1.0,
    ),
    LOWVOL(
        "lowvol", "Niedrige Schwankung", "Annualisierte Volatilität der letzten 3 Monate",
        "Schwankungsarme Aktien lieferten risikobereinigt mehr Rendite (Ang et al. 2006; Frazzini & Pedersen 2014). Wirkt eher auf das Risiko als auf die Rendite.",
        false, false, 0.28, 0.12, -1.0, 0.5,
    ),
    RS(
        "rs", "Relative Stärke (6 M)", "6-Monats-Rendite im Vergleich zum Index",
        "Misst, ob die Aktie besser lief als ihr Vergleichsindex. Folgt aus der Momentum-Literatur.",
        true, false, 0.0, 0.12, 1.0, 1.0,
    ),
    TSI(
        "tsi", "TSI (kurzfristig)", "True Strength Index nach Blau",
        "Kurzfristiges, doppelt geglättetes Momentum. Empirisch schwach belegt, daher geringes Standardgewicht.",
        true, false, 0.0, 25.0, 1.0, 0.5,
    ),
    QUALITY(
        "quality", "Qualität (Bruttoprofitabilität)", "Bruttogewinn (12 Monate) ÷ Bilanzsumme",
        "Profitable Unternehmen erzielten höhere Renditen (Novy-Marx 2013).",
        false, true, 0.30, 0.15, 1.0, 1.0,
    ),
    VALUE(
        "value", "Bewertung (Gewinnrendite)", "Gewinnrendite (1/KGV) minus Branchen-Richtwert",
        "Günstig bewertete Aktien schnitten langfristig besser ab (Basu 1977; Fama & French 1992), seit etwa 2007 aber schwach. Optional mit Ø-Gewinn mehrerer Jahre (gegen Zyklik-Fallen) und im Vergleich zur Branche.",
        false, true, 0.0, 0.03, 1.0, 0.5,
    ),
    NEWS(
        "news", "Nachrichtenlage (KI-News-Radar)", "Tendenz der Schlagzeilen laut Claude, nur wenn in den letzten 24 h bewertet",
        "Schlagzeilen sagen bei großen Aktien kaum etwas über künftige Kurse (Tetlock et al. 2008: Effekt hält etwa einen Tag; Lopez-Lira & Tang 2023: v. a. kleine Werte). Nicht im Backtest prüfbar, daher standardmäßig aus.",
        false, false, 0.0, 1.0, 1.0, 0.0,
    );

    fun transform(raw: Double): Double =
        if (raw.isNaN() || raw.isInfinite()) Double.NaN else tanh(direction * (raw - center) / scale)
}

/** Fundamentaldaten (TTM bzw. letzter Stichtag). Fehlende Werte = NaN. */
class Fundamentals(
    val grossProfit: Double,
    val assets: Double,
    val eps: Double,
    val asOf: String,
    val source: String = "",
    val currency: String = "",
    val revenue: Double = Double.NaN,
    val netIncome: Double = Double.NaN,
    val equity: Double = Double.NaN,
    val shares: Double = Double.NaN,
    /** Verwässerter Gewinn je Aktie der letzten Geschäftsjahre, chronologisch */
    val epsAnnual: List<Double> = emptyList(),
    /** Stichtag des zuletzt berichteten Quartals (yyyy-MM-dd) */
    val lastPeriod: String = "",
) {
    val gpa: Double
        get() = if (grossProfit.isNaN() || assets.isNaN() || assets <= 0) Double.NaN else grossProfit / assets

    /** Ø Gewinn je Aktie der letzten bis zu 4 Geschäftsjahre (mind. 2), sonst NaN. */
    val epsNorm: Double
        get() = epsAnnual.takeLast(4).takeIf { it.size >= 2 }?.average() ?: Double.NaN

    val epsYears: Int get() = minOf(4, epsAnnual.size)

    fun toJson(): org.json.JSONObject {
        fun n(v: Double): Any? = if (v.isNaN()) null else v
        return org.json.JSONObject()
            .put("gp", n(grossProfit)).put("a", n(assets)).put("eps", n(eps))
            .put("asOf", asOf).put("src", source).put("cur", currency)
            .put("rev", n(revenue)).put("ni", n(netIncome)).put("eq", n(equity)).put("sh", n(shares))
            .put("epsA", org.json.JSONArray(epsAnnual)).put("lp", lastPeriod)
    }

    companion object {
        fun fromJson(o: org.json.JSONObject): Fundamentals {
            val arr = o.optJSONArray("epsA")
            return Fundamentals(
                o.optDouble("gp", Double.NaN), o.optDouble("a", Double.NaN),
                o.optDouble("eps", Double.NaN), o.optString("asOf", ""),
                o.optString("src", ""), o.optString("cur", ""),
                o.optDouble("rev", Double.NaN), o.optDouble("ni", Double.NaN),
                o.optDouble("eq", Double.NaN), o.optDouble("sh", Double.NaN),
                if (arr == null) emptyList() else (0 until arr.length()).map { arr.optDouble(it) }.filter { !it.isNaN() },
                o.optString("lp", ""),
            )
        }
    }
}

class Part(
    val factor: Factor,
    val raw: Double,
    /** transformierter Wert in (-1, 1) oder NaN */
    val signal: Double,
    val weight: Double,
    /** 1.0 oder Dämpfung durch den Marktfilter */
    val multiplier: Double,
) {
    val active: Boolean get() = !signal.isNaN() && weight > 0
    val contribution: Double get() = if (active) signal * multiplier else Double.NaN
}

class ScoreResult(val score: Double, val parts: List<Part>, val stress: Boolean) {
    val used: Int get() = parts.count { it.active }
    val rec: Rec? get() = if (score.isNaN()) null else Rec.of(score)
}

enum class Rec(val label: String, val min: Double, val text: String) {
    STRONG_POS("Stark positiv", 40.0, "Die meisten Faktoren sprechen deutlich für die Aktie."),
    POS("Positiv", 15.0, "Die Faktoren sprechen überwiegend für die Aktie."),
    NEUTRAL("Neutral", -15.0, "Kein klares Bild: positive und negative Faktoren halten sich die Waage."),
    NEG("Negativ", -40.0, "Die Faktoren sprechen überwiegend gegen die Aktie."),
    STRONG_NEG("Stark negativ", Double.NEGATIVE_INFINITY, "Die meisten Faktoren sprechen deutlich gegen die Aktie.");

    companion object {
        fun of(score: Double): Rec = entries.first { score >= it.min }
    }
}

object Factors {
    const val MIN_HISTORY = 252

    /**
     * Rohwerte aller Faktoren zum Index i. Verwendet ausschließlich Daten bis einschließlich i
     * (kein Blick in die Zukunft) – Voraussetzung für einen ehrlichen Backtest.
     */
    fun raw(
        c: DoubleArray, t: LongArray, tsi: DoubleArray, tsiWarmup: Int, i: Int,
        bench: Series?, f: Fundamentals?,
        /** Rohwert Bewertung, berechnet von [Value.compute] (NaN = nicht verfügbar) */
        valueRaw: Double = Double.NaN,
        /** Tendenz des KI-News-Radars −2 … +2 (NaN = nicht bewertet) */
        newsRaw: Double = Double.NaN,
    ): DoubleArray {
        val r = DoubleArray(Factor.entries.size) { Double.NaN }
        if (i >= 252) r[Factor.MOM.ordinal] = c[i - 21] / c[i - 252] - 1
        if (i >= 251) r[Factor.HIGH.ordinal] = c[i] / Ind.maxIn(c, i - 251, i)
        if (i >= 199) {
            var s = 0.0
            for (k in i - 199..i) s += c[k]
            r[Factor.TREND.ordinal] = c[i] / (s / 200) - 1
        }
        if (i >= 63) r[Factor.LOWVOL.ordinal] = Ind.annVol(c, i, 63)
        if (i >= 126 && bench != null) {
            val b0 = bench.valueAsOf(t[i - 126])
            val b1 = bench.valueAsOf(t[i])
            if (!b0.isNaN() && !b1.isNaN() && b0 > 0) r[Factor.RS.ordinal] = (c[i] / c[i - 126] - 1) - (b1 / b0 - 1)
        }
        if (i >= tsiWarmup && i < tsi.size) r[Factor.TSI.ordinal] = tsi[i]
        if (f != null) r[Factor.QUALITY.ordinal] = f.gpa
        r[Factor.VALUE.ordinal] = valueRaw
        r[Factor.NEWS.ordinal] = newsRaw
        return r
    }

    /**
     * Score = 100 · Σ wᵢ·mᵢ·sᵢ / Σ wᵢ  über alle verfügbaren Faktoren.
     * mᵢ = Dämpfung für Trendfaktoren im Stressregime, sonst 1. Wertebereich (-100, 100).
     */
    fun score(raw: DoubleArray, s: Settings, stress: Boolean): ScoreResult {
        var num = 0.0
        var den = 0.0
        val parts = Factor.entries.map { f ->
            val sig = f.transform(raw[f.ordinal])
            val w = s.weight(f)
            val m = if (stress && f.momentum) s.damp else 1.0
            if (!sig.isNaN() && w > 0) { num += w * m * sig; den += w }
            Part(f, raw[f.ordinal], sig, w, m)
        }
        return ScoreResult(if (den > 0) 100.0 * num / den else Double.NaN, parts, stress)
    }
}
