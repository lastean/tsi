package de.tsi.app.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

// ===================================================================== Universum

enum class Region(val key: String, val label: String, val currency: String, val universe: String) {
    DE("de", "Deutschland", "EUR", "MDAX und SDAX"),
    US("us", "USA", "USD", "S&P SmallCap 600"),
}

/** Eine Aktie des eingebetteten Nebenwerte-Universums. */
class UEntry(
    val symbol: String,
    val name: String,
    /** MDAX, SDAX oder S&P 600 */
    val index: String,
    /** Sektor in Yahoo-Schreibweise (für den Branchen-KGV-Richtwert) */
    val sector: String,
    /** Branche laut deutscher Wikipedia (nur deutsche Werte) */
    val branche: String,
    /** Name ist mehrdeutig (z. B. Puma, Fuchs, Box): in Schlagzeilen nur mit eindeutigem Zusatz zählen */
    val strict: Boolean,
    val aliases: List<String>,
) {
    val region: Region get() = if (index == "S&P 600") Region.US else Region.DE
    val bench: String get() = Universe.benchOf(index)
    val sectorDe: String get() = Sectors.german(sector)
    val profile: Profile get() = Profile(sector, branche)
}

object Universe {
    val STAND: String get() = UniverseData.STAND

    val all: List<UEntry> by lazy { parse(UniverseData.RAW) }
    private val bySymbol: Map<String, UEntry> by lazy { all.associateBy { it.symbol } }

    fun of(r: Region): List<UEntry> = all.filter { it.region == r }
    fun find(symbol: String): UEntry? = bySymbol[symbol.uppercase()]

    fun benchOf(index: String): String = when (index) {
        "MDAX" -> "^MDAXI"
        "SDAX" -> "^SDAXI"
        else -> "^SP600"
    }

    fun benches(r: Region): List<String> = of(r).map { it.bench }.distinct()

    fun segments(r: Region): List<String> = of(r).map { it.index }.distinct()

    fun parse(raw: String): List<UEntry> = raw.lineSequence().mapNotNull { line ->
        val p = line.split(';')
        if (p.size < 7 || p[0].isBlank()) return@mapNotNull null
        UEntry(
            symbol = p[0].trim(), name = p[1].trim(), index = p[2].trim(), sector = p[3].trim(), branche = p[4].trim(),
            strict = p[5].contains('s'), aliases = p[6].split('|').map { it.trim() }.filter { it.isNotEmpty() },
        )
    }.toList()
}

// ===================================================================== Kurse (Yahoo Spark)

/**
 * Yahoo „Spark“: Schlusskurse mehrerer Symbole in einer Anfrage (höchstens 20 je Anfrage, sonst HTTP 400).
 * Liefert keine Namen/Währungen; unbekannte Symbole fehlen einfach in der Antwort.
 */
object Spark {
    const val MAX_SYMBOLS = 20

    fun path(symbols: List<String>, range: String): String {
        require(symbols.size in 1..MAX_SYMBOLS) { "1 bis $MAX_SYMBOLS Symbole je Anfrage" }
        val enc = URLEncoder.encode(symbols.joinToString(","), "UTF-8")
        return "/v8/finance/spark?symbols=$enc&range=$range&interval=1d"
    }

    fun fetch(symbols: List<String>, range: String = "2y"): Map<String, Series> = parse(Yahoo.raw(path(symbols, range)))

    fun parse(body: String): Map<String, Series> {
        val root = JSONObject(body)
        if (root.has("spark") && root.optJSONObject("spark")?.optJSONObject("error") != null) {
            throw IOException(root.getJSONObject("spark").getJSONObject("error").optString("description", "Spark-Fehler"))
        }
        val out = LinkedHashMap<String, Series>()
        for (k in root.keys()) {
            val o = root.optJSONObject(k) ?: continue
            val ts = o.optJSONArray("timestamp") ?: continue
            val cl = o.optJSONArray("close") ?: continue
            val t = ArrayList<Long>(ts.length())
            val c = ArrayList<Double>(ts.length())
            for (i in 0 until min(ts.length(), cl.length())) {
                if (cl.isNull(i)) continue
                val v = cl.optDouble(i, Double.NaN)
                if (v.isNaN() || v <= 0) continue
                val time = ts.optLong(i, 0L)
                if (time <= 0 || (t.isNotEmpty() && time <= t.last())) continue
                t += time; c += v
            }
            if (t.size >= 2) out[o.optString("symbol", k).ifBlank { k }] = Series(t.toLongArray(), c.toDoubleArray())
        }
        return out
    }
}

