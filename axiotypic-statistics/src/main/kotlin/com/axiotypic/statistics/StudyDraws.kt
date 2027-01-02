package com.axiotypic.statistics

// In .NET's philox4x64-10-v1 layout, the upper 64 bits hold the operation and run number.
// A study uses its size for the run. A new fit uses run zero. Neither uses a worker number.
private const val STUDY = 516uL
private const val FIT = 1uL

/**
 * The scores of one simulated study and the values needed to evaluate its analysis.
 * Give the analysis the scores and [analysisSeed]. Keep [trueGain] for checking the result afterwards.
 * Each call creates new arrays and starts the same stream for a given seed, size and replicate.
 *
 * @property changed Changes within pairs, differences from a fixed value, or scores in the changed group.
 * @property usual Scores in the usual group, or null for a one-group study.
 */
public class StudyDraws private constructor(
    public val analysisSeed: ULong,
    public val trueGain: Double,
    public val changed: DoubleArray,
    public val usual: DoubleArray?,
) {
    public companion object {
        /**
         * Draw [size] independent scores or paired differences with mean [gain] and spread [standardDeviation].
         * For an uncertain gain, draw the mean once per study with spread [gainStandardDeviation].
         * The [replicate] index starts at zero within each size.
         */
        public fun oneGroup(
            seed: ULong,
            size: Int,
            replicate: Int,
            gain: Double,
            standardDeviation: Double,
            gainStandardDeviation: Double? = null,
        ): StudyDraws = draw(seed, size, replicate, gain, standardDeviation, gainStandardDeviation, twoGroups = false)

        /**
         * Draw [size] scores per group. Both groups have spread [standardDeviation]. Their means are
         * half the true gain below and above zero. The remaining arguments follow [oneGroup].
         */
        public fun twoGroups(
            seed: ULong,
            size: Int,
            replicate: Int,
            gain: Double,
            standardDeviation: Double,
            gainStandardDeviation: Double? = null,
        ): StudyDraws = draw(seed, size, replicate, gain, standardDeviation, gainStandardDeviation, twoGroups = true)

        private fun draw(
            seed: ULong,
            size: Int,
            replicate: Int,
            gain: Double,
            standardDeviation: Double,
            gainStandardDeviation: Double?,
            twoGroups: Boolean,
        ): StudyDraws {
            require(size > 0) { "The group size must be positive." }
            require(replicate >= 0) { "The replicate index cannot be negative." }
            require(gain.isFinite()) { "The gain must be finite." }
            require(standardDeviation.isFinite() && standardDeviation > 0) {
                "The score standard deviation must be positive and finite."
            }
            require(gainStandardDeviation == null || (gainStandardDeviation.isFinite() && gainStandardDeviation > 0)) {
                "The gain standard deviation must be positive and finite when supplied."
            }
            val random = Philox(seed, (STUDY shl 32) or size.toULong(), replicate.toUInt())
            val analysisSeed = random.nextULong()

            fun normal(
                mean: Double,
                spread: Double,
                z: Double,
            ): Double {
                val value = mean + spread * z
                if (value.isFinite()) return value
                // The product alone can overflow even when the sum is finite. Round only the final sum.
                return sumOfProducts(doubleArrayOf(mean, spread), doubleArrayOf(1.0, z))
            }

            val gainDraw = if (gainStandardDeviation == null) 0.0 else random.nextNormal()
            val truth = if (gainStandardDeviation == null) gain else normal(gain, gainStandardDeviation, gainDraw)

            fun scores(factor: Double): DoubleArray {
                val mean = factor * truth
                if (mean.isFinite()) return DoubleArray(size) { normal(mean, standardDeviation, random.nextNormal()) }
                // The gain may overflow even though half the gain or a score still fits.
                // Use the original draw so that only the complete score rounds.
                val terms = doubleArrayOf(gain, checkNotNull(gainStandardDeviation), standardDeviation)
                return DoubleArray(size) {
                    sumOfProducts(terms, doubleArrayOf(factor, factor * gainDraw, random.nextNormal()))
                }
            }
            // Draw the entire usual group first. Alternating groups would give different scores.
            val usual = if (twoGroups) scores(-0.5) else null
            val changed = scores(if (twoGroups) 0.5 else 1.0)
            return StudyDraws(analysisSeed, truth, changed, usual)
        }
    }
}

/**
 * Reproduces the random stream of one sampling chain in a simulated study. Use [StudyDraws.analysisSeed]
 * and the zero-based [chain] index. Each chain owns a separate instance, even when one worker runs several.
 */
public class StudyChainRandom(
    analysisSeed: ULong,
    chain: Int,
) {
    internal val stream: Philox

    init {
        require(chain >= 0) { "The chain index cannot be negative." }
        stream = Philox(analysisSeed, FIT shl 32, chain.toUInt())
    }

    /** A uniform draw from zero inclusive to one exclusive. */
    public fun nextDouble(): Double = stream.nextDouble()

    /** A standard normal draw with mean zero and standard deviation one. */
    public fun nextNormal(): Double = stream.nextNormal()
}
