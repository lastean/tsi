package de.tsi.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class WatchItem(val symbol: String, val name: String)

class WatchlistStore(context: Context) {
    private val prefs = context.getSharedPreferences("tsi", Context.MODE_PRIVATE)

    fun load(): List<WatchItem> {
        val raw = prefs.getString("watchlist", null) ?: return DEFAULTS
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) {
                val o = arr.getJSONObject(it)
                WatchItem(o.getString("s"), o.optString("n", ""))
            }
        } catch (e: Exception) {
            DEFAULTS
        }
    }

    fun save(list: List<WatchItem>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("s", it.symbol).put("n", it.name)) }
        prefs.edit().putString("watchlist", arr.toString()).apply()
    }

    companion object {
        val DEFAULTS = listOf(
            WatchItem("SAP.DE", "SAP SE"),
            WatchItem("SIE.DE", "Siemens Aktiengesellschaft"),
            WatchItem("ALV.DE", "Allianz SE"),
            WatchItem("DTE.DE", "Deutsche Telekom AG"),
            WatchItem("RHM.DE", "Rheinmetall AG"),
            WatchItem("MBG.DE", "Mercedes-Benz Group AG"),
            WatchItem("AAPL", "Apple Inc."),
            WatchItem("MSFT", "Microsoft Corporation"),
            WatchItem("NVDA", "NVIDIA Corporation"),
            WatchItem("AMZN", "Amazon.com, Inc."),
            WatchItem("GOOGL", "Alphabet Inc."),
            WatchItem("TSLA", "Tesla, Inc."),
        )
    }
}
