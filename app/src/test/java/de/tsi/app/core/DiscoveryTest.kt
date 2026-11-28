package de.tsi.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp
import kotlin.random.Random

class DiscoveryTest {
    private val now = 1_795_766_400L // 27.11.2026

    @Test fun universeIntegrity() {
        val de = Universe.of(Region.DE)
        val us = Universe.of(Region.US)
        assertEquals(120, de.size)
        assertTrue("US-Universum zu klein: ${us.size}", us.size in 580..610)
        assertEquals(Universe.all.size, Universe.all.map { it.symbol }.toSet().size)
        assertEquals(50, de.count { it.index == "MDAX" })
        assertEquals(70, de.count { it.index == "SDAX" })
        assertTrue(de.all { it.symbol.endsWith(".DE") && it.sector in Sectors.table.keys })
        assertTrue(us.all { it.sector in Sectors.table.keys })
        // Keine DAX-Werte im Nebenwerte-Universum
        assertTrue(listOf("SAP.DE", "SIE.DE", "ALV.DE", "RHM.DE").none { Universe.find(it) != null })
        assertEquals("^MDAXI", Benchmarks.forSymbol("HAG.DE", Benchmarks.AUTO))
        assertEquals("^SDAXI", Benchmarks.forSymbol("ohb.de", Benchmarks.AUTO))
        assertEquals("^SP600", Benchmarks.forSymbol("RDNT", Benchmarks.AUTO))
        assertEquals("^GDAXI", Benchmarks.forSymbol("HAG.DE", "^GDAXI"))
        assertEquals("SDAX", Benchmarks.name("^SDAXI"))
        val p911 = Universe.find("P911.DE")!!
        assertEquals("Dr. Ing. h.c. F. Porsche AG", p911.name)
        assertTrue(Universe.find("PUM.DE")!!.strict)
    }

    @Test fun sparkParse() {
        val body = """{"HAG.DE":{"timestamp":[1795420800,1795507200,1795593600,1795680000,1795766400],"symbol":"HAG.DE",
            "chartPreviousClose":75.12,"close":[76.86,null,77.22,79.38,83.22],"dataGranularity":300},
            "XYZ":{"timestamp":[1795420800],"close":[1.0]}}"""
        val m = Spark.parse(body)
        assertEquals(setOf("HAG.DE"), m.keys)
        assertEquals(4, m.getValue("HAG.DE").size)
        assertEquals(83.22, m.getValue("HAG.DE").last(), 1e-9)
        assertTrue(Spark.path(listOf("A", "B.DE"), "2y").contains("symbols=A%2CB.DE&range=2y"))
    }

    private fun matchSyms(m: Reports.Matcher, t: String) = m.match(t).map { it.symbol }.toSet()

    @Test fun headlineMatching() {
        val m = Reports.Matcher(Universe.all)
        assertEquals(setOf("PAH3.DE"), matchSyms(m, "MDAX-Papier Porsche Automobil-Aktie: So viel Verlust hätte ein Investment"))
        assertEquals(setOf("P911.DE"), matchSyms(m, "Porsche liefert weniger Autos aus"))
        assertEquals(setOf("TLX.DE"), matchSyms(m, "ANALYSE-FLASH: Goldman hebt Ziel für Talanx auf 144 Euro - 'Buy'"))
        assertEquals(setOf("R3NK.DE"), matchSyms(m, "Renk Aktie: Im Schlepptau von Rheinmetall ging es hoch"))
        // Mehrdeutige Namen nur mit Zusatz
        assertEquals(emptySet<String>(), matchSyms(m, "Bundeswehr bestellt weitere Puma-Schützenpanzer"))
        assertEquals(setOf("PUM.DE"), matchSyms(m, "ANALYSE-FLASH: JPMorgan senkt Puma SE auf 'Underweight' - Ziel 21 Euro"))
        assertEquals(setOf("PUM.DE"), matchSyms(m, "Puma-Aktie bricht ein"))
        assertEquals(emptySet<String>(), matchSyms(m, "Der Fuchs im Hühnerstall"))
        assertEquals(setOf("FPE.DE"), matchSyms(m, "Berenberg hebt Ziel für Fuchs auf 48 Euro"))
        assertEquals(emptySet<String>(), matchSyms(m, "Ein rationaler Blick auf den Markt"))
        // USA: Analysehaus ist kein Treffer, generische Wörter nur mit Kürzel/vollem Namen
        assertEquals(emptySet<String>(), matchSyms(m, "StoneX upgrades NVIDIA to Buy from Hold, sets price target at \$270"))
        assertEquals(emptySet<String>(), matchSyms(m, "Weekly Recap: Q2 EBITDA falls"))
        assertEquals(setOf("BOX"), matchSyms(m, "Box (NYSE:BOX) upgraded to buy by UBS"))
        assertEquals(emptySet<String>(), matchSyms(m, "Box office weekend: new record"))
        assertEquals(setOf("RDNT"), matchSyms(m, "Mizuho initiates coverage of RadNet at Outperform, sets price target at \$93"))
        assertEquals(setOf("ITGR"), matchSyms(m, "A landscape-supply company will replace Integer Holdings in a small-company stock index"))
        assertEquals(setOf("GKOS"), matchSyms(m, "Glaukos raises full-year revenue guidance"))
    }