// ===================================================================== Horizont-Profile

/**
 * Gewichtungsprofile. Begründung (Kurzfassung):
 * - Kurzfristig: Nähe zum 52-Wochen-Hoch (George & Hwang 2004) und relative Stärke; Momentum ist bei kleinen,
 *   wenig beachteten Werten ausgeprägter (Hong, Lim & Stein 2000). Kurzfristiges Momentum < 1 Monat neigt eher
 *   zur Umkehr (Jegadeesh 1990), daher TSI nur mit halbem Gewicht.
 * - Langfristig: Momentum 12-1 plus Qualität und Bewertung; die Größenprämie zeigt sich vor allem bei
 *   profitablen Unternehmen („Size matters, if you control your junk“, Asness et al. 2018).
 */
enum class Horizon(
    val label: String,
    val span: String,
    /** Horizont für den Rückblick in Handelstagen */
    val lookbackDays: Int,
    val weights: Map<Factor, Double>,
    val explain: String,
) {
    SHORT(
        "Kurzfristig", "1–3 Monate", 21,
        mapOf(Factor.HIGH to 1.0, Factor.RS to 1.0, Factor.TREND to 0.75, Factor.TSI to 0.5, Factor.MOM to 0.5, Factor.LOWVOL to 0.25),
        "Trendstärke: Nähe zum 52-Wochen-Hoch, relative Stärke zum eigenen Index, 200-Tage-Linie, TSI. Nur Kursdaten.",
    ),
    LONG(
        "Langfristig", "6–12 Monate", 63,
        mapOf(
            Factor.MOM to 1.0, Factor.QUALITY to 1.5, Factor.VALUE to 1.0, Factor.LOWVOL to 0.75,
            Factor.TREND to 0.5, Factor.RS to 0.25, Factor.HIGH to 0.25,
        ),
        "Momentum 12-1, Qualität (Bruttoprofitabilität), Bewertung und geringe Schwankung. Fundamentaldaten nur für die Vorauswahl.",
    );

    fun settings(base: Settings): Settings = base.copy(weights = Factor.entries.map { weights[it] ?: 0.0 })
}

// ===================================================================== Kandidaten

/** Kennzahlen einer Aktie aus dem Universum (aus dem Kursabruf, Fundamentaldaten ggf. nachgeladen). */
class Candidate(
    val symbol: String,
    val price: Double,
    val lastTime: Long,
    /** Handelstage Kurshistorie im Abruf */
    val days: Int,
    val perf1m: Double,
    val perf6m: Double,
    val perf1y: Double,
    /** Schwankung (annualisiert, 3 Monate) */
    val vol: Double,
    /** Größter Tagesgewinn der letzten 21 Handelstage (Lotterie-Merkmal, Bali, Cakici & Whitelaw 2011) */
    val maxDay: Double,
    /** Rohwerte aller Faktoren (siehe [Factor]); Qualität/Bewertung NaN bis zum Nachladen */
    val raw: DoubleArray,
    /** Wochenschlusskurse ca. 1 Jahr für die Mini-Grafik */
    val spark: DoubleArray,
    val pe: Double = Double.NaN,
    val fundamentals: Boolean = false,
) {
    val entry: UEntry? get() = Universe.find(symbol)
    val shortHistory: Boolean get() = days < 252

    /**
     * Kurs fast unbewegt (Schwankung unter 10 % p. a.): bei Nebenwerten fast immer ein laufendes Übernahme- oder
     * Abfindungsangebot (Kurs „klebt“ am Angebotspreis). Daten 11/2026: alle Fälle unter 10 % waren solche Titel,
     * das 5-%-Quantil der übrigen lag bei 16–18 %. Solche Werte haben kein Kurspotenzial im Sinne der Faktoren
     * und werden aus der Rangliste genommen.
     */
    val pinned: Boolean get() = !vol.isNaN() && vol < PINNED_VOL

    /** Qualität oder Bewertung vorhanden */
    val hasFundamentals: Boolean get() = !raw[Factor.QUALITY.ordinal].isNaN() || !raw[Factor.VALUE.ordinal].isNaN()

    fun withFundamentals(f: Fundamentals?, s: Settings): Candidate {
        val e = entry
        val v = Value.compute(f, price, e?.profile, s)
        val r = raw.copyOf()
        r[Factor.QUALITY.ordinal] = f?.gpa ?: Double.NaN
        r[Factor.VALUE.ordinal] = v?.raw ?: Double.NaN
        return Candidate(symbol, price, lastTime, days, perf1m, perf6m, perf1y, vol, maxDay, r, spark,
            pe = v?.pe ?: Double.NaN, fundamentals = f != null)
    }

    fun toJson(): JSONObject {
        fun n(v: Double): Any = if (v.isNaN() || v.isInfinite()) JSONObject.NULL else v
        return JSONObject().put("s", symbol).put("p", n(price)).put("t", lastTime).put("d", days)
            .put("m1", n(perf1m)).put("m6", n(perf6m)).put("y1", n(perf1y)).put("v", n(vol)).put("mx", n(maxDay))
            .put("r", JSONArray(raw.map { n(it) })).put("sp", JSONArray(spark.map { n(it) }))
            .put("pe", n(pe)).put("f", fundamentals)
    }

    companion object {
        const val PINNED_VOL = 0.10
        private fun JSONObject.d(k: String) = if (isNull(k)) Double.NaN else optDouble(k, Double.NaN)
        private fun JSONArray.doubles() = DoubleArray(length()) { if (isNull(it)) Double.NaN else optDouble(it, Double.NaN) }

        fun fromJson(o: JSONObject): Candidate {
            val r = o.optJSONArray("r")?.doubles() ?: DoubleArray(0)
            val raw = DoubleArray(Factor.entries.size) { if (it < r.size) r[it] else Double.NaN }
            return Candidate(
                o.getString("s"), o.d("p"), o.optLong("t"), o.optInt("d"), o.d("m1"), o.d("m6"), o.d("y1"),
                o.d("v"), o.d("mx"), raw, o.optJSONArray("sp")?.doubles() ?: DoubleArray(0), o.d("pe"), o.optBoolean("f"),
            )
        }
    }
}

