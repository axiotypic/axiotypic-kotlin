package com.axiotypic.statistics

import java.math.BigInteger
import kotlin.math.floor

/**
 * A summary of a sample.
 *
 * A statistic that the sample does not have is NaN. If a value is missing, only the [count] is a number.
 *
 * @property count How many values there are, with any that are missing.
 * @property mean The average.
 * @property standardDeviation How far the values spread around the mean. It estimates the spread of the population that
 *   the sample comes from, so it needs two values.
 * @property minimum The smallest value.
 * @property lowerQuartile The value that a quarter of the sample is below.
 * @property median The middle value. One very large value moves it much less than the [mean].
 * @property upperQuartile The value that three quarters of the sample is below.
 * @property maximum The largest value.
 * @property skewness Which side has the longer tail. It is positive if a few values are far above the rest. It needs
 *   three values that are not all equal.
 * @property kurtosis How far the tails reach, compared with a normal distribution, which has zero. It needs four values
 *   that are not all equal.
 */
@ConsistentCopyVisibility
public data class DescriptiveStatistics internal constructor(
    val count: Int,
    val mean: Double,
    val standardDeviation: Double,
    val minimum: Double,
    val lowerQuartile: Double,
    val median: Double,
    val upperQuartile: Double,
    val maximum: Double,
    val skewness: Double,
    val kurtosis: Double,
)

/**
 * Summarizes a sample. A value is missing if it is `null` or NaN.
 *
 * To leave out missing values, call `filterNotNull().filterNot { it.toDouble().isNaN() }` first.
 *
 * @throws IllegalArgumentException if the sample is empty.
 */
public fun Collection<Number?>.describe(): DescriptiveStatistics {
    val sorted = toSortedSample()
    val moments = if (sorted.allFinite()) Moments(sorted) else null
    return DescriptiveStatistics(
        count = sorted.size,
        // Adding only the infinities and NaNs avoids overflow in the finite part of the sum.
        mean = moments?.mean ?: sorted.sumOf { if (it.isFinite()) 0.0 else it },
        standardDeviation = moments?.standardDeviation ?: Double.NaN,
        minimum = quantile(sorted, 0.0),
        lowerQuartile = quantile(sorted, 0.25),
        median = quantile(sorted, 0.5),
        upperQuartile = quantile(sorted, 0.75),
        maximum = quantile(sorted, 1.0),
        skewness = moments?.skewness ?: Double.NaN,
        kurtosis = moments?.kurtosis ?: Double.NaN,
    )
}

/**
 * Gets the value that a share of a sample is below. For example, 0.9 gives the 90th percentile.
 *
 * Between two values it interpolates in a straight line. The result is NaN if a value is missing, which means `null` or
 * NaN.
 *
 * @param probability The share, from 0 for the smallest value to 1 for the largest.
 * @throws IllegalArgumentException if the sample is empty or the probability is not from 0 to 1.
 */
public fun Collection<Number?>.quantile(probability: Double): Double {
    require(probability in 0.0..1.0) { "The probability must be from 0 to 1." }
    return quantile(toSortedSample(), probability)
}

private fun Collection<Number?>.toSortedSample(): DoubleArray {
    require(isNotEmpty()) { "The sample has no values." }
    // This puts NaN last.
    return toSample().apply { sort() }
}

private fun quantile(
    sorted: DoubleArray,
    probability: Double,
): Double {
    if (sorted.last().isNaN()) return Double.NaN
    val position = probability * sorted.lastIndex
    val index = floor(position).toInt()
    val fraction = position - index
    val lower = sorted[index]
    if (fraction == 0.0 || lower == sorted[index + 1]) return lower
    val upper = sorted[index + 1]
    // Next to an infinite value, the result is infinite too. Between two of them there is none.
    if (lower.isInfinite() || upper.isInfinite()) return lower + upper
    return sumOfProducts(doubleArrayOf(lower, upper, lower), doubleArrayOf(1.0, fraction, -fraction))
}

/** The mean of a sample of finite numbers, and the statistics of the distances from it. */
private class Moments(
    values: DoubleArray,
) {
    val mean: Double
    val standardDeviation: Double
    val skewness: Double
    val kurtosis: Double

    init {
        val sample = ExactSample(values)
        val n = values.size.toBigInteger()
        val one = BigInteger.ONE
        val two = one + one
        val three = two + one
        val sums = Array(4) { BigInteger.ZERO }
        for (count in sample.counts) {
            val square = count * count
            sums[0] += count
            sums[1] += square
            sums[2] += square * count
            sums[3] += square * square
        }
        val (sum, squares, cubes, fourths) = sums

        // The sum of a power of the distances from the mean, times n to the power of one less.
        val second = n * squares - sum.pow(2)
        val third = n.pow(2) * cubes - three * n * sum * squares + two * sum.pow(3)
        val fourth =
            n.pow(3) * fourths - two.pow(2) * n.pow(2) * sum * cubes + two * three * n * sum.pow(2) * squares -
                three * sum.pow(4)
        // What is left of the fourth power beyond that of a normal distribution.
        val excess = fourth - three * second.pow(2)
        val varies = second.signum() != 0

        mean = divide(sum, n, -sample.places)
        standardDeviation =
            if (values.size < 2) Double.NaN else divide(second, n * (n - one), -sample.places, squareRoot = true)
        skewness =
            if (values.size < 3 || !varies) {
                Double.NaN
            } else {
                val square = third * third.abs() * n * (n - one)
                divide(square, second.pow(3) * (n - two).pow(2), squareRoot = true)
            }
        kurtosis =
            if (values.size < 4 || !varies) {
                Double.NaN
            } else {
                val corrected = ((n + one) * excess + two * three * second.pow(2)) * (n - one)
                divide(corrected, second.pow(2) * (n - two) * (n - three))
            }
    }
}