    @Test fun noiseAndClassification() {
        assertTrue(Reports.isNoise("MDAX-Titel Aurubis-Aktie: So viel hätten Anleger an einem Aurubis-Investment verdient"))
        assertTrue(Reports.isNoise("Vanguard Group Inc. Acquires 12,345 Shares of RadNet, Inc."))
        assertFalse(Reports.isNoise("Mizuho initiates coverage of RadNet at Outperform"))
        assertEquals(true to 1, Reports.classify("ANALYSE-FLASH: Goldman hebt Ziel für Talanx auf 144 Euro - 'Buy'"))
        assertEquals(true to -1, Reports.classify("ANALYSE-FLASH: Berenberg senkt Ziel für OHB auf 346 Euro - 'Buy'"))
        assertEquals(true to 1, Reports.classify("ANALYSE-FLASH: JPMorgan hebt Schaeffler auf 'Overweight' - Ziel gesenkt"))
        assertEquals(true to 0, Reports.classify("ANALYSE-FLASH: UBS belässt Bechtle auf 'Buy' - Ziel 42 Euro"))
        assertEquals(true to -1, Reports.classify("ANALYSE-FLASH: JPMorgan dreht Nemetschek auf 'Underweight' - Ziel klar halbiert"))
        assertEquals(true to 1, Reports.classify("Mizuho initiates coverage of RadNet at Outperform, sets price target at \$93"))
        assertEquals(true to -1, Reports.classify("Barclays downgrades Kion to Equal Weight"))
        assertEquals(false to 0, Reports.classify("Renk Aktie: Im Schlepptau von Rheinmetall ging es hoch"))
    }

    @Test fun assignDedupAndWindow() {
        val items = listOf(
            NewsItem("ANALYSE-FLASH: Goldman hebt Ziel für Talanx auf 144 Euro - 'Buy'", "dpa-AFX", "https://a", now - 3600, "Google News"),
            NewsItem("ANALYSE-FLASH: Goldman hebt Ziel für Talanx auf 144 Euro - 'Buy'", "finanzen.net", "https://b", now - 7200, "Google News"),
            NewsItem("Talanx-Aktie: So viel Gewinn hätte ein Investment abgeworfen", "x", "https://c", now - 100, "Google News"),
            NewsItem("Talanx übernimmt Versicherer", "x", "https://d", now - 40 * 86_400, "Google News"),
            NewsItem("Hensoldt Aktie: BlackRock meldet Anteil", "x", "https://e", now - 500, "Google News"),
        )
        val r = Reports.assign(items, Universe.of(Region.DE), now)
        assertEquals(1, r.getValue("TLX.DE").count)
        assertEquals(1, r.getValue("TLX.DE").up)
        assertEquals(1, r.getValue("HAG.DE").count)
        assertEquals(0, r.getValue("HAG.DE").analyst)
        assertEquals(2, r.size)
    }

    /** Synthetische Kurse: eine Hälfte mit dauerhaft positivem, die andere mit negativem Drift. */
    private fun synth(region: Region, n: Int, seed: Int): Map<String, Series> {
        val rnd = Random(seed)
        val times = LongArray(n) { now - (n - 1 - it) * 86_400L }
        val out = HashMap<String, Series>()
        val entries = Universe.of(region)
        entries.forEachIndexed { k, e ->
            val mu = if (k % 2 == 0) 0.0012 else -0.0008
            var p = 50.0
            out[e.symbol] = Series(times, DoubleArray(n) { if (it > 0) p *= exp(mu + 0.012 * rnd.nextDouble(-1.0, 1.0)); p })
        }
        for (b in Universe.benches(region)) {
            var p = 1000.0
            out[b] = Series(times, DoubleArray(n) { if (it > 0) p *= exp(0.0002 + 0.006 * rnd.nextDouble(-1.0, 1.0)); p })
        }
        return out
    }