/** Rückblick: Hat das Profil in der jüngeren Vergangenheit im Universum funktioniert? */
class Lookback(
    val horizonDays: Int,
    val periods: Int,
    val avgStocks: Int,
    val meanIc: Double,
    /** t-Wert nach Newey-West (überlappende Perioden) */
    val t: Double,
    /** Mittlere Überrendite oberes minus unteres Fünftel je Periode */
    val spread: Double,
    val start: Long,
    val end: Long,
) {
    val verdict: String get() = when {
        periods < 6 -> "zu wenige Stichtage für ein Urteil"
        t >= 2 && meanIc > 0 -> "positiver Zusammenhang (kleine Stichprobe, Survivorship-Bias)"
        t <= -2 && meanIc < 0 -> "negativer Zusammenhang: das Profil lag zuletzt daneben"
        else -> "kein belastbarer Zusammenhang"
    }

    fun toJson(): JSONObject = JSONObject().put("h", horizonDays).put("n", periods).put("k", avgStocks)
        .put("ic", meanIc).put("t", t).put("sp", spread).put("a", start).put("b", end)

    companion object {
        fun fromJson(o: JSONObject?) = o?.let {
            Lookback(it.optInt("h"), it.optInt("n"), it.optInt("k"), it.optDouble("ic"), it.optDouble("t"),
                it.optDouble("sp"), it.optLong("a"), it.optLong("b"))
        }
    }
}

/** Ergebnis eines Scans einer Region (wird zwischengespeichert). */
class ScanResult(
    val region: Region,
    val createdAt: Long,
    val candidates: List<Candidate>,
    /** Index unter seiner 200-Tage-Linie (je Vergleichsindex), null = unbekannt */
    val benchBelow: Map<String, Boolean?>,
    /** Wertentwicklung der Vergleichsindizes über 6 Monate */
    val bench6m: Map<String, Double>,
    val requested: Int,
    val skipped: Int,
    val lookback: Map<Horizon, Lookback?>,
) {
    fun withCandidates(list: List<Candidate>) =
        ScanResult(region, createdAt, list, benchBelow, bench6m, requested, skipped, lookback)

    fun toJson(): JSONObject = JSONObject().put("r", region.key).put("at", createdAt)
        .put("c", JSONArray(candidates.map { it.toJson() }))
        .put("bb", JSONObject().apply { benchBelow.forEach { (k, v) -> put(k, v ?: JSONObject.NULL) } })
        .put("b6", JSONObject().apply { bench6m.forEach { (k, v) -> if (!v.isNaN()) put(k, v) } })
        .put("q", requested).put("sk", skipped)
        .put("lb", JSONObject().apply { lookback.forEach { (h, l) -> if (l != null) put(h.name, l.toJson()) } })

    companion object {
        fun fromJson(o: JSONObject): ScanResult {
            val bb = o.optJSONObject("bb")
            val b6 = o.optJSONObject("b6")
            val lb = o.optJSONObject("lb")
            val arr = o.getJSONArray("c")
            return ScanResult(
                region = Region.entries.first { it.key == o.getString("r") },
                createdAt = o.getLong("at"),
                candidates = (0 until arr.length()).map { Candidate.fromJson(arr.getJSONObject(it)) },
                benchBelow = bb?.keys()?.asSequence()?.associateWith { k -> if (bb.isNull(k)) null else bb.optBoolean(k) } ?: emptyMap(),
                bench6m = b6?.keys()?.asSequence()?.associateWith { b6.optDouble(it) } ?: emptyMap(),
                requested = o.optInt("q"), skipped = o.optInt("sk"),
                lookback = Horizon.entries.associateWith { h -> Lookback.fromJson(lb?.optJSONObject(h.name)) },
            )
        }
    }
}

