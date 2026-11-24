package de.tsi.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TsiCalcTest {
    @Test fun steadyRiseGives100() {
        val c = DoubleArray(200) { 100.0 + it }
        val r = TsiCalc.compute(c)!!
        assertEquals(100.0, r.tsi.last(), 1e-9)
    }

    @Test fun steadyFallGivesMinus100() {
        val c = DoubleArray(200) { 300.0 - it }
        assertEquals(-100.0, TsiCalc.compute(c)!!.tsi.last(), 1e-9)
    }

    @Test fun boundedAndTrendFlips() {
        val c = DoubleArray(300) { if (it < 150) 100.0 + it else 250.0 - (it - 150) * 1.5 }
        val r = TsiCalc.compute(c)!!
        assertTrue(r.tsi.all { it in -100.0..100.0 })
        assertTrue(r.tsi[140] > 0)
        assertTrue(r.tsi.last() < 0)
        assertEquals(Trend.STRONG_DOWN, Trend.of(r.tsi.last(), r.signal.last()))
    }

    @Test fun emaMatchesManual() {
        val e = TsiCalc.ema(doubleArrayOf(1.0, 2.0, 3.0), 3) // k = 0.5
        assertEquals(1.5, e[1], 1e-12)
        assertEquals(2.25, e[2], 1e-12)
    }
}
