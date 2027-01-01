package com.axiotypic.studydesigner.causal

import com.axiotypic.statistics.AlternativeHypothesis
import com.axiotypic.statistics.PlannedTTest
import com.axiotypic.statistics.TTestDesign
import kotlin.math.sqrt

/** One-sided test in the direction of the predicted coefficient. */
internal class RegressionTestPlan(
    private val regression: Regression,
    private val adjusted: Int,
) {
    private val direction =
        if (regression.coefficient < 0) AlternativeHypothesis.LESS else AlternativeHypothesis.GREATER

    // With m = n - k - 1, a test of one mean has m - 1 = n - k - 2 degrees of freedom.
    // Scale its deviation so that its standard error is spread / sqrt(n - k - 3).
    fun at(people: Int) = regressionAt(people, adjusted, regression.spread, direction, 0.025)

    fun power(people: Int): Double {
        val (test, size) = at(people)
        return test.power(size, regression.coefficient)
    }

    fun findSize(target: Double) = firstSize(adjusted + 4, 100_000, target, ::power)
}

internal fun regressionAt(
    people: Int,
    adjusted: Int,
    spread: Double,
    direction: AlternativeHypothesis,
    level: Double,
): Pair<PlannedTTest, Int> {
    require(people >= adjusted + 4) { "The study needs at least four more people than adjustment variables." }
    val m = people - adjusted - 1
    val deviation = spread * sqrt(m / (m - 2.0))
    return PlannedTTest(TTestDesign.ONE_SAMPLE, deviation, direction, level) to m
}

internal fun firstSize(
    smallest: Int,
    limit: Int,
    target: Double,
    probability: (Int) -> Double,
): Int? {
    var high = smallest
    var low = high - 1
    while (probability(high) < target) {
        if (high == limit) return null
        low = high
        high = minOf(2 * high, limit)
    }
    while (high - low > 1) {
        val middle = (high + low) / 2
        if (probability(middle) >= target) high = middle else low = middle
    }
    return high
}