object Discovery {
    /** Mindesthistorie für die Aufnahme in die Liste (6 Monate) */
    const val MIN_DAYS = 126
    private const val FRESH = 7 * Series.DAY

    /** Kennzahlen einer Aktie aus ihren Schlusskursen (nur Daten bis zum letzten Kurs). */
    fun candidate(e: UEntry, series: Series, bench: Series?, s: Settings): Candidate? {
        val n = series.size
        if (n < MIN_DAYS) return null
        val c = series.values
        val t = series.times
        val i = n - 1
        val tsi = Ind.tsi(c, s.tsiLong, s.tsiShort)
        val raw = Factors.raw(c, t, tsi, Ind.tsiWarmup(s.tsiLong, s.tsiShort), i, bench, null)
        fun perf(k: Int) = if (i >= k) c[i] / c[i - k] - 1 else Double.NaN
        var mx = Double.NaN
        for (k in max(1, i - 20)..i) {
            val r = c[k] / c[k - 1] - 1
            if (mx.isNaN() || r > mx) mx = r
        }
        val from = max(0, n - 253)
        val spark = (from until n step 5).map { c[it] }.toMutableList()
        if ((n - 1 - from) % 5 != 0) spark += c[i]
        return Candidate(
            symbol = e.symbol, price = c[i], lastTime = t[i], days = n,
            perf1m = perf(21), perf6m = perf(126), perf1y = perf(252),
            vol = if (i >= 63) Ind.annVol(c, i, 63) else Double.NaN, maxDay = mx,
            raw = raw, spark = spark.toDoubleArray(),
        )
    }

    /**
     * Auswertung einer Region aus bereits geladenen Kursreihen. Aktien mit veralteten Kursen (kein Handel seit
     * über 7 Tagen, z. B. nach Übernahme) oder weniger als 6 Monaten Historie werden übersprungen.
     */
    fun evaluate(region: Region, data: Map<String, Series>, s: Settings, nowSec: Long = System.currentTimeMillis() / 1000): ScanResult {
        val entries = Universe.of(region)
        val newest = entries.mapNotNull { data[it.symbol]?.times?.lastOrNull() }.maxOrNull() ?: nowSec
        val benches = Universe.benches(region).associateWith { data[it] }
        val list = ArrayList<Candidate>()
        val usable = LinkedHashMap<UEntry, Series>()
        for (e in entries) {
            val ser = data[e.symbol] ?: continue
            if (ser.size < MIN_DAYS || newest - ser.times.last() > FRESH) continue
            val cand = candidate(e, ser, benches[e.bench], s) ?: continue
            list += cand
            usable[e] = ser
        }
        val below = benches.mapValues { (_, b) -> b?.takeIf { it.size > 200 }?.let { Bench("", it).belowSma(it.times.last()) } }
        val b6 = benches.mapNotNull { (k, b) ->
            if (b == null || b.size <= 126) null else k to (b.values.last() / b.values[b.size - 127] - 1)
        }.toMap()
        val lb = Horizon.entries.associateWith { h ->
            runCatching { lookback(usable, benches.filterValues { it != null }.mapValues { it.value!! }, h, s) }.getOrNull()
        }
        return ScanResult(region, nowSec, list, below, b6, entries.size, entries.size - list.size, lb)
    }

    /** Score einer Aktie für ein Horizont-Profil. */
    fun score(c: Candidate, h: Horizon, s: Settings, stress: Boolean): ScoreResult =
        Factors.score(c.raw, h.settings(s), stress)

