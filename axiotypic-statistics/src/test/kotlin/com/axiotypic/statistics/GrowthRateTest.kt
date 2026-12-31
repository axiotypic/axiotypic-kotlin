package com.axiotypic.statistics

import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The cases and their limits are from the tests of axiotypic-dotnet, unless a comment says otherwise. */
class GrowthRateTest {
    private val nothing = ConfidenceInterval(Double.NaN, Double.NaN)

    /** The 97.5th percentile of Student's t with one degree of freedom. */
    private val oneDegreeQuantile = tan(0.475 * PI)

    @TestFactory
    fun `shared cases from R`() =
        readReference("growth_rate.json").objects("cases").map { case ->
            dynamicTest(case.name) {
                val gains = case.numbers("gains").map { it.toInt() }
                val times = case.numbers("times")
                if ("rejected" in case) {
                    assertFailsWith<IllegalArgumentException> { GrowthRate.estimate(gains, times) }
                } else {
                    val growth = GrowthRate.estimate(gains, times)
                    val (lower, upper) = growth.interval(case.number("level"))

                    assertEquals(case.number("degreesOfFreedom").toInt(), growth.degreesOfFreedom)
                    for ((name, value) in listOf(
                        "rate" to growth.rate,
                        "standardError" to growth.standardError,
                        "dispersion" to growth.dispersion,
                        "lower" to lower,
                        "upper" to upper,
                    )) {
                        // The file leaves out a result that is not defined.
                        assertEquals(if (name in case) case.number(name) else Double.NaN, value, 5e-12, name)
                    }
                }
            }
        }

    @Test
    fun `gets the gains and times from totals and dates`() {
        // The example in the README.
        val months = listOf(0.0, 1.0, 2.5, 3.0, 5.0, 6.0, 7.5)
        val words = listOf(120, 124, 135, 137, 150, 158, 163)
        val growth =
            GrowthRate.estimate(
                gains = words.zipWithNext { earlier, later -> later - earlier },
                times = months.zipWithNext { earlier, later -> later - earlier },
            )

        assertEquals(43 / 7.5, growth.rate)
        assertEquals(3.5, growth.interval().lower, 0.05)
        assertEquals(8.0, growth.interval().upper, 0.05)
    }

    @Test
    fun `gains that vary less than chance keep a dispersion of one`() {
        // Equal gains in equal times have no spread at all. Without the limit, the interval would have no width.
        val growth = GrowthRate.estimate(listOf(8, 8), listOf(2, 2))

        assertEquals(GrowthRate(rate = 4.0, standardError = 1.0, dispersion = 1.0, degreesOfFreedom = 1), growth)
        assertEquals(0.0, growth.interval().lower)
        assertEquals(4 + oneDegreeQuantile, growth.interval().upper, 1e-12)
    }

    @Test
    fun `a lower limit below zero becomes zero and leaves the upper limit`() {
        // The gains are 4 below and 4 above the 6 that the rate expects, so the dispersion is 2 * 16 / 6.
        val growth = GrowthRate.estimate(listOf(2, 10), listOf(1, 1))

        assertEquals(16 / 3.0, growth.dispersion)
        assertEquals(4.0, growth.standardError)
        assertTrue(growth.rate - oneDegreeQuantile * growth.standardError < 0)
        assertEquals(0.0, growth.interval().lower)
        assertEquals(6 + oneDegreeQuantile * 4, growth.interval().upper, 1e-11)
        // At a level of 0.5 the quantile is 1, so the lower limit is above zero.
        assertEquals(2.0, growth.interval(0.5).lower, 1e-12)
    }

    @Test
    fun `without any gain only the rate is known`() {
        val growth = GrowthRate.estimate(listOf(0, 0, 0), listOf(1.0, 0.5, 2.0))

        assertEquals(GrowthRate(0.0, Double.NaN, Double.NaN, 2), growth)
        assertEquals(nothing, growth.interval())

        // One gain is enough for an interval. The terms are 4 / 3 and 1 / 3 twice, so the dispersion is 1.
        val one = GrowthRate.estimate(listOf(0, 1, 0), listOf(1, 1, 1))
        assertEquals(1.0, one.dispersion)
        assertEquals(1 / 3.0, one.standardError)
    }

