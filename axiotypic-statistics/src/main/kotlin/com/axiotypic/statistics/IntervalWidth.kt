package com.axiotypic.statistics

import org.apache.commons.statistics.distribution.FDistribution

/**
 * Two-sided interval for a regression slope with normally distributed errors and predictors.
 * [spread] is the ratio of the residual SD of the outcome to that of the predictor.
 * [adjusted] counts the other predictors. The confidence level is 1 minus [level].
 */
public class PlannedRegressionInterval(
    private val spread: Double,
    private val adjusted: Int,
    private val level: Double = 0.05,
) {
    init {
        require(spread.isFinite() && spread > 0) { "The spread must be positive and finite." }
        require(adjusted in 0..Int.MAX_VALUE - 4) { "Invalid number of other predictors." }
        require(level >= 1e-12 && level < 0.5) { "The level must be at least 1e-12 and below 0.5." }
    }

    /** Chance of a confidence interval at most [width] wide with [size] observations. */
    public fun probabilityOfWidth(
        size: Int,
        width: Double,
    ): Double {
        require(size >= adjusted + 4) { "At least four observations beyond the other predictors are required." }
        require(width.isFinite() && width > 0) { "The width must be positive and finite." }
        return bound(size, size, width)
    }

    /** First sample size giving at least [target] probability of an interval at most [width] wide. */
    public fun findSizeForWidth(
        target: Double,
        width: Double,
        largestSize: Int = 1_000_000,
    ): PlannedSize = searchWidth(adjusted + 4, largestSize, target, width, ::bound)

    private fun bound(
        first: Int,
        last: Int,
        width: Double,
    ): Double {
        // Independent residual sums of squares for outcome and predictor have df and df + 1
        // degrees of freedom. The ratio of the two mean squares has an F distribution.
        val df = last - adjusted - 2.0
        val numerator = first - adjusted - 2.0
        val critical = NoncentralStudentT(df, 0.0).upperQuantile(level / 2)
        val ratio = width / spread / (2 * critical)
        val limit = df / numerator * (df + 1) * ratio * ratio
        if (limit.isInfinite()) return 1.0
        return FDistribution.of(numerator, df + 1).cumulativeProbability(limit)
    }
}

// Width probabilities can dip at small sizes. Search left first and skip a range only if
// an upper bound rules it out. Adding independent squares increases a chi-squared sum.
// Use the smallest numerator sum (first size) and the most generous cutoff (last size,
// with more degrees of freedom, a smaller t cutoff and more predictor variation).
// At a single size this bound is the actual probability.
internal fun searchWidth(
    minimum: Int,
    largest: Int,
    target: Double,
    width: Double,
    bound: (Int, Int, Double) -> Double,
): PlannedSize {
    require(largest >= minimum) { "The size limit is below the smallest study." }
    require(target > 0 && target < 1) { "The target must be between zero and one." }
    require(width.isFinite() && width > 0) { "The width must be positive and finite." }

    fun search(
        first: Int,
        last: Int,
    ): PlannedSize? {
        val upper = bound(first, last, width)
        if (upper < target) return null
        if (first == last) return PlannedSize(PlannedSizeStatus.FOUND, first, upper, 1.0, largest)
        val middle = first + (last - first) / 2
        return search(first, middle) ?: search(middle + 1, last)
    }

    return search(minimum, largest)
        ?: PlannedSize(PlannedSizeStatus.LARGEST_SIZE_TOO_SMALL, null, bound(largest, largest, width), 1.0, largest)
}