    fun stressFor(scan: ScanResult, e: UEntry?, s: Settings, vixNow: Double): Boolean {
        if (!s.filterOn) return false
        val below = e?.let { scan.benchBelow[it.bench] } == true
        return below || (!vixNow.isNaN() && vixNow > s.vixThreshold)
    }

    /**
     * Rückblick über die geladene Historie: an Stichtagen im Abstand von 21 Handelstagen wird der Score nur aus
     * damals bekannten Kursen berechnet (ohne Fundamentaldaten) und per Rangkorrelation mit der Überrendite ggü.
     * dem eigenen Index über [Horizon.lookbackDays] verglichen. Überlappende Perioden → t-Wert nach Newey-West.
     * Achtung Survivorship-Bias: Das Universum ist die heutige Indexzusammensetzung.
     */
    fun lookback(stocks: Map<UEntry, Series>, benches: Map<String, Series>, h: Horizon, s: Settings): Lookback? {
        val cal = benches.values.maxByOrNull { it.size } ?: return null
        val hd = h.lookbackDays
        val step = 21
        val warm = Ind.tsiWarmup(s.tsiLong, s.tsiShort)
        val ws = h.settings(s)
        val prepared = stocks.map { (e, ser) -> Triple(e, ser, Ind.tsi(ser.values, s.tsiLong, s.tsiShort)) }
        val benchObjs = benches.mapValues { Bench(it.key, it.value) }
        val ics = ArrayList<Double>()
        val spreads = ArrayList<Double>()
        var obsSum = 0
        var first = 0L
        var last = 0L
        var k = 252
        while (k + hd < cal.size) {
            val t0 = cal.times[k]
            val t1 = cal.times[k + hd]
            val sc = ArrayList<Double>()
            val ex = ArrayList<Double>()
            for ((e, ser, tsi) in prepared) {
                val b = benches[e.bench] ?: continue
                val i = ser.asOf(t0)
                val j = ser.asOf(t1)
                if (i < MIN_DAYS || j <= i || t0 - ser.times[i] > 5 * Series.DAY || t1 - ser.times[j] > 5 * Series.DAY) continue
                val b0 = b.valueAsOf(t0)
                val b1 = b.valueAsOf(t1)
                if (b0.isNaN() || b1.isNaN()) continue
                val raw = Factors.raw(ser.values, ser.times, tsi, warm, i, b, null)
                val stress = s.filterOn && benchObjs[e.bench]?.belowSma(t0) == true
                val r = Factors.score(raw, ws, stress).score
                if (r.isNaN()) continue
                sc += r
                ex += (ser.values[j] / ser.values[i] - 1) - (b1 / b0 - 1)
            }
            if (sc.size >= 20) {
                val a = sc.toDoubleArray()
                val bb = ex.toDoubleArray()
                val ic = Stats.spearman(a, bb)
                if (!ic.isNaN()) {
                    ics += ic
                    obsSum += sc.size
                    val order = a.indices.sortedBy { a[it] }
                    val q = max(1, order.size / 5)
                    spreads += order.takeLast(q).map { bb[it] }.average() - order.take(q).map { bb[it] }.average()
                    if (first == 0L) first = t0
                    last = t1
                }
            }
            k += step
        }
        if (ics.isEmpty()) return null
        val lag = max(0, ceil(hd.toDouble() / step).toInt() - 1)
        return Lookback(hd, ics.size, obsSum / ics.size, ics.average(), neweyWestT(ics, lag), spreads.average(), first, last)
    }

    /** t-Wert des Mittelwerts mit Newey-West-Varianz (Bartlett-Gewichte). */
    fun neweyWestT(x: List<Double>, lag: Int): Double {
        val n = x.size
        if (n < 3) return Double.NaN
        val m = x.average()
        val d = x.map { it - m }
        fun gamma(l: Int): Double { var s = 0.0; for (i in l until n) s += d[i] * d[i - l]; return s / n }
        var v = gamma(0)
        for (l in 1..min(lag, n - 1)) v += 2 * (1 - l.toDouble() / (lag + 1)) * gamma(l)
        if (v <= 0) return Double.NaN
        return m / sqrt(v / n)
    }

