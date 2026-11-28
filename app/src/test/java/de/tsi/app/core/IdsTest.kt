package de.tsi.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IdsTest {
    @Test fun isinChecksum() {
        listOf("DE0007164600", "US0378331005", "US67066G1040", "LU1673108939", "DE000PAG9113", "US10316T1043").forEach { assertTrue(it, Ids.isinValid(it)) }
        assertFalse(Ids.isinValid("DE0007164601"))
        assertFalse(Ids.isinValid("US037833100"))
        assertFalse(Ids.isinValid(""))
    }

    private fun hit(isin: String, wkn: String, sym: String, name: String) =
        """{"type":"InstrumentSearchResult","entityType":"STOCK","isin":"$isin","wkn":"$wkn","symbol":"$sym","name":"$name"}"""

    @Test fun parseAndPick() {
        val body = """{"facets":[{"type":"STOCK","results":[
            ${hit("LU2333563281", "A3CM2W", "TNIE", "Tonies")},
            ${hit("US0758871091", "857675", "BOX", "Becton Dickinson and Co.")},
            ${hit("US10316T1043", "A110YG", "3BX", "BOX Inc.")},
            ${hit("US42701C1071", "A3CNVP", "HAG0", "Hensoldt (ADR)")},
            ${hit("DE000HAG0005", "HAG000", "HAG", "Hensoldt")}]},
            {"type":"BOND","results":[${hit("DE000A3H2V19", "A3H2V1", "", "Anleihe")}]}]}"""
        val hits = Ids.parse(body)
        assertEquals(5, hits.size)
        // US: gleiches Börsenkürzel bei einem anderen Unternehmen darf nicht gewinnen
        assertEquals("US10316T1043", Ids.pick(hits, "BOX", "Box, Inc.")?.isin)
        // DE: Xetra-Kürzel, kein ADR
        assertEquals("DE000HAG0005", Ids.pick(hits, "HAG.DE", "Hensoldt AG")?.isin)
        assertNull(Ids.pick(hits, "XYZ", "Unbekannt Corp"))
        assertEquals(listOf("xenia", "hotels", "resorts"), Ids.tokens("Xenia Hotels & Resorts, Inc."))
    }
}
