package de.tsi.app

import android.content.Context
import de.tsi.app.core.EventCalendar
import de.tsi.app.core.Fundamentals
import de.tsi.app.core.NewsItem
import de.tsi.app.core.NewsRadar
import de.tsi.app.core.Region
import de.tsi.app.core.Reports
import de.tsi.app.core.ScanResult
import de.tsi.app.core.SecurityIds
import de.tsi.app.core.Profile
import de.tsi.app.core.Sec
import de.tsi.app.core.Settings
import org.json.JSONObject
import java.io.File

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("tsi", Context.MODE_PRIVATE)
    fun load(): Settings = Settings.fromJson(prefs.getString("settings", null))
    fun save(s: Settings) = prefs.edit().putString("settings", s.toJson()).apply()
}

/** Zwischenspeicher für selten wechselnde Daten (schont Abfragelimits und Akku). */
class Cache(context: Context) {
    private val prefs = context.getSharedPreferences("tsi_cache", Context.MODE_PRIVATE)
    private val dir = context.cacheDir
    @Volatile private var tickers: Map<String, Long>? = null

    fun secTickers(contact: String): Map<String, Long> {
        tickers?.let { return it }
        val f = File(dir, "sec_tickers.json")
        val fresh = f.exists() && System.currentTimeMillis() - f.lastModified() < 7 * DAY_MS
        val body = if (fresh) f.readText() else Sec.fetchTickerJson(contact).also { f.writeText(it) }
        return Sec.parseTickers(body).also { tickers = it }
    }

    /**
     * Allgemeiner Zwischenspeicher. [loader] liefert null, wenn es keine Daten gibt (wird ebenfalls
     * gespeichert), und wirft bei Netzfehlern (wird nicht gespeichert).
     */
    private fun <T> cached(key: String, ttlMs: Long, enc: (T) -> JSONObject, dec: (JSONObject) -> T, loader: () -> T?): T? {
        prefs.getString(key, null)?.let { raw ->
            val o = runCatching { JSONObject(raw) }.getOrNull()
            if (o != null && System.currentTimeMillis() - o.optLong("ts") < ttlMs) {
                return o.optJSONObject("d")?.let { runCatching { dec(it) }.getOrNull() }
            }
        }
        val v = loader()
        val o = JSONObject().put("ts", System.currentTimeMillis())
        if (v != null) o.put("d", enc(v))
        prefs.edit().putString(key, o.toString()).apply()
        return v
    }

    fun fundamentals(symbol: String, loader: () -> Fundamentals?) =
        cached("f3_$symbol", 3 * DAY_MS, { it.toJson() }, { Fundamentals.fromJson(it) }, loader)

    fun profile(symbol: String, loader: () -> Profile?) =
        cached("p_$symbol", 14 * DAY_MS, { it.toJson() }, { Profile.fromJson(it) }, loader)

    /** ISIN/WKN ändern sich praktisch nie: 180 Tage */
    fun ids(symbol: String, loader: () -> SecurityIds?) =
        cached("id_$symbol", 180 * DAY_MS, { it.toJson() }, { SecurityIds.fromJson(it) }, loader)

    fun calendar(symbol: String, loader: () -> EventCalendar?) =
        cached("c_$symbol", 12 * HOUR_MS, { it.toJson() }, { EventCalendar.fromJson(it) }, loader)

    /** Ergebnisse des KI-News-Radars (7 Tage aufbewahrt; Alter wird in der App angezeigt). */
    fun radarGet(symbol: String): NewsRadar.Result? = prefs.getString("r_$symbol", null)?.let { raw ->
        runCatching { NewsRadar.Result.fromJson(JSONObject(raw)) }.getOrNull()
            ?.takeIf { System.currentTimeMillis() / 1000 - it.createdAt < 7 * 86_400 }
    }

    fun radarPut(symbol: String, r: NewsRadar.Result) = prefs.edit().putString("r_$symbol", r.toJson().toString()).apply()

    // ---- Top Potential (Dateien, da mehrere Hundert Aktien)

    fun scanGet(r: Region): ScanResult? = runCatching {
        File(dir, "pot1_${r.key}.json").takeIf { it.exists() }?.readText()?.let { ScanResult.fromJson(JSONObject(it)) }
    }.getOrNull()

    fun scanPut(s: ScanResult) {
        runCatching { File(dir, "pot1_${s.region.key}.json").writeText(s.toJson().toString()) }
    }

    fun reportsGet(r: Region): Pair<Long, List<NewsItem>>? = runCatching {
        File(dir, "rep1_${r.key}.json").takeIf { it.exists() }?.readText()?.let {
            val o = JSONObject(it)
            o.getLong("at") to Reports.fromJson(o.getJSONArray("items"))
        }
    }.getOrNull()

    fun reportsPut(r: Region, at: Long, items: List<NewsItem>) {
        runCatching { File(dir, "rep1_${r.key}.json").writeText(JSONObject().put("at", at).put("items", Reports.toJson(items)).toString()) }
    }

    fun clearFundamentals() {
        val e = prefs.edit()
        prefs.all.keys.filter { it.startsWith("f_") || it.startsWith("f2_") || it.startsWith("f3_") }.forEach { e.remove(it) }
        e.apply()
    }

    companion object {
        private const val HOUR_MS = 3_600_000L
        private const val DAY_MS = 24 * HOUR_MS
    }
}