    /** Vorauswahl für das Nachladen von Fundamentaldaten (langfristiges Profil, nur Kursfaktoren). */
    fun prescreen(scan: ScanResult, s: Settings, vixNow: Double, n: Int): List<Candidate> =
        scan.candidates.filter { !it.fundamentals && !it.pinned }
            .map { it to score(it, Horizon.LONG, s, stressFor(scan, it.entry, s, vixNow)).score }
            .filter { !it.second.isNaN() }
            .sortedByDescending { it.second }
            .take(n).map { it.first }

    /** Wichtigste Treiber eines Scores als kurze Texte (positiv zuerst). */
    fun drivers(r: ScoreResult, max: Int = 2): Pair<List<Part>, Part?> {
        val act = r.parts.filter { it.active }
        val pos = act.filter { it.contribution > 0.15 }.sortedByDescending { it.contribution * it.weight }.take(max)
        val neg = act.filter { it.contribution < -0.3 }.minByOrNull { it.contribution * it.weight }
        return pos to neg
    }
}

// ===================================================================== Berichte (Schlagzeilen)

/** Eine einer Aktie zugeordnete Schlagzeile. */
class Report(
    val title: String,
    val publisher: String,
    val link: String,
    val time: Long,
    /** Analystenstimme (Kursziel, Einstufung) */
    val analyst: Boolean,
    /** grobe Richtung einer Analystenstimme: +1 hoch, −1 runter, 0 unklar/bestätigt */
    val dir: Int,
)

class Mentions(val reports: List<Report>) {
    val count: Int get() = reports.size
    val analyst: Int get() = reports.count { it.analyst }
    val up: Int get() = reports.count { it.analyst && it.dir > 0 }
    val down: Int get() = reports.count { it.analyst && it.dir < 0 }
    val latest: Report? get() = reports.maxByOrNull { it.time }
}

/**
 * Entdecken über Berichte: wenige breite Google-News-Suchen (Nebenwerte, Analystenstimmen, Indexberichte)
 * und Zuordnung der Schlagzeilen zu den Aktien des Universums per Namensabgleich.
 * Grenzen: Fehlzuordnungen sind möglich; automatisch erzeugte Fülltexte werden aussortiert;
 * die Richtung einer Analystenstimme wird nur grob aus Schlüsselwörtern abgeleitet.
 */
object Reports {
    const val DAYS = 14

    private const val LOCALE_DE = GoogleNews.LOCALE_DE
    private const val LOCALE_US = "hl=en-US&gl=US&ceid=US:en"

    fun queries(r: Region): List<String> = when (r) {
        Region.DE -> listOf("SDAX Aktie", "MDAX Aktie", "Nebenwerte Aktie", "hebt Ziel für", "ANALYSE-FLASH", "Kaufempfehlung Aktie", "Kursziel Nebenwert")
        Region.US -> listOf("small cap stock", "small-cap stocks to buy", "raises price target", "initiates coverage", "upgraded to buy", "S&P SmallCap 600")
    }.map { "$it when:${DAYS}d" }

    fun locale(r: Region) = if (r == Region.DE) LOCALE_DE else LOCALE_US

    fun toJson(items: List<NewsItem>): JSONArray = JSONArray(items.map {
        JSONObject().put("t", it.title).put("p", it.publisher).put("l", it.link).put("z", it.time)
    })

    fun fromJson(a: JSONArray): List<NewsItem> = (0 until a.length()).mapNotNull { i ->
        val o = a.optJSONObject(i) ?: return@mapNotNull null
        NewsItem(o.optString("t"), o.optString("p"), o.optString("l"), o.optLong("z"), "Google News")
    }

    /** Alle Suchen einer Region; einzelne Fehlschläge werden toleriert. */
    fun fetch(r: Region, pauseMs: Long = 400): List<NewsItem> {
        val all = ArrayList<NewsItem>()
        val errs = ArrayList<String>()
        for (q in queries(r)) {
            try { all += GoogleNews.search(q, locale(r)) } catch (e: Exception) { errs += e.message ?: e.javaClass.simpleName }
            if (pauseMs > 0) Thread.sleep(pauseMs)
        }
        if (all.isEmpty() && errs.isNotEmpty()) throw IOException("Google News: " + errs.first())
        return all
    }

    private val IC = setOf(RegexOption.IGNORE_CASE)
    private val noise = listOf(
        Regex("So viel (Gewinn|Verlust)", IC),
        Regex("(hätte|hätten|wäre)\\b.{0,60}\\b(Investment|Investition|investiert)", IC),
        Regex("\\b(Acquires|Buys|Sells|Purchases|Sold|Bought|Trims|Raises|Lowers|Boosts|Cuts|Increases|Decreases|Reduces|Takes|Grows|Lifts)\\b.{0,40}\\b(Shares|Stake|Position|Holdings)\\b.{0,25}\\b(of|in)\\b", IC),
        Regex("\\b(Position|Stake|Holdings) (in|Lifted|Trimmed|Raised|Lowered|Cut|Boosted|Increased|Decreased)\\b", IC),
        Regex("Short Interest", IC),
    )

