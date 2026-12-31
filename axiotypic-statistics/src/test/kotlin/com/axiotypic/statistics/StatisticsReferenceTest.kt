package com.axiotypic.statistics

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import kotlin.math.abs
import kotlin.math.max
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Compares the statistics with the values from NumPy, SciPy and NIST that axiotypic-dotnet compares its own with.
 *
 * The limits are the ones of the tests in axiotypic-dotnet. They were set before the first comparison. NIST's values have
 * their own number of digits to require.
 */
class StatisticsReferenceTest {
    @TestFactory
    fun descriptions() =
        test(readReference("statistics.json").objects("samples")) { sample ->
            val values = sample.numbers("values")
            val actual = values.describe()

            assertEquals(values.size, actual.count)
            assertEquals(values.min(), actual.minimum)
            assertEquals(values.max(), actual.maximum)
            for ((name, value) in listOf(
                "mean" to actual.mean,
                "standardDeviation" to actual.standardDeviation,
                "median" to actual.median,
            )) {
                assertRelative(sample.number(name), value, name)
            }
            assertClose(sample.number("skewness"), actual.skewness, "skewness")
            assertClose(sample.number("kurtosis"), actual.kurtosis, "kurtosis")
        }

    @TestFactory
    fun quantiles(): List<DynamicTest> {
        val reference = readReference("statistics.json")
        val probabilities = reference.numbers("probabilities")
        return test(reference.objects("samples")) { sample ->
            val values = sample.numbers("values")
            val expected = sample.getValue("quantiles").jsonObject.numbers("linear")
            for ((probability, quantile) in probabilities.zip(expected)) {
                assertRelative(quantile, values.quantile(probability), "quantile $probability")
            }
            val description = values.describe()
            assertEquals(values.quantile(0.25), description.lowerQuartile)
            assertEquals(values.quantile(0.75), description.upperQuartile)
        }
    }

    @TestFactory
    fun `certified descriptions of NIST`() =
        test(readReference("nist_univariate.json").objects("cases")) { sample ->
            val actual = sample.numbers("y").describe()
            for ((name, value) in listOf("mean" to actual.mean, "standardDeviation" to actual.standardDeviation)) {
                val reference = sample.getValue(name).jsonObject
                val certified = reference.number("certified")
                val limit = Math.pow(10.0, -reference.number("digits"))
                assertEquals(certified, value, limit * abs(certified), name)
            }
        }

    @TestFactory
    fun regressions() =
        test(readReference("regression_normality.json").objects("regression")) { reference ->
            val line = LinearRegression.fit(reference.numbers("x"), reference.numbers("y"))

            assertCoefficients(reference, line)
            assertEquals(reference.numbers("x").size - 2, line.degreesOfFreedom)
            assertClose(reference.number("correlation"), line.correlation, "correlation")
            assertClose(reference.number("statistic"), line.statistic, "statistic")
            val probability = reference.getValue("pValues").jsonObject.number("TwoSided")
            assertEquals(probability, line.pValue, 2e-11 * probability, "p-value")
            for (interval in reference.objects("intervals")) {
                val level = interval.number("level")
                assertInterval(interval.numbers("slope"), line.slopeInterval(level), "slope at $level")
                assertInterval(interval.numbers("intercept"), line.interceptInterval(level), "intercept at $level")
            }
        }

    @TestFactory
    fun `certified regressions of NIST`() =
        test(readReference("nist.json").objects("regression")) { reference ->
            val hasIntercept = "intercept" in reference
            val x = reference.numbers("x")
            val y = reference.numbers("y")
            val line = LinearRegression.fit(x, y, includeIntercept = hasIntercept)

            assertEquals(hasIntercept, line.hasIntercept)
            assertCoefficients(reference, line)
            assertEquals(reference.number("df"), line.degreesOfFreedom.toDouble())
            assertClose(reference.number("rSquared"), line.rSquared, "R squared")
            assertClose(reference.number("residualStandardDeviation"), line.residualStandardDeviation, "scatter")
            assertClose(reference.number("fStatistic"), line.statistic * line.statistic, "F")
            val errors = x.zip(y) { predictor, response -> response - line.predict(predictor) }
            assertClose(reference.number("residualSumOfSquares"), errors.sumOf { it * it }, "sum of squares")
        }

    private fun assertCoefficients(
        reference: JsonObject,
        line: LinearRegression,
    ) {
        assertClose(reference.number("slope"), line.slope, "slope")
        assertClose(reference.number("slopeStandardError"), line.slopeStandardError, "error of the slope")
        if (line.hasIntercept) {
            assertClose(reference.number("intercept"), line.intercept, "intercept")
            assertClose(
                reference.number("interceptStandardError"),
                line.interceptStandardError,
                "error of the intercept",
            )
        } else {
            assertEquals(0.0, line.intercept)
            assertTrue(line.interceptStandardError.isNaN())
            assertEquals(ConfidenceInterval(Double.NaN, Double.NaN), line.interceptInterval())
        }
    }

    private fun assertInterval(
        expected: List<Double>,
        actual: ConfidenceInterval,
        name: String,
    ) {
        assertClose(expected[0], actual.lower, "lower limit of the $name")
        assertClose(expected[1], actual.upper, "upper limit of the $name")
    }

    private fun test(
        references: List<JsonObject>,
        compare: (JsonObject) -> Unit,
    ): List<DynamicTest> = references.map { dynamicTest(it.name) { compare(it) } }
}

/** Compares two numbers of a known size. */
private fun assertRelative(
    expected: Double,
    actual: Double,
    name: String,
) = assertEquals(expected, actual, TOLERANCE * abs(expected), name)

/** Compares two numbers that can be close to zero because larger ones cancel. */
private fun assertClose(
    expected: Double,
    actual: Double,
    name: String,
) = assertEquals(expected, actual, TOLERANCE * max(1.0, abs(expected)), name)

private const val TOLERANCE = 1e-12
