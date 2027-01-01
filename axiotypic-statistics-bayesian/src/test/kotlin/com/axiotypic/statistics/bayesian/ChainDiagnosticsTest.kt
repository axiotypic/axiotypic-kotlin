package com.axiotypic.statistics.bayesian

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChainDiagnosticsTest {
    @Test
    fun `rare events keep the precision of the one tail that varies`() {
        // Each first half has one event at the start. Each second half is constant. On the binary
        // scale the within variance is 1/(2n), the between variance 2/(7n²), and the average lag-one
        // product -1/(2n³). The second pair of correlations is negative, so only the first pair counts.
        val n = 500.0
        val within = 1 / (2 * n)
        val variance = within * (n - 1) / n + 2 / (7 * n * n)
        val correlation = 1 - (within + 1 / (2 * n * n * n)) / variance
        val expected = 4000 / (1 + 2 * correlation)
        for (rare in listOf(0.0, 1.0)) {
            val chains = List(4) { DoubleArray(1000) { if (it == 0) rare else 1 - rare } }
            val result = rankDiagnostics(chains)
            assertEquals(expected, result.bulk, 5e-11)
            assertEquals(expected, result.tail, 5e-11)
        }
    }

    @Test
    fun `a constant distance from the median cannot hide disagreement`() {
        val stuck = listOf(DoubleArray(8) { 1.0 }, DoubleArray(8) { 2.0 })
        val ranks = rankDiagnostics(stuck)
        assertEquals(Double.POSITIVE_INFINITY, ranks.rHat)
        // Each lag has correlation one. The rank rule stops after the first pair for halves of length four.
        assertEquals(8.0, ranks.bulk)
        assertEquals(8.0, ranks.tail)
        assertEquals(16.0 / 7.0, splitDiagnostics(stuck).effectiveSampleSize)
    }

    @Test
    fun `ties survive a median between adjacent representable values`() {
        for ((origin, step) in listOf(0.0 to Double.MIN_VALUE, 1e16 to 2.0)) {
            val inner = DoubleArray(8) { origin + (1 + it % 2) * step }
            val outer = DoubleArray(8) { origin + (it % 2) * 3 * step }
            assertEquals(Double.POSITIVE_INFINITY, rankDiagnostics(listOf(inner, outer)).rHat)
        }
    }

    @Test
    fun `split estimates ignore a finite middle draw even if it dwarfs both halves`() {
        val even = listOf(doubleArrayOf(1.0, 2.0, 3.0, 4.0, 3.0, 2.0))
        val odd = listOf(doubleArrayOf(1.0, 2.0, 3.0, Double.MAX_VALUE, 4.0, 3.0, 2.0))
        assertEquals(splitDiagnostics(even), splitDiagnostics(odd))
    }

    @Test
    fun `energy changes can be much larger or smaller than their squares can represent`() {
        assertEquals(2.0, energyFraction(doubleArrayOf(Double.MAX_VALUE, -Double.MAX_VALUE)))
        assertEquals(2.0, energyFraction(doubleArrayOf(0.0, Double.MIN_VALUE)))
        assertTrue(energyFraction(doubleArrayOf(2.0, Double.NaN)).isNaN())
    }
}