    fun isNoise(title: String) = noise.any { it.containsMatchIn(title) }

    private val analystRe = Regex(
        "(Kursziel|Ziel für|Ziel auf|Ziel bleibt|Ziel rauf|Ziel runter|Kaufempfehlung|Verkaufsempfehlung|hochgestuft|abgestuft|Hochstufung|Abstufung|" +
            "ANALYSE-FLASH|Analyst|['’](Buy|Sell|Hold|Kaufen|Verkaufen|Halten|Neutral|Overweight|Underweight|Outperform|Underperform)['’]|" +
            "Overweight|Underweight|Outperform|Underperform|Equal.?Weight|price target|\\bPT\\b|upgrade|downgrade|initiates coverage|coverage|rating|Strong Buy|" +
            "\\bto (Buy|Sell|Hold|Neutral)\\b)", IC,
    )
    private val posRe = Regex(
        "(\\bhebt\\b|hochgestuft|Hochstufung|Kaufempfehlung|Ziel rauf|\\bupgrade[sd]?\\b|\\braises\\b|\\blifts\\b|\\bboosts\\b|\\bups\\b|\\bbumps\\b|" +
            "\\bto (Buy|Outperform|Overweight|Strong Buy)\\b)", IC,
    )
    private val negRe = Regex(
        "(\\bsenkt\\b|abgestuft|Abstufung|Verkaufsempfehlung|Ziel runter|\\bdowngrade[sd]?\\b|\\bcuts\\b|\\blowers\\b|\\btrims\\b|\\bslashes\\b|" +
            "\\bto (Sell|Underweight|Underperform|Neutral|Hold|Reduce)\\b)", IC,
    )
    private val flipRe = Regex("\\b(dreht|startet|nimmt|initiates|starts|assumes|resumes|reinstates)\\b", IC)
    private val bullRe = Regex("(['’](Buy|Kaufen|Overweight|Outperform|Add|Accumulate)['’]|\\b(at|with) (Buy|Outperform|Overweight|Strong Buy)\\b)", IC)
    private val bearRe = Regex("(['’](Sell|Verkaufen|Underweight|Underperform|Reduce)['’]|\\b(at|with) (Sell|Underperform|Underweight)\\b)", IC)

    fun classify(title: String): Pair<Boolean, Int> {
        if (!analystRe.containsMatchIn(title)) return false to 0
        val up = posRe.containsMatchIn(title)
        val dn = negRe.containsMatchIn(title)
        val dir = when {
            up && !dn -> 1
            dn && !up -> -1
            up && dn -> 0
            flipRe.containsMatchIn(title) && bullRe.containsMatchIn(title) -> 1
            flipRe.containsMatchIn(title) && bearRe.containsMatchIn(title) -> -1
            else -> 0
        }
        return true to dir
    }

    /** Ordnet Schlagzeilen (ohne Dubletten und Fülltexte) den Aktien zu. */
    fun assign(items: List<NewsItem>, entries: List<UEntry>, nowSec: Long = System.currentTimeMillis() / 1000): Map<String, Mentions> {
        val m = Matcher(entries)
        val out = HashMap<String, MutableList<Report>>()
        val seen = HashSet<String>()
        for (it in items.sortedByDescending { it.time }) {
            if (it.time > 0 && nowSec - it.time > (DAYS + 1) * Series.DAY) continue
            val key = it.title.lowercase().filter { ch -> ch.isLetterOrDigit() }.take(60)
            if (key.isEmpty() || !seen.add(key) || isNoise(it.title)) continue
            val hits = m.match(it.title)
            if (hits.isEmpty()) continue
            val (an, dir) = classify(it.title)
            for (e in hits) out.getOrPut(e.symbol) { ArrayList() } += Report(it.title, it.publisher, it.link, it.time, an, dir)
        }
        return out.mapValues { Mentions(it.value) }
    }

