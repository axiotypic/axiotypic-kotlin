package com.axiotypic.statistics

import org.apache.commons.statistics.distribution.NormalDistribution
import org.apache.commons.statistics.distribution.TDistribution
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sign
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * A range of values that are compatible with the data.
 *
 * A level of 0.95 means the method aims to cover the true value in 95% of repeated samples under its assumptions.
 * The actual share can differ for approximate methods such as [wilsonInterval].
 */
public data class ConfidenceInterval(
    val lower: Double,
    val upper: Double,
)

/**
 * Gets the Wilson interval for a rate, such as the share of answers that are correct.
 *
 * It stays between 0 and 1, and is useful for a small number of trials or a rate near 0 or 1. The trials must be
 * independent and have the same chance of success.
 *
 * @throws IllegalArgumentException if there are no trials, the successes are not from 0 to that number, or the level is
 *   not between 0 and 1.
 */
public fun wilsonInterval(
    successes: Int,
    trials: Int,
    level: Double = 0.95,
): ConfidenceInterval {
    require(trials > 0) { "There must be at least one trial." }
    require(successes in 0..trials) { "The successes must be from 0 to the number of trials." }
    val z = NormalDistribution.of(0.0, 1.0).inverseSurvivalProbability(tailOf(level))
    val square = z * z
    val rate = successes.toDouble() / trials
    val center = successes + square / 2
    val spread = z * sqrt(rate * (trials - successes) + square / 4)
    return ConfidenceInterval(
        // The difference of the center and the spread would lose digits.
        lower = if (successes == 0) 0.0 else rate * (successes / (center + spread)),
        upper = if (successes == trials) 1.0 else (center + spread) / (trials + square),
    )
}

/** Student's t distribution. */
internal class StudentT(
    private val degreesOfFreedom: Int,
) {
    private val distribution = TDistribution.of(degreesOfFreedom.toDouble())

    /** Gets the probability of a value at least this far from zero, on either side. */
    fun twoSidedProbability(statistic: Double): Double {
        val distance = abs(statistic)
        // With one degree of freedom, Commons has fewer correct digits.
        return if (degreesOfFreedom == 1) {
            2 * atan2(1.0, distance) / PI
        } else {
            2 * distribution.survivalProbability(distance)
        }
    }

    /** Gets the interval around an estimate that has a standard error. */
    fun interval(
        estimate: Double,
        standardError: Double,
        level: Double,
    ): ConfidenceInterval {
        val tail = tailOf(level)
        if (estimate.isNaN() || standardError.isNaN()) return ConfidenceInterval(Double.NaN, Double.NaN)
        val errors = if (degreesOfFreedom == 1) 1 / tan(PI * tail) else distribution.inverseSurvivalProbability(tail)
        return ConfidenceInterval(
            limit(estimate, -errors, standardError),
            limit(estimate, errors, standardError),
        )
    }
}

private fun limit(
    estimate: Double,
    errors: Double,
    standardError: Double,
): Double {
    if (errors == 0.0 || standardError == 0.0) return estimate
    if (estimate.isInfinite()) {
        // Nothing here tells how far the estimate is beyond the largest number. A limit nearer to zero could be below it.
        val nearest = Double.MAX_VALUE + estimate.sign * errors * standardError
        return if (nearest >= Double.MAX_VALUE) estimate else Double.NaN
    }
    return sumOfProducts(doubleArrayOf(errors, estimate), doubleArrayOf(standardError, 1.0))
}

/** Gets the probability above an interval, which is the same as the one below it. */
private fun tailOf(level: Double): Double {
    require(level > 0 && level < 1) { "The level must be between 0 and 1." }
    return (1 - level) / 2
}
