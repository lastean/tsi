package de.tsi.app.core

/**
 * Kursquelle der App. Stooq wurde als Ersatz entfernt: Die Seite verlangt inzwischen eine
 * JavaScript-Browserprüfung, die eine native App nicht bestehen kann (CI-Diagnose 11/2026).
 */
object Prices {
    @Suppress("UNUSED_PARAMETER")
    fun chart(symbol: String, years: Int, knownName: String): StockData = Yahoo.chart(symbol, "${years}y")
}
