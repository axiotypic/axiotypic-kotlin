package com.axiotypic.statistics

import org.apache.commons.statistics.distribution.NormalDistribution

private val standardNormal = NormalDistribution.of(0.0, 1.0)

/**
 * The value below which a standard normal variable falls with the given [probability].
 * Zero and one give negative and positive infinity.
 */
public fun standardNormalQuantile(probability: Double): Double {
    require(probability in 0.0..1.0) { "The probability must be between zero and one." }
    return standardNormal.inverseCumulativeProbability(probability)
}
