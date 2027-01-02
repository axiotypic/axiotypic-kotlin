package com.axiotypic.studydesigner.causal

import com.axiotypic.studydesigner.RegressionTest
import kotlin.math.abs

/** One-sided test in the direction of the predicted coefficient. */
internal class RegressionTestPlan(
    private val regression: Regression,
    private val adjusted: Int,
) {
    fun at(people: Int) = RegressionTest(people, adjusted, regression.spread, false, 0.025)

    fun power(people: Int) = at(people).power(abs(regression.coefficient))

    fun findSize(target: Double) = firstSize(adjusted + 4, 100_000, target, ::power)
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
