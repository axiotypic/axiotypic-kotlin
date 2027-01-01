package com.axiotypic.statistics

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive
import org.apache.commons.statistics.distribution.BetaDistribution
import org.apache.commons.statistics.distribution.ChiSquaredDistribution
import org.apache.commons.statistics.distribution.ContinuousDistribution
import org.apache.commons.statistics.distribution.ExponentialDistribution
import org.apache.commons.statistics.distribution.FDistribution
import org.apache.commons.statistics.distribution.GammaDistribution
import org.apache.commons.statistics.distribution.NormalDistribution
import org.apache.commons.statistics.distribution.TDistribution
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Compares Apache Commons Statistics with values that were calculated to at least 50 digits, which axiotypic-dotnet
 * compares its own distributions with too.
 *
 * The relative error can be 1e-12, which was decided before the first comparison. [Case.tolerance], [Case.slack],
 * [isOutOfRange] and [isSquareTooLarge] hold the exceptions of version 1.3. If an update fails here, it has lost
 * accuracy: do not raise a limit to accept it.
 */
class DistributionReferenceTest {
    private val cases =
        readReference("distributions.json").objects("distributions").map { Case(it) }

    @Test
    fun `the standard normal quantile includes the two endpoints`() {
        assertEquals(Double.NEGATIVE_INFINITY, standardNormalQuantile(0.0))
        assertEquals(Double.POSITIVE_INFINITY, standardNormalQuantile(1.0))
        for (value in listOf(-0.1, 1.1, Double.NaN)) {
            assertFailsWith<IllegalArgumentException> { standardNormalQuantile(value) }
        }
    }

    @Test
    fun `only the distributions that Commons does not have are left out`() {
        val leftOut = cases.filter { it.distribution == null }.map { it.family }
        assertEquals(setOf("MovedStudentT", "HalfStudentT", "HalfNormal"), leftOut.toSet())
    }

    @TestFactory
    fun tails() =
        compare { case, distribution ->
            for (point in case.values("points")) {
                val x = point.number("argument")
                if (case.isStudentT && isSquareTooLarge(x)) continue
                val limit = case.tolerance + case.rounding(point)
                for ((name, actual) in listOf(
                    "lower" to distribution.cumulativeProbability(x),
                    "upper" to distribution.survivalProbability(x),
                )) {
                    val expected = point.number(name)
                    check("$name tail at $x", expected, actual, limit * expected + case.slack(expected))
                }
            }
        }

    @TestFactory
    fun densities() =
        compare { case, distribution ->
            for (point in case.values("points")) {
                val x = point.number("argument")
                if (case.isStudentT && isSquareTooLarge(x)) continue
                val expected = point.number("density")
                val limit = case.tolerance + case.rounding(point)
                check("density at $x", expected, distribution.density(x), limit * expected)
            }
        }

    @TestFactory
    fun logDensities() =
        compare { case, distribution ->
            for (point in case.values("points") + case.values("logDensities")) {
                val x = point.number("argument")
                if (isOutOfRange(x)) continue
                val expected = point.number("logDensity")
                check("log density at $x", expected, distribution.logDensity(x), case.tolerance * (1 + abs(expected)))
            }
        }

    @TestFactory
    fun quantiles() =
        compare { case, distribution ->
            for (point in case.values("quantiles")) {
                val probability = point.number("probability")
                val expected = point.number("value")
                if (case.isStudentT && isSquareTooLarge(expected)) continue
                val isUpper = point.getValue("upper").jsonPrimitive.boolean
                val actual =
                    if (isUpper) {
                        distribution.inverseSurvivalProbability(probability)
                    } else if (case.family == "Normal") {
                        standardNormalQuantile(probability)
                    } else {
                        distribution.inverseCumulativeProbability(probability)
                    }
                // An error in the probability moves the quantile by the inverse of the slope.
                val limit = case.tolerance / min(1.0, point.number("slope"))
                val tail = if (isUpper) "upper" else "lower"
                check(
                    "$tail quantile of $probability",
                    expected,
                    actual,
                    limit * abs(expected) + case.slack(probability),
                )
            }
        }

    /** Makes a test of each distribution, which reports every value that is out of its limit and not only the first. */
    private fun compare(test: Comparison.(Case, ContinuousDistribution) -> Unit): List<DynamicTest> =
        cases.mapNotNull { case ->
            case.distribution?.let { distribution ->
                dynamicTest(case.name) {
                    val comparison = Comparison()
                    comparison.test(case, distribution)
                    assertEquals("", comparison.failures.joinToString("\n"))
                }
            }
        }

    /** The log density of an argument this large or small is infinite in Commons, or has few correct digits. */
    private fun isOutOfRange(x: Double) = abs(x) >= 1e150 || abs(x) < 1e-300

    /** Commons squares the argument of Student's t. */
    private fun isSquareTooLarge(x: Double) = abs(x) > sqrt(Double.MAX_VALUE)
}

private class Comparison {
    val failures = mutableListOf<String>()

    fun check(
        what: String,
        expected: Double,
        actual: Double,
        limit: Double,
    ) {
        // The smallest numbers have too few digits for a relative limit.
        val isClose = actual == expected || abs(actual - expected) <= limit + 2 * Double.MIN_VALUE
        if (!isClose) failures += "$what: expected $expected, got $actual, limit $limit"
    }
}

private class Case(
    private val json: JsonObject,
) {
    val name = json.getValue("name").jsonPrimitive.content
    val family = name.substringBefore(' ')
    val isStudentT = family == "StudentT"
    private val parameters = name.split(' ').drop(1).map { it.toDouble() }
    private val hasRate = family == "Gamma" || family == "Exponential"

    val distribution: ContinuousDistribution? =
        when (family) {
            "Normal" -> NormalDistribution.of(0.0, 1.0)
            "StudentT" -> TDistribution.of(parameters[0])
            "ChiSquared" -> ChiSquaredDistribution.of(parameters[0])
            "F" -> FDistribution.of(parameters[0], parameters[1])
            "Gamma" -> GammaDistribution.of(parameters[0], 1 / parameters[1])
            "Beta" -> BetaDistribution.of(parameters[0], parameters[1])
            "Exponential" -> ExponentialDistribution.of(1 / parameters[0])
            else -> null
        }

    /** The relative error to allow. Two more digits can be wrong if a parameter is 100,000 or more. */
    val tolerance = if ((if (hasRate) parameters.dropLast(1) else parameters).any { it >= 1e5 }) 1e-10 else 1e-12

    /** The absolute error to allow for these three, where a probability is near a half or one. */
    fun slack(probability: Double) =
        if (probability > 0.49 && name in setOf("StudentT 1", "F 1 1", "Beta 0.5 0.5")) 1e-9 else 0.0

    /** How far the rounding of the argument moves a tail. Commons takes a scale, so a rate is rounded too. */
    fun rounding(point: JsonObject): Double {
        val tail = min(point.number("lower"), point.number("upper"))
        val steps = if (hasRate) 4 else 2
        return steps * UNIT * abs(point.number("argument")) * point.number("density") / tail
    }

    fun values(name: String) = json.objects(name)
}

/** Half the gap between 1 and the next number. */
private const val UNIT = 1.1102230246251565e-16