    @Test fun evaluateAndLookback() {
        val s = Settings()
        val data = synth(Region.DE, 505, 7).toMutableMap()
        // Veraltete Aktie (z. B. nach Übernahme) und zu kurze Historie werden übersprungen
        data["AIXA.DE"] = data.getValue("AIXA.DE").let { Series(it.times.copyOfRange(0, 480), it.values.copyOfRange(0, 480)) }
        data["AT1.DE"] = data.getValue("AT1.DE").takeLast(100)
        val scan = Discovery.evaluate(Region.DE, data, s, now)
        assertEquals(118, scan.candidates.size)
        assertEquals(2, scan.skipped)
        val c = scan.candidates.first { it.symbol == "AMV0.DE" }
        assertFalse(c.raw[Factor.MOM.ordinal].isNaN())
        assertTrue(c.raw[Factor.QUALITY.ordinal].isNaN())
        assertTrue(c.spark.size in 50..53)
        // Dauerhafter Drift: Momentum-Profile müssen das im Rückblick erkennen
        val lb = scan.lookback[Horizon.SHORT]
        assertNotNull(lb)
        assertTrue("Stichtage ${lb!!.periods}", lb.periods >= 9)
        assertTrue("IC ${lb.meanIc}", lb.meanIc > 0.3)
        assertTrue("t ${lb.t}", lb.t > 2)
        assertTrue(lb.spread > 0)
        val long = scan.lookback[Horizon.LONG]!!
        assertTrue(long.meanIc > 0.3)
        // Score: positiver Drift oben
        val ranked = scan.candidates.sortedByDescending { Discovery.score(it, Horizon.SHORT, s, false).score }
        val topHalf = ranked.take(30).map { it.symbol }
        val ups = Universe.of(Region.DE).filterIndexed { k, _ -> k % 2 == 0 }.map { it.symbol }.toSet()
        assertTrue(topHalf.count { it in ups } >= 27)
        // Fundamentaldaten nachladen: Qualität und Bewertung werden gesetzt
        val f = Fundamentals(grossProfit = 40.0, assets = 100.0, eps = 5.0, asOf = "2026-09-30")
        val e = c.withFundamentals(f, s)
        assertEquals(0.4, e.raw[Factor.QUALITY.ordinal], 1e-9)
        assertFalse(e.raw[Factor.VALUE.ordinal].isNaN())
        assertTrue(e.fundamentals)
        // JSON-Rundreise
        val back = ScanResult.fromJson(org.json.JSONObject(scan.withCandidates(scan.candidates.map { if (it.symbol == c.symbol) e else it }).toJson().toString()))
        assertEquals(scan.candidates.size, back.candidates.size)
        val cb = back.candidates.first { it.symbol == c.symbol }
        assertEquals(e.pe, cb.pe, 1e-9)
        assertTrue(cb.fundamentals)
        assertEquals(lb.meanIc, back.lookback[Horizon.SHORT]!!.meanIc, 1e-12)
        assertEquals(scan.benchBelow, back.benchBelow)
        // Vorauswahl schließt bereits ergänzte Werte aus
        val pre = Discovery.prescreen(back, s, Double.NaN, 25)
        assertEquals(25, pre.size)
        assertTrue(pre.none { it.symbol == c.symbol })
    }

    @Test fun neweyWest() {
        val x = listOf(0.1, 0.2, 0.15, 0.05, 0.12, 0.18, 0.09, 0.11)
        val t0 = Discovery.neweyWestT(x, 0)
        val m = x.average()
        val sd = Stats.sd(x)
        // Lag 0: entspricht dem einfachen t-Wert (bis auf n vs. n-1 im Nenner)
        assertEquals(m / (sd / kotlin.math.sqrt(x.size.toDouble())) * kotlin.math.sqrt(x.size / (x.size - 1.0)), t0, 1e-9)
        // Positiv autokorrelierte Reihe: Newey-West-t kleiner als naiver t-Wert
        val ac = listOf(0.1, 0.11, 0.12, 0.13, 0.12, 0.11, 0.1, 0.09, 0.08, 0.09, 0.1, 0.11)
        assertTrue(Discovery.neweyWestT(ac, 2) < Discovery.neweyWestT(ac, 0))
        assertTrue(Discovery.neweyWestT(listOf(1.0, 1.0, 1.0), 1).isNaN())
    }
}