    /**
     * Namensabgleich. Bei Überschneidungen gewinnt der längste Treffer („Porsche Automobil“ vor „Porsche“).
     * Mehrdeutige Namen ([UEntry.strict]) zählen nur mit Zusatz („Puma-Aktie“, „Ziel für Puma“) bzw. in den USA
     * mit vollem Namen oder Börsenkürzel. Ein Unternehmen, das selbst als Analysehaus auftritt
     * („StoneX upgrades …“), wird nicht gezählt.
     */
    class Matcher(entries: List<UEntry>) {
        private class Pat(val e: UEntry, val re: Regex, val needle: String)

        private val pats: List<Pat> = entries.flatMap { build(it) }

        fun match(title: String): List<UEntry> {
            val low = title.lowercase()
            class Hit(val e: UEntry, val start: Int, val end: Int)
            val hits = ArrayList<Hit>()
            for (p in pats) {
                if (!low.contains(p.needle)) continue
                for (mr in p.re.findAll(title)) {
                    if (isAnalystSubject(title, mr.range.last + 1)) continue
                    hits += Hit(p.e, mr.range.first, mr.range.last + 1)
                }
            }
            if (hits.isEmpty()) return emptyList()
            val taken = ArrayList<Hit>()
            for (h in hits.sortedByDescending { it.end - it.start }) {
                if (taken.none { it.start < h.end && h.start < it.end }) taken += h
            }
            return taken.map { it.e }.distinctBy { it.symbol }
        }

        private fun isAnalystSubject(title: String, end: Int): Boolean {
            val rest = title.substring(min(end, title.length))
            if (always.containsMatchIn(rest)) return true
            return targetVerb.containsMatchIn(rest) && targetWord.containsMatchIn(title)
        }

        companion object {
            private const val B = "(?<![\\p{L}\\p{N}])"
            private const val A = "(?![\\p{L}\\p{N}])"
            private val always = Regex("^\\s+(upgrades|downgrades|initiates|reiterates|maintains|resumes|assumes|reinstates)\\b", setOf(RegexOption.IGNORE_CASE))
            private val targetVerb = Regex("^\\s+(raises|lifts|boosts|cuts|lowers|trims|sets|adjusts|bumps|slashes)\\b", setOf(RegexOption.IGNORE_CASE))
            private val targetWord = Regex("(price target|\\bPT\\b|target price|Kursziel)", setOf(RegexOption.IGNORE_CASE))
            private val legal = Regex(",?\\s+(Inc\\.?|Corp\\.?|Corporation|Incorporated|Ltd\\.?|plc|N\\.V\\.|S\\.A\\.)$", setOf(RegexOption.IGNORE_CASE))

            private fun opts(k: String): Set<RegexOption> =
                if (k.length >= 5) setOf(RegexOption.IGNORE_CASE) else emptySet()

            private fun build(e: UEntry): List<Pat> {
                val core = News.queryName(e.name).removeSuffix(" Stiftung").trim()
                val keys = (listOf(core) + e.aliases).filter { it.length >= 2 }.distinct()
                val out = ArrayList<Pat>()
                for (k in keys) {
                    val q = Regex.escape(k)
                    val needle = k.lowercase()
                    if (!e.strict || k != core) {
                        out += Pat(e, Regex(B + q + A, opts(k)), needle)
                    } else if (e.region == Region.DE) {
                        out += Pat(e, Regex(B + q + "(?=-Aktie|-Papier|-Titel|-Chef|-Konzern|-Gruppe|-Vorstand|-Vz| Aktie| AG$A| SE$A| KGaA| Group$A)"), needle)
                        out += Pat(e, Regex("(?:Ziel für|belässt|hebt|senkt|stuft|dreht|startet|bestätigt|nimmt) " + q + "(?![\\p{L}\\p{N}-])"), needle)
                    } else {
                        var full = e.name.trim()
                        while (true) { val b = full; full = full.replace(legal, "").trim(); if (b == full) break }
                        if (full != core && full.contains(' ')) out += Pat(e, Regex(B + Regex.escape(full) + A, setOf(RegexOption.IGNORE_CASE)), full.lowercase())
                    }
                }
                if (e.region == Region.US) {
                    val t = Regex.escape(e.symbol.replace('-', '.'))
                    out += Pat(e, Regex("\\((?:(?:NYSE|NASDAQ|Nasdaq|NYSE American|NYSEAMERICAN|NYSEARCA)\\s?:\\s?)?$t\\)"), e.symbol.replace('-', '.').lowercase())
                    out += Pat(e, Regex("(?:NYSE|NASDAQ|Nasdaq)\\s?:\\s?$t$A"), e.symbol.replace('-', '.').lowercase())
                }
                return out
            }
        }
    }
}
