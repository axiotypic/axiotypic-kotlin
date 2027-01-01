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
    fun at(people: Int): Pair<PlannedTTest, Int> {
        require(people >= adjusted + 4) { "The study needs at least four more people than adjustment variables." }
        val m = people - adjusted - 1
        val deviation = regression.spread * sqrt(m / (m - 2.0))
        return PlannedTTest(TTestDesign.ONE_SAMPLE, deviation, direction, 0.025) to m
    }

    fun power(people: Int): Double {
        val (test, size) = at(people)
        return test.power(size, regression.coefficient)
    }

    /** First whole size with the requested power. The graph page stops at 100,000 people. */
    fun findSize(target: Double): Int? {
        var high = adjusted + 4
        var low = high - 1
        while (power(high) < target) {
            if (high == 100_000) return null
            low = high
            high = minOf(2 * high, 100_000)
        }
        while (high - low > 1) {
            val middle = (high + low) / 2
            if (power(middle) >= target) high = middle else low = middle
        }
        return high
    }
}
