package com.axiotypic.statistics

import kotlin.math.PI
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LinearRegressionTest {
    private val nothing = ConfidenceInterval(Double.NaN, Double.NaN)

    @Test
    fun `fits a line and predicts a response`() {
        // From the documentation of axiotypic-dotnet.
        val line = LinearRegression.fit(listOf(0, 1, 1, 3, 3, 4), listOf(1.0, 3.0, 5.0, 3.0, 4.0, 7.0))

        assertEquals(4.75, line.predict(3.0))
        assertEquals(0.917, line.slope, 0.0005)
        assertEquals(-0.397, line.slopeInterval().lower, 0.0005)
        assertEquals(2.231, line.slopeInterval().upper, 0.0005)
        assertEquals(0.125, line.pValue, 0.0005)
    }

    @Test
    fun `a missing or infinite value leaves nothing to fit`() {
        val sample = listOf(1, 2, 3)
        for (value in listOf(null, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            val other = listOf(1.0, 2.0, value)
            for (includeIntercept in listOf(true, false)) {
                for (line in listOf(
                    LinearRegression.fit(other, sample, includeIntercept),
                    LinearRegression.fit(sample, other, includeIntercept),
                )) {
                    assertEquals(Double.NaN, line.slope)
                    assertEquals(if (includeIntercept) Double.NaN else 0.0, line.intercept)
                    assertEquals(Double.NaN, line.correlation)
                    assertEquals(Double.NaN, line.residualStandardDeviation)
                    assertEquals(Double.NaN, line.slopeStandardError)
                    assertEquals(Double.NaN, line.interceptStandardError)
                    assertEquals(Double.NaN, line.statistic)
                    assertEquals(Double.NaN, line.pValue)
                    assertEquals(Double.NaN, line.predict(0.0))
                    assertEquals(nothing, line.slopeInterval())
                }
            }
        }
    }

    @Test
    fun `two points have a line and no errors`() {
        val line = LinearRegression.fit(listOf(1, 5), listOf(-1, 7))

        assertEquals(0, line.degreesOfFreedom)
        assertEquals(2.0, line.slope)
        assertEquals(-3.0, line.intercept)
        assertEquals(1.0, line.correlation)
        assertEquals(Double.NaN, line.residualStandardDeviation)
        assertEquals(Double.NaN, line.pValue)
        assertEquals(nothing, line.slopeInterval())
        assertEquals(nothing, line.interceptInterval())
    }

    @Test
    fun `points on a line have no scatter`() {
        // A slope of a third rounds, which would leave some.
        val line = LinearRegression.fit(listOf(0, 3, 6), listOf(0, 1, 2))
        val falling = LinearRegression.fit(listOf(0, 3, 6), listOf(2, 1, 0))

        assertEquals(1 / 3.0, line.slope)
        assertEquals(0.0, line.intercept)
        assertEquals(1.0, line.rSquared)
        assertEquals(0.0, line.residualStandardDeviation)
        assertEquals(Double.POSITIVE_INFINITY, line.statistic)
        assertEquals(0.0, line.pValue)
        assertEquals(ConfidenceInterval(line.slope, line.slope), line.slopeInterval())
        assertEquals(-1.0, falling.correlation)
        assertEquals(Double.NEGATIVE_INFINITY, falling.statistic)
    }

    @Test
    fun `equal responses have a level line and no correlation`() {
        val line = LinearRegression.fit(listOf(1, 2, 3), List(3) { Double.MAX_VALUE })

        assertEquals(0.0, line.slope)
        assertEquals(Double.MAX_VALUE, line.intercept)
        assertEquals(0.0, line.residualStandardDeviation)
        assertEquals(Double.NaN, line.correlation)
        assertEquals(Double.NaN, line.pValue)
    }

    @Test
    fun `a line through zero can have equal predictors`() {
        val line = LinearRegression.fit(listOf(2, 2, 2), listOf(2, 4, 6), includeIntercept = false)

        assertEquals(2, line.degreesOfFreedom)
        assertEquals(2.0, line.slope)
        assertEquals(0.0, line.intercept)
        assertEquals(nothing, line.interceptInterval())
    }

    @Test
    fun `a small response between very large ones is not lost`() {
        val line = LinearRegression.fit(listOf(-1e200, 0.0, 1e200), listOf(-1e200, 1e-200, 1e200))

        assertEquals(1.0, line.slope)
        assertEquals(1e-200 / 3, line.intercept, 1e-215)
        assertEquals(sqrt(2 / 3.0) * 1e-200, line.residualStandardDeviation, 1e-215)
        assertEquals(sqrt(2.0) / 3 * 1e-200, line.interceptStandardError, 1e-215)
    }

    @Test
    fun `an infinite slope has a limit only if that is infinite too`() {
        val steep = LinearRegression.fit(listOf(0.0, 1e-10, 2e-10), listOf(0.0, 1e300, 1.9e300))

        assertEquals(Double.POSITIVE_INFINITY, steep.slope)
        assertEquals(ConfidenceInterval(Double.NaN, Double.POSITIVE_INFINITY), steep.slopeInterval())
    }

    @Test
    fun `an interval with a very low level loses digits`() {
        val line = LinearRegression.fit(listOf(1, 3, 8), listOf(5, 6, 2))

        for ((level, limit) in listOf(0.0001 to 1e-12, 0.000001 to 1e-10)) {
            // With one degree of freedom, the interval has a simple formula.
            val expected = tan(PI * level / 2) * line.slopeStandardError
            assertEquals(expected, line.slopeInterval(level).upper - line.slope, limit * expected + 1e-16)
        }
    }

    @Test
    fun `invalid arguments are refused`() {
        val x = listOf(3, 2, 1)
        assertFailsWith<IllegalArgumentException> { LinearRegression.fit(x, x.take(2)) }
        assertFailsWith<IllegalArgumentException> { LinearRegression.fit(x.take(1), x.take(1)) }
        assertFailsWith<IllegalArgumentException> { LinearRegression.fit(List(3) { 1 }, x) }
        assertFailsWith<IllegalArgumentException> { LinearRegression.fit(List(3) { 0 }, x, includeIntercept = false) }
        val line = LinearRegression.fit(x, x)
        val missing = LinearRegression.fit(x, listOf(1, 2, null))
        for (level in listOf(0.0, 1.0, -0.5, Double.NaN)) {
            assertFailsWith<IllegalArgumentException> { line.slopeInterval(level) }
            assertFailsWith<IllegalArgumentException> { line.interceptInterval(level) }
            assertFailsWith<IllegalArgumentException> { missing.slopeInterval(level) }
        }
    }
}
