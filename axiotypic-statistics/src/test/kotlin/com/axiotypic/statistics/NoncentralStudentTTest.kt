package com.axiotypic.statistics

import org.apache.commons.statistics.distribution.NormalDistribution
import org.apache.commons.statistics.distribution.TDistribution
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class NoncentralStudentTTest {
    @Test
    fun `zero shift gives the usual t distribution`() {
        for (df in listOf(0.7, 1.0, 3.9, 4.0, 30.0, 126.0)) {
            val central = TDistribution.of(df)
            val shifted = NoncentralStudentT(df, 0.0)
            assertEquals(0.0, shifted.quantile(0.5))
            assertEquals(0.5, shifted.cumulativeProbability(0.0))
            for (x in listOf(0.3, 1.0, 2.2, 6.0, 12.0)) {
                val upper = central.survivalProbability(x)
                val density = central.density(x)
                assertEquals(upper, shifted.upperProbability(x), 1e-13 * upper)
                assertEquals(upper, shifted.cumulativeProbability(-x), 1e-13 * upper)
                assertEquals(density, shifted.density(x), 1e-13 * density)
            }
            val critical = central.inverseSurvivalProbability(0.025)
            assertEquals(critical, shifted.upperQuantile(0.025), 1e-12 * critical)
        }
    }

    @Test
    fun `central tails agree with the integral on both sides of the direct calculation limit`() {
        for (df in listOf(2.0, 5.0, 64.0, 293.0, 2_000_001.0, 1e15)) {
            val central = NoncentralStudentT(df, 0.0)
            // A shift this small has no measurable effect but uses the noncentral integral.
            val integral = NoncentralStudentT(df, 1e-25)
            for (x in listOf(0.001, 2.0, 8.0, 37.0, 37.01, 1000.0, 100_000.0, 100_001.0)) {
                val expected = integral.upperProbability(x)
                assertEquals(expected, central.upperProbability(x), expected * 1e-12, "df=$df, x=$x")
                assertEquals(expected, central.cumulativeProbability(-x), expected * 1e-12, "df=$df, x=$x")
            }
        }
    }

    @Test
    fun `a tiny upper probability survives the intermediate calculations`() {
        val p = Double.MIN_VALUE
        // For two degrees of freedom the upper tail is 1 / (2 x²) to the precision available here.
        val x = 1 / sqrt(2 * p)
        assertEquals(x, NoncentralStudentT(2.0, 0.0).upperQuantile(p), 1e-13 * x)
        for (df in listOf(3.99, 4.0, 1e3, 1e5)) {
            val shifted = NoncentralStudentT(df, 30.0)
            val quantile = shifted.upperQuantile(p)
            assertTrue(quantile.isFinite())
            assertEquals(p, shifted.upperProbability(quantile))
        }
        val largeShift = NoncentralStudentT(1e3, 1e3)
        assertEquals(p, largeShift.cumulativeProbability(largeShift.quantile(p)))
    }

    @Test
    fun `reversing both signs swaps the tails`() {
        for (df in listOf(0.01, 1.0, 4.0, 30.0, 1e5, 1e15)) {
            val right = NoncentralStudentT(df, 2.3)
            val left = NoncentralStudentT(df, -2.3)
            for (x in listOf(-4.0, -0.2, 0.0, 1.0, 2.3, 50.0)) {
                assertEquals(right.upperProbability(x), left.cumulativeProbability(-x))
                assertEquals(right.density(x), left.density(-x))
            }
            for (p in listOf(0.025, 0.5, 0.9)) {
                assertEquals(right.upperQuantile(p), -left.quantile(p))
            }
        }
    }

    @Test
    fun `the sign of a quantile changes at the normal probability of a negative numerator`() {
        val distribution = NoncentralStudentT(7.0, 2.0)
        val below = NormalDistribution.of(0.0, 1.0).cumulativeProbability(-2.0)
        assertEquals(0.0, distribution.quantile(below), 1e-14)
        for (change in listOf(1e-3, 1e-8, 1e-12)) {
            val distance = below * change / distribution.density(0.0)
            val tolerance = 0.01 * distance + 1e-15
            assertEquals(distance, distribution.quantile(below * (1 + change)), tolerance)
            assertEquals(-distance, distribution.quantile(below * (1 - change)), tolerance)
        }
    }

    @Test
    fun `agreement of two early sums can be misleading`() {
        // Independent integrals from the .NET NoncentralStudentTDistributionTests.
        fun check(
            df: Double,
            shift: Double,
            x: Double,
            expected: Double,
        ) {
            assertEquals(expected, NoncentralStudentT(df, shift).cumulativeProbability(x), 1e-14 * expected)
        }
        check(2.0, 0.0, 0.908919, 0.770332854784995473)
        check(2.0, 0.016285, 1.010676, 0.786392923543966475)
        check(2.5536395116378654, 0.07305585647609823, -0.8578348422049858, 0.211401585032384439)
        check(3.0, 3.0, -0.1564148434, 0.000849166199927678331)
        check(2.0, 2.7, -0.2927248339, 0.00167060438456805189)
        check(1.0, 1.0, -0.7591374076, 0.070038235988477743)
        check(4.0, 5.74573004762963, 2.7764451052, 0.0140900502445692805)
    }

    @Test
    fun `the partial means on the two sides give the exaggeration of a significant result`() {
        // The two groups in PlannedTTestTests have 20 people each, a gain of 2 and a standard deviation of 10.
        val shift = 0.2 * sqrt(10.0)
        val right = NoncentralStudentT(38.0, shift)
        val left = NoncentralStudentT(38.0, -shift)
        val cutoff = 2.02439416391197
        val power = right.upperProbability(cutoff) + right.cumulativeProbability(-cutoff)
        val total = right.partialMean(cutoff) + left.partialMean(cutoff)
        assertEquals(0.094567327617303, power, 1e-12)
        assertEquals(3.76740231852206, total / power / shift, 1e-11)
        assertEquals(0.0, right.partialMean(Double.POSITIVE_INFINITY))
    }

    @Test
    fun `the mean of a rare significant estimate survives even when its probability rounds to zero`() {
        // The 40-digit integrals in PlannedTTestTests use the one-sided 0.025 cutoff for each study.
        fun check(
            df: Double,
            shift: Double,
            cutoff: Double,
            expected: Double,
        ) {
            val statistic = NoncentralStudentT(df, shift)
            val exaggeration = statistic.meanAbove(cutoff) / -shift
            assertEquals(expected, exaggeration, 1e-13 * expected)
        }
        check(1.0, -0.1, 1 / tan(PI * 0.025), 12.10070602876592)
        check(1.0, -1e6, 1 / tan(PI * 0.025), 1.999999999993988e-12)
        check(20.0, -8.0, 2.085963447265865, 0.1739585914256052)
        check(20.0, -40.0, 2.085963447265865, 0.01230884155118814)
        check(5412.0, -36.8, 1.9604024163293283, 0.05359697591493612)
        check(1e6, -1e4, 1.959966356814107, 0.0001940948932224789)
        check(1e15, -12.0, 1.9599639845400567, 0.1692400361452261)
        assertEquals(0.0, NoncentralStudentT(20.0, -40.0).upperProbability(2.085963447265865))
    }

    @Test
    fun `ends of the range and missing values`() {
        val statistic = NoncentralStudentT(5.0, 2.0)
        val infinity = Double.POSITIVE_INFINITY
        assertEquals(0.0, statistic.cumulativeProbability(-infinity))
        assertEquals(1.0, statistic.cumulativeProbability(infinity))
        assertEquals(0.0, statistic.upperProbability(infinity))
        assertEquals(1.0, statistic.upperProbability(-infinity))
        assertEquals(0.0, statistic.density(-infinity))
        assertEquals(-infinity, statistic.logDensity(infinity))
        assertEquals(-infinity, statistic.quantile(0.0))
        assertEquals(infinity, statistic.quantile(1.0))
        assertEquals(infinity, statistic.upperQuantile(0.0))
        assertEquals(-infinity, statistic.upperQuantile(1.0))
        assertTrue(statistic.quantile(Double.NaN).isNaN())
        assertTrue(statistic.upperQuantile(Double.NaN).isNaN())
        assertTrue(statistic.density(Double.NaN).isNaN())
        assertTrue(statistic.logDensity(Double.NaN).isNaN())
        assertTrue(statistic.cumulativeProbability(Double.NaN).isNaN())
        assertTrue(statistic.upperProbability(Double.NaN).isNaN())
    }

    @Test
    fun `invalid parameters and probabilities are rejected`() {
        for (df in listOf(0.0099, 1.1e15, Double.NaN)) {
            assertFailsWith<IllegalArgumentException> { NoncentralStudentT(df, 0.0) }
        }
        for (shift in listOf(-1.1e15, 1.1e15, Double.NaN)) {
            assertFailsWith<IllegalArgumentException> { NoncentralStudentT(1.0, shift) }
        }
        val statistic = NoncentralStudentT(10.0, 2.0)
        for (p in listOf(-0.01, 1.01)) {
            assertFailsWith<IllegalArgumentException> { statistic.quantile(p) }
            assertFailsWith<IllegalArgumentException> { statistic.upperQuantile(p) }
        }
    }
}
