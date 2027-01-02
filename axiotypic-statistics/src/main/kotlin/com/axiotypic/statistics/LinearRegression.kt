package com.axiotypic.statistics

import java.math.BigInteger

/**
 * The straight line that is closest to a set of points, by least squares.
 *
 * The errors, the test and the intervals assume that the points are independent, and that they scatter around the line
 * in the same normal distribution everywhere. Running totals do not: each one contains the earlier ones, so the intervals
 * are far too narrow. [GrowthRate] is for those. A line also does not show that one thing causes the other.
 *
 * An undefined estimate is NaN. A missing or infinite value makes every estimate NaN. A fixed intercept stays zero.
 *
 * @property slope How much the line rises when the predictor increases by one.
 * @property intercept The height of the line where the predictor is zero.
 * @property hasIntercept Whether the intercept was estimated. If not, the line goes through zero.
 * @property correlation Pearson's correlation for a fitted intercept, or the correlation around zero for a fixed
 *   intercept. It is NaN if all responses are equal in the first case, or all are zero in the second.
 * @property residualStandardDeviation How far the points scatter around the line, in the unit of the response.
 * @property slopeStandardError How much the slope would vary between samples.
 * @property interceptStandardError How much the intercept would vary between samples. It is NaN for a line through zero.
 * @property degreesOfFreedom The number of points less the number of coefficients. With zero, the line goes through every
 *   point, so there are no errors, test or intervals.
 * @property statistic Student's t for a slope of zero.
 * @property pValue The chance of a t statistic at least this far from zero in either direction if the true slope is zero.
 */
@ConsistentCopyVisibility
public data class LinearRegression internal constructor(
    val slope: Double,
    val intercept: Double,
    val hasIntercept: Boolean,
    val correlation: Double,
    val residualStandardDeviation: Double,
    val slopeStandardError: Double,
    val interceptStandardError: Double,
    val degreesOfFreedom: Int,
    val statistic: Double,
    val pValue: Double,
) {
    /** The share of the variation in the responses that the line explains. For a line through zero, it is around zero. */
    val rSquared: Double get() = correlation * correlation

    /** Gets the height of the line. Outside the range of the points, nothing shows that it is still straight. */
    public fun predict(x: Double): Double = sumOfProducts(doubleArrayOf(slope, intercept), doubleArrayOf(x, 1.0))

    /**
     * Gets the confidence interval of the slope.
     *
     * @throws IllegalArgumentException if the level is not between 0 and 1.
     */
    public fun slopeInterval(level: Double = 0.95): ConfidenceInterval = interval(slope, slopeStandardError, level)

    /**
     * Gets the confidence interval of the intercept.
     *
     * @throws IllegalArgumentException if the level is not between 0 and 1.
     */
    public fun interceptInterval(level: Double = 0.95): ConfidenceInterval =
        interval(intercept, interceptStandardError, level)

    private fun interval(
        estimate: Double,
        standardError: Double,
        level: Double,
    ): ConfidenceInterval {
        // Without degrees of freedom the standard error is NaN, and so is the interval, whatever the distribution is.
        val distribution = StudentT(degreesOfFreedom.coerceAtLeast(1))
        return distribution.interval(estimate, standardError, level)
    }

    public companion object {
        /**
         * Fits a line to points. A value is missing if it is `null` or NaN.
         *
         * @param x The predictor of each point, such as the time.
         * @param y The response of each point.
         * @param includeIntercept Pass `false` for a line through zero, if the response must be zero where the predictor is.
         * @throws IllegalArgumentException if the lists have different lengths or fewer than two values, or if every
         *   predictor is the same (for a line through zero: is zero).
         */
        public fun fit(
            x: List<Number?>,
            y: List<Number?>,
            includeIntercept: Boolean = true,
        ): LinearRegression {
            require(x.size == y.size) { "The predictors and the responses have different lengths." }
            require(x.size >= 2) { "A line needs at least two points." }
            val predictors = x.toSample()
            val responses = y.toSample()
            val degreesOfFreedom = x.size - if (includeIntercept) 2 else 1
            return if (predictors.allFinite() && responses.allFinite()) {
                fit(ExactSample(predictors), ExactSample(responses), degreesOfFreedom, includeIntercept)
            } else {
                LinearRegression(
                    slope = Double.NaN,
                    intercept = if (includeIntercept) Double.NaN else 0.0,
                    hasIntercept = includeIntercept,
                    correlation = Double.NaN,
                    residualStandardDeviation = Double.NaN,
                    slopeStandardError = Double.NaN,
                    interceptStandardError = Double.NaN,
                    degreesOfFreedom = degreesOfFreedom,
                    statistic = Double.NaN,
                    pValue = Double.NaN,
                )
            }
        }

        private fun fit(
            x: ExactSample,
            y: ExactSample,
            degreesOfFreedom: Int,
            includeIntercept: Boolean,
        ): LinearRegression {
            // These are n times the sums of the products of the distances from the means. For a line through zero they are
            // the sums of the products of the values, which the same formulas give if n is one and the sums are zero.
            val n = if (includeIntercept) x.counts.size.toBigInteger() else BigInteger.ONE
            val sumX = if (includeIntercept) x.counts.sumOf { it } else BigInteger.ZERO
            val sumY = if (includeIntercept) y.counts.sumOf { it } else BigInteger.ZERO
            val sumXX = x.counts.sumOf { it * it }
            val xx = n * sumXX - sumX * sumX
            val yy = n * y.counts.sumOf { it * it } - sumY * sumY
            val xy = n * x.counts.indices.sumOf { x.counts[it] * y.counts[it] } - sumX * sumY
            require(xx.signum() != 0) {
                if (includeIntercept) "Every predictor is the same." else "Every predictor is zero."
            }

            // This is zero only if every point is on the line.
            val scatter = xx * yy - xy * xy
            val degrees = degreesOfFreedom.toBigInteger()
            val statistic =
                when {
                    degreesOfFreedom == 0 || yy.signum() == 0 -> Double.NaN
                    scatter.signum() == 0 -> xy.signum() * Double.POSITIVE_INFINITY
                    else -> divide(degrees * xy * xy.abs(), scatter, squareRoot = true)
                }

            fun error(
                numerator: BigInteger,
                denominator: BigInteger,
                exponent: Int,
            ) = if (degreesOfFreedom == 0) {
                Double.NaN
            } else {
                divide(numerator, denominator * degrees, exponent, squareRoot = true)
            }

            return LinearRegression(
                slope = divide(xy, xx, x.places - y.places),
                intercept = divide(sumY * xx - sumX * xy, n * xx, -y.places),
                hasIntercept = includeIntercept,
                correlation =
                    if (yy.signum() == 0) Double.NaN else divide(xy * xy.abs(), xx * yy, squareRoot = true),
                residualStandardDeviation = error(scatter, n * xx, -y.places),
                slopeStandardError = error(scatter, xx * xx, x.places - y.places),
                interceptStandardError =
                    if (includeIntercept) error(scatter * sumXX, n * xx * xx, -y.places) else Double.NaN,
                degreesOfFreedom = degreesOfFreedom,
                statistic = statistic,
                pValue =
                    if (statistic.isNaN()) {
                        Double.NaN
                    } else {
                        StudentT(
                            degreesOfFreedom,
                        ).twoSidedProbability(statistic)
                    },
            )
        }
    }
}
