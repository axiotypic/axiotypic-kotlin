package com.axiotypic.statistics

import kotlin.math.nextDown
import kotlin.math.nextUp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DescriptiveStatisticsTest {
    @Test
    fun `describes whole numbers`() {
        val description = listOf(4, 1, 3, 2).describe()

        assertEquals(4, description.count)
        assertEquals(2.5, description.mean)
        assertEquals(1.0, description.minimum)
        assertEquals(1.75, description.lowerQuartile)
        assertEquals(2.5, description.median)
        assertEquals(3.25, description.upperQuartile)
        assertEquals(4.0, description.maximum)
    }

    @Test
    fun `the examples in the documentation are right`() {
        val scores = listOf(12.0, 15.5, 9.0, 14.0)

        assertEquals(13.0, scores.describe().median)
        assertEquals(15.05, scores.quantile(0.9), 1e-14)
    }

    @Test
    fun `a missing value leaves only the count`() {
        val expected = nothing.copy(count = 3)

        assertEquals(expected, listOf(1.0, null, 3.0).describe())
        assertEquals(expected, listOf(1.0, Double.NaN, 3.0).describe())
        assertEquals(expected, listOf(1, null, 3).describe())
        assertEquals(Double.NaN, listOf(1.0, null, 3.0).quantile(0.0))
        assertEquals(2.0, listOf(1.0, null, 3.0).filterNotNull().describe().mean)
    }

    @Test
    fun `a statistic that needs more values is NaN`() {
        val one = listOf(5.0).describe()
        val two = listOf(1.0, 2.0).describe()
        val three = listOf(1.0, 2.0, 4.0).describe()

        assertEquals(listOf(5.0, 5.0, 5.0), listOf(one.mean, one.lowerQuartile, one.maximum))
        assertEquals(Double.NaN, one.standardDeviation)
        assertEquals(0.7071067811865476, two.standardDeviation)
        assertEquals(Double.NaN, two.skewness)
        assertEquals(0.935219529582825, three.skewness, 1e-15)
        assertEquals(Double.NaN, three.kurtosis)
    }

    @Test
    fun `equal values have no shape`() {
        // The rounded sum of ten times 0.1 is not one, which would suggest a spread.
        for (value in listOf(0.0, 0.1, 1e300, -Double.MIN_VALUE)) {
            val description = List(10) { value }.describe()

            assertEquals(value, description.mean)
            assertEquals(0.0, description.standardDeviation)
            assertEquals(Double.NaN, description.skewness)
            assertEquals(Double.NaN, description.kurtosis)
        }
    }

    @Test
    fun `an infinite value leaves the mean and the quantiles`() {
        val description = listOf(1.0, 2.0, Double.POSITIVE_INFINITY).describe()

        assertEquals(Double.POSITIVE_INFINITY, description.mean)
        assertEquals(Double.NaN, description.standardDeviation)
        assertEquals(Double.NaN, description.skewness)
        assertEquals(2.0, description.median)
        assertEquals(Double.POSITIVE_INFINITY, description.upperQuartile)
        assertEquals(Double.NaN, listOf(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY).describe().mean)
        assertEquals(Double.NaN, listOf(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY).quantile(0.5))
    }

    @Test
    fun `the largest and the smallest numbers keep their digits`() {
        val values = listOf(0.0, 1.0, 3.0, 10.0)
        val expected = values.describe()

        for (unit in listOf(Double.MIN_VALUE, 1e-300, 1.7e307)) {
            val scaled = values.map { it * unit }.describe()
            assertEquals(expected.skewness, scaled.skewness, 1e-12)
            assertEquals(expected.kurtosis, scaled.kurtosis, 1e-12)
        }
        assertEquals(Double.MAX_VALUE, listOf(Double.MAX_VALUE, Double.MAX_VALUE).describe().mean)
        assertEquals(0.0, listOf(-Double.MAX_VALUE, Double.MAX_VALUE).describe().median)
        assertEquals(1 / 3.0, listOf(1e16, 1.0, -1e16).describe().mean)
    }

    @Test
    fun `a quantile between two values rounds once`() {
        assertEquals(17.5, listOf(10, 20, 30, 40).quantile(0.25))
        // This is close to zero, because the numbers are not quite -0.1 and 0.3. The value is from exact fractions.
        assertEquals(-6.938893903907228e-18, listOf(-0.1, 0.3).quantile(0.25))
    }

    @Test
    fun `a quantile just off the midpoint of adjacent subnormal values rounds to the nearer one`() {
        val unit = Double.MIN_VALUE
        val lower = listOf(unit, 2 * unit)
        val upper = listOf(2 * unit, 3 * unit)
        assertEquals(unit, lower.quantile(0.5.nextDown()))
        assertEquals(2 * unit, lower.quantile(0.5))
        assertEquals(2 * unit, upper.quantile(0.5))
        assertEquals(3 * unit, upper.quantile(0.5.nextUp()))
    }

    @Test
    fun `numbers become Double first`() {
        // .NET adds whole numbers exactly, which gives -0.5.
        assertEquals(0.0, listOf(Long.MIN_VALUE, Long.MAX_VALUE).describe().median)
    }

    @Test
    fun `invalid arguments are refused`() {
        assertFailsWith<IllegalArgumentException> { emptyList<Double>().describe() }
        assertFailsWith<IllegalArgumentException> { emptyList<Double>().quantile(0.5) }
        for (probability in listOf(-0.1, 1.1, Double.NaN)) {
            assertFailsWith<IllegalArgumentException> { listOf(1.0, 2.0).quantile(probability) }
        }
    }

    private val nothing =
        DescriptiveStatistics(
            count = 0,
            mean = Double.NaN,
            standardDeviation = Double.NaN,
            minimum = Double.NaN,
            lowerQuartile = Double.NaN,
            median = Double.NaN,
            upperQuartile = Double.NaN,
            maximum = Double.NaN,
            skewness = Double.NaN,
            kurtosis = Double.NaN,
        )
}
