package de.tsi.app

import android.content.Context
import de.tsi.app.core.Fundamentals
import de.tsi.app.core.Sec
import de.tsi.app.core.Settings
import org.json.JSONObject
import java.io.File

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("tsi", Context.MODE_PRIVATE)
    fun load(): Settings = Settings.fromJson(prefs.getString("settings", null))
    fun save(s: Settings) = prefs.edit().putString("settings", s.toJson()).apply()
}

/** Zwischenspeicher für SEC-Daten (ändern sich nur quartalsweise; schont das Abfragelimit). */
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
     * Fundamentaldaten mit 3 Tagen Zwischenspeicher. [loader] liefert null, wenn es keine Daten gibt
     * (wird ebenfalls gespeichert), und wirft bei Netzfehlern (wird nicht gespeichert).
     */
    fun fundamentals(symbol: String, loader: () -> Fundamentals?): Fundamentals? {
        val key = "f2_$symbol"
        prefs.getString(key, null)?.let { raw ->
            val o = JSONObject(raw)
            if (System.currentTimeMillis() - o.optLong("ts") < 3 * DAY_MS) {
                return o.optJSONObject("d")?.let { Fundamentals.fromJson(it) }
            }
        }
        val f = loader()
        val o = JSONObject().put("ts", System.currentTimeMillis())
        if (f != null) o.put("d", f.toJson())
        prefs.edit().putString(key, o.toString()).apply()
        return f
    }

    fun clearFundamentals() {
        val e = prefs.edit()
        prefs.all.keys.filter { it.startsWith("f_") || it.startsWith("f2_") }.forEach { e.remove(it) }
        e.apply()
    }

    companion object { private const val DAY_MS = 86_400_000L }
}
