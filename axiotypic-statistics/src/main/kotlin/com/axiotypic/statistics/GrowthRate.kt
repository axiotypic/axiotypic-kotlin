package com.axiotypic.statistics

import kotlin.math.max

/**
 * How fast a running total grows, such as the number of words that a child knows, from the gains between visits.
 *
 * A gain is a total less the one before it. The first total is a starting point and not a gain, because it holds
 * everything that came before the first visit. Leave it out.
 *
 * Do not fit a line through the totals instead. Each total contains all the earlier ones, so the points are not
 * independent. The interval for the slope is then far too narrow, and more visits make it worse.
 *
 * The method assumes that the gains are independent, that the true rate stays the same, and that the variance of a gain
 * is a fixed multiple of its mean. It is a Poisson regression with only an intercept, the log of time as an offset and an
 * estimated dispersion, which is never less than 1.
 *
 * @property rate The average gain in one unit of time. It does not show whether the growth speeds up or slows down.
 * @property standardError How much the rate would vary between samples. It is NaN if every gain is zero.
 * @property dispersion The variance of a gain divided by its mean. At 1, the gains vary as much as Poisson counts do, or
 *   less. A few gains can look steadier than they are by chance, so it is never less than 1. It is NaN if every gain is
 *   zero.
 * @property degreesOfFreedom The number of gains less one.
 */
@ConsistentCopyVisibility
public data class GrowthRate internal constructor(
    val rate: Double,
    val standardError: Double,
    val dispersion: Double,
    val degreesOfFreedom: Int,
) {
    /**
     * Gets the confidence interval of the rate.
     *
     * It is approximate. If the gains add up to only a few, it misses the true rate too often, and is then mostly too low.
     *
     * A total that never falls cannot have a negative rate, so a lower limit below zero becomes zero. Both limits are NaN
     * if every gain is zero, because nothing then shows how much a gain varies.
     *
     * @throws IllegalArgumentException if the level is not between 0 and 1.
     */
    public fun interval(level: Double = 0.95): ConfidenceInterval {
        val (lower, upper) = StudentT(degreesOfFreedom).interval(rate, standardError, level)
        return ConfidenceInterval(max(0.0, lower), upper)
    }

    public companion object {
        /**
         * Estimates the average gain in one unit of time.
         *
         * @param gains The gain in each period. If a total can fall, this method does not suit it.
         * @param times The length of each period, in any unit. The periods must not overlap.
         * @throws IllegalArgumentException if the lists have different lengths or fewer than two values, a gain is
         *   negative, or a time is not positive and finite.
         */
        public fun estimate(
            gains: List<Int>,
            times: List<Number>,
        ): GrowthRate {
            require(gains.size == times.size) { "The gains and the times have different lengths." }
            require(gains.size >= 2) { "A growth rate needs at least two gains." }
            require(gains.all { it >= 0 }) { "A gain is negative." }
            val sample = times.toSample()
            require(sample.all { it > 0 && it.isFinite() }) { "Each time must be positive and finite." }

            val periods = ExactSample(sample)
            val time = periods.counts.sumOf { it }
            val gain = gains.sumOf { it.toLong() }.toBigInteger()
            val rate = divide(gain, time, periods.places)
            val degreesOfFreedom = gains.size - 1
            if (gain.signum() == 0) return GrowthRate(rate, Double.NaN, Double.NaN, degreesOfFreedom)

            // The dispersion is the sum of (gain - expected)^2 / expected, divided by the degrees of freedom. This is that
            // sum times the total gain and the total time, which leaves only the length of each period to divide by. The
            // extra bits keep at least 64 of each result.
            val extraBits = periods.counts.maxOf { it.bitLength() } + 64
            val observed = gains.iterator()
            val spread =
                periods.counts.sumOf { period ->
                    val distance = observed.next().toBigInteger() * time - gain * period
                    (distance * distance).shiftLeft(extraBits) / period
                }
            // The spread that has a dispersion of 1.
            val degrees = degreesOfFreedom.toBigInteger().shiftLeft(extraBits)
            val chance = degrees * gain * time
            val scatter = spread.max(chance)
            return GrowthRate(
                rate = rate,
                // The root of dispersion * rate / time.
                standardError = divide(scatter, degrees * time.pow(3), periods.places, squareRoot = true),
                dispersion = divide(scatter, chance),
                degreesOfFreedom = degreesOfFreedom,
            )
        }
    }
}