    @Test
    fun `another unit of time only scales the rate`() {
        // The sum of the longest times would overflow a Double, and the shortest times are subnormal.
        val gains = listOf(4, 11, 2, 13)
        val times = listOf(1.0, 3.0, 1.0, 2.0)
        val expected = GrowthRate.estimate(gains, times)
        for (exponent in listOf(1000, 1022, -1000, -1074)) {
            val actual = GrowthRate.estimate(gains, times.map { Math.scalb(it, exponent) })

            assertEquals(expected.dispersion, actual.dispersion)
            assertEquals(Math.scalb(expected.rate, -exponent), actual.rate)
            assertEquals(Math.scalb(expected.standardError, -exponent), actual.standardError)
        }
    }

    @Test
    fun `the largest gains and times do not overflow`() {
        val growth = GrowthRate.estimate(List(3) { Int.MAX_VALUE }, List(3) { Double.MAX_VALUE })
        assertEquals(Int.MAX_VALUE / Double.MAX_VALUE, growth.rate)
        assertEquals(1.0, growth.dispersion)

        // The first time is nothing beside the second, and its gain is zero. Its share must not become NaN.
        val lopsided = GrowthRate.estimate(listOf(0, 9), listOf(Double.MIN_VALUE, Double.MAX_VALUE))
        assertEquals(1.0, lopsided.dispersion)
        assertTrue(lopsided.rate > 0)
    }

    @Test
    fun `a standard error that fits survives a dispersion that does not`() {
        // The only gain comes in a period that is almost nothing beside the others. The dispersion is then one long time
        // over the short time, and the standard error is the rate times the root of the dispersion.
        fun check(
            shortTime: Double,
            longTimes: List<Double>,
            dispersion: Double,
            standardError: Double,
            quantile: Double,
        ) {
            val growth = GrowthRate.estimate(listOf(1) + longTimes.map { 0 }, listOf(shortTime) + longTimes)
            assertEquals(1 / longTimes[0] / longTimes.size, growth.rate)
            assertRelative(dispersion, growth.dispersion, 1e-13)
            assertRelative(standardError, growth.standardError, 1e-13)
            assertEquals(0.0, growth.interval().lower)
            assertRelative(quantile * standardError, growth.interval().upper, 1e-12)
        }

        // With two degrees of freedom, the quantile for a level c is c * sqrt(2 / (1 - c^2)).
        check(1e-300, listOf(1e8, 1e8), 1e308, 5e145, 0.95 * sqrt(2 / (1 - 0.95 * 0.95)))
        check(1e-200, listOf(1e200), Double.POSITIVE_INFINITY, 1.0, oneDegreeQuantile)
        check(Double.MIN_VALUE, listOf(Double.MAX_VALUE), Double.POSITIVE_INFINITY, 33554432.0, oneDegreeQuantile)
    }

    @Test
    fun `a standard error that does not fit leaves no upper limit`() {
        // The rate is 1.25e307 and the standard error is 16 times that. At this level, .NET gives a limit of 1.8e308.
        val growth = GrowthRate.estimate(listOf(513, 0, 0), listOf(8e-308, 2.048e-305, 2.048e-305))

        assertRelative(1.25e307, growth.rate, 1e-14)
        assertEquals(Double.POSITIVE_INFINITY, growth.standardError)
        assertEquals(ConfidenceInterval(0.0, Double.POSITIVE_INFINITY), growth.interval(0.5))
    }

    @Test
    fun `invalid arguments are refused`() {
        assertFailsWith<IllegalArgumentException> { GrowthRate.estimate(emptyList(), emptyList()) }
        assertFailsWith<IllegalArgumentException> { GrowthRate.estimate(listOf(5), listOf(1)) }
        assertFailsWith<IllegalArgumentException> { GrowthRate.estimate(listOf(5, 6), listOf(1)) }
        assertFailsWith<IllegalArgumentException> { GrowthRate.estimate(listOf(5, -1), listOf(1, 1)) }
        for (time in listOf(0.0, -0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertFailsWith<IllegalArgumentException> { GrowthRate.estimate(listOf(5, 6), listOf(1.0, time)) }
        }
        for (gains in listOf(listOf(5, 6), listOf(0, 0))) {
            val growth = GrowthRate.estimate(gains, listOf(1, 1))
            for (level in listOf(0.0, 1.0, -0.5, Double.NaN)) {
                assertFailsWith<IllegalArgumentException> { growth.interval(level) }
            }
        }
    }

    private fun assertRelative(
        expected: Double,
        actual: Double,
        limit: Double,
    ) = assertTrue(expected == actual || abs(actual / expected - 1) < limit, "Expected $expected, and got $actual.")
}
