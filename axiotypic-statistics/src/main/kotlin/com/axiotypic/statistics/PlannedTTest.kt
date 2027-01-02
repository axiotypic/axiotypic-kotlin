package com.axiotypic.statistics

import org.apache.commons.statistics.distribution.ChiSquaredDistribution
import org.apache.commons.statistics.distribution.NormalDistribution
import kotlin.math.abs
import kotlin.math.sqrt

/** One group against a fixed mean, changes within pairs, or two independent groups of equal size and variance. */
public enum class TTestDesign { ONE_SAMPLE, PAIRED, TWO_SAMPLE }

/** The directions in which the test can declare a difference significant. */
public enum class AlternativeHypothesis { GREATER, LESS, TWO_SIDED }

/** A normal distribution of plausible true differences, in the same units as the scores. */
public data class NormalEffects(
    val mean: Double,
    val standardDeviation: Double,
) {
    init {
        require(mean.isFinite()) { "The mean effect must be finite." }
        require(standardDeviation > 0 && standardDeviation.isFinite()) {
            "The standard deviation of the effects must be positive and finite."
        }
    }

    /** The chance of a true decrease, before seeing any results. */
    val probabilityBelowZero: Double get() = probabilityBelow(0.0)

    /** Chance that the true effect is below [limit]. */
    public fun probabilityBelow(limit: Double): Double = normal.cumulativeProbability(standardize(limit))

    /** Chance that the true effect exceeds [limit], including small upper tails. */
    public fun probabilityAbove(limit: Double): Double = normal.survivalProbability(standardize(limit))

    private fun standardize(limit: Double): Double {
        require(limit.isFinite()) { "The limit must be finite." }
        val difference = limit - mean
        return if (difference.isFinite()) {
            difference / standardDeviation
        } else {
            limit / standardDeviation -
                mean / standardDeviation
        }
    }
}

/**
 * Predictions for a specified true difference.
 *
 * @property standardError Standard deviation of the estimated difference in repeated studies.
 * @property degreesOfFreedom How many independent deviations contribute to the variance estimate.
 * @property criticalEstimate Estimate at the significance cutoff if the observed spread equals the planned one.
 *   Negative for a test for a decrease. For a two-sided test the other cutoff is its negative.
 * @property power Chance of a significant result.
 * @property wrongSignRate Fraction of significant estimates with the wrong sign. NaN for a zero effect.
 * @property exaggeration Mean absolute significant estimate divided by the absolute effect. NaN for a zero effect.
 *   The calculation caps the absolute effect at 1e15 standard errors.
 */
@ConsistentCopyVisibility
public data class PlannedTTestResult internal constructor(
    val standardError: Double,
    val degreesOfFreedom: Double,
    val criticalEstimate: Double,
    val power: Double,
    val wrongSignRate: Double,
    val exaggeration: Double,
)

/** A target can require a larger study than the search allows, or no study can reach it. */
public enum class PlannedSizeStatus { FOUND, LARGEST_SIZE_TOO_SMALL, OUT_OF_REACH }

/**
 * @property status Whether the search found a size and, if it did not, why.
 * @property size First whole size to reach the target, or null.
 * @property probability Power or assurance at [size], or at [largestSize] if no size was found.
 * @property ceiling Upper bound on the probability for this design and effect or distribution of effects.
 * @property largestSize Last size the search may try.
 */
@ConsistentCopyVisibility
public data class PlannedSize internal constructor(
    val status: PlannedSizeStatus,
    val size: Int?,
    val probability: Double,
    val ceiling: Double,
    val largestSize: Int,
)

/**
 * Plans a t test of a mean difference from zero. Scores, or the changes within pairs, follow a normal distribution.
 * The size counts observations in one group, pairs, or people in each of two groups. It must be at least two.
 *
 * @property standardDeviation Positive, finite standard deviation of scores within a group, or of the paired changes.
 * @property level Chance of significance when the true difference is zero, from 1e-12 up to but excluding 0.5.
 * @throws IllegalArgumentException if the spread or level is invalid.
 */
public class PlannedTTest(
    public val design: TTestDesign,
    public val standardDeviation: Double,
    public val alternative: AlternativeHypothesis = AlternativeHypothesis.TWO_SIDED,
    public val level: Double = 0.05,
) {
    init {
        require(standardDeviation > 0 && standardDeviation.isFinite()) {
            "The standard deviation must be positive and finite."
        }
        require(level >= 1e-12 && level < 0.5) { "The level must be at least 1e-12 and below 0.5." }
    }

    private val groups = if (design == TTestDesign.TWO_SAMPLE) 2.0 else 1.0
    private val twoSided = alternative == AlternativeHypothesis.TWO_SIDED
    private val direction = if (alternative == AlternativeHypothesis.LESS) -1.0 else 1.0
    private val tail = if (twoSided) level / 2 else level

    /** Chance of significance for a finite true [effect]. A two-sided test counts either direction. */
    public fun power(
        size: Int,
        effect: Double,
    ): Double {
        require(effect.isFinite()) { "The effect must be finite." }
        val rule = Rule(size)
        return rule.power(rule.shift(direction * effect))
    }

    /** Also calculate the cutoff and how significance selects estimates by sign and magnitude. */
    public fun result(
        size: Int,
        effect: Double,
    ): PlannedTTestResult {
        require(effect.isFinite()) { "The effect must be finite." }
        val rule = Rule(size)
        val shift = rule.shift(direction * effect)
        val power = rule.power(shift)
        val error = standardDeviation * sqrt(groups / size)
        val wrongSign: Double
        val exaggeration: Double
        when {
            effect == 0.0 -> {
                wrongSign = Double.NaN
                exaggeration = Double.NaN
            }

            !twoSided && direction * effect < 0 -> {
                // The probability can round to zero even when the conditional mean is representable.
                wrongSign = 1.0
                exaggeration = rule.statistic(shift).meanAbove(rule.critical) / abs(shift)
            }

            else -> {
                val distance = abs(shift)
                val correct = rule.statistic(distance)
                val wrong = rule.statistic(-distance)
                val opposite = if (twoSided) wrong.upperProbability(rule.critical) else 0.0
                wrongSign = opposite / power
                val total =
                    correct.partialMean(rule.critical) + if (opposite > 0) wrong.partialMean(rule.critical) else 0.0
                exaggeration = total / power / distance
            }
        }
        val cutoff = direction * rule.effect(rule.critical)
        return PlannedTTestResult(error, rule.df, cutoff, power, wrongSign, exaggeration)
    }

    /** The difference closest to zero giving power [target]. Negative for a test for a decrease. */
    public fun findEffect(
        size: Int,
        target: Double,
    ): Double {
        validateTarget(target, level)
        val rule = Rule(size)
        var upper = 1.0
        while (upper < MAX_SHIFT && rule.power(upper) < target) upper = minOf(2 * upper, MAX_SHIFT)
        val shift = brent(upper) { rule.power(it) - target }
        return direction * rule.effect(shift)
    }

    /** Find the first size with power at least [target], which must be above [level] and below one. */
    public fun findSize(
        target: Double,
        effect: Double,
        largestSize: Int = 1_000_000,
    ): PlannedSize {
        validateTarget(target, level)
        require(effect.isFinite()) { "The effect must be finite." }
        val possible = if (twoSided) effect != 0.0 else effect * direction > 0.0
        return searchSize(target, if (possible) 1.0 else level, largestSize) { power(it, effect) }
    }

    /**
     * Chance of a real gain and a significant gain, averaged over [effects]. A two-sided test uses half its
     * level for this claim. For a test for a decrease, both the true and the estimated difference must be negative.
     */
    public fun assurance(
        size: Int,
        effects: NormalEffects,
    ): Double = assurance(size, effects, 0.0)

    /** Count only true effects of at least [minimumEffect] in the planned direction. Significance still tests zero. */
    public fun assurance(
        size: Int,
        effects: NormalEffects,
        minimumEffect: Double,
    ): Double = Rule(size).average(effects, ceiling(effects, minimumEffect))

    /** Find the first size with [assurance] at least [target], which must be between zero and one. */
    public fun findSize(
        target: Double,
        effects: NormalEffects,
        largestSize: Int = 1_000_000,
    ): PlannedSize = findSize(target, effects, 0.0, largestSize)

    /** Find the first size reaching [target] when only effects of at least [minimumEffect] count. */
    public fun findSize(
        target: Double,
        effects: NormalEffects,
        minimumEffect: Double,
        largestSize: Int = 1_000_000,
    ): PlannedSize {
        validateTarget(target, 0.0)
        val maximum = ceiling(effects, minimumEffect)
        return searchSize(target, maximum, largestSize) { Rule(it).average(effects, maximum) }
    }

    private fun ceiling(
        effects: NormalEffects,
        minimumEffect: Double,
    ): Double {
        require(minimumEffect.isFinite() && minimumEffect >= 0) { "The minimum effect must be finite and nonnegative." }
        return if (direction < 0) effects.probabilityBelow(-minimumEffect) else effects.probabilityAbove(minimumEffect)
    }

    /** Chance that the two-sided interval at confidence level 1 minus [level] is at most [width] wide. */
    public fun probabilityOfWidth(
        size: Int,
        width: Double,
    ): Double {
        require(twoSided) { "Interval width needs a two-sided test." }
        require(size >= 2) { "The size must be at least two." }
        require(width.isFinite() && width > 0) { "The width must be positive and finite." }
        return widthBound(size, size, width)
    }

    /** Find the first size giving a chance of at least [target] of an interval at most [width] wide. */
    public fun findSizeForWidth(
        target: Double,
        width: Double,
        largestSize: Int = 1_000_000,
    ): PlannedSize {
        require(twoSided) { "Interval width needs a two-sided test." }
        return searchWidth(2, largestSize, target, width, ::widthBound)
    }

    private fun widthBound(
        first: Int,
        last: Int,
        width: Double,
    ): Double {
        val rule = Rule(last)
        val ratio = width / standardDeviation / (2 * rule.critical)
        // The observed variance divided by the planned variance is chi-squared divided by df.
        val limit = rule.df * last / groups * ratio * ratio
        return ChiSquaredDistribution.of(groups * (first - 1.0)).cumulativeProbability(limit)
    }

    private inner class Rule(
        size: Int,
    ) {
        init {
            require(size >= 2) { "The size must be at least two." }
        }

        val df = groups * (size - 1.0)
        val critical = NoncentralStudentT(df, 0.0).upperQuantile(tail)
        private val scale = sqrt(size / groups)

        // Form the ratio first. The standard error on its own could round to zero.
        fun shift(effect: Double) = (effect / standardDeviation * scale).coerceIn(-MAX_SHIFT, MAX_SHIFT)

        fun effect(shift: Double) = shift / scale * standardDeviation

        fun statistic(shift: Double) = NoncentralStudentT(df, shift)

        fun power(shift: Double): Double {
            if (shift == 0.0) return level
            val t = statistic(shift)
            return t.upperProbability(critical) + if (twoSided) t.cumulativeProbability(-critical) else 0.0
        }

        fun average(
            effects: NormalEffects,
            ceiling: Double,
        ): Double {
            if (ceiling == 0.0) return 0.0

            // Form normal quantiles in units of the larger input. In the original units the sum can
            // overflow or round to zero even though the shift in standard errors is quite ordinary.
            val unit = maxOf(abs(effects.mean), effects.standardDeviation)
            val mean = direction * effects.mean / unit
            val sd = effects.standardDeviation / unit
            val errorsPerUnit = unit / standardDeviation * scale
            if (errorsPerUnit.isInfinite()) return ceiling
            if (errorsPerUnit == 0.0) return ceiling * tail
            if (sd == 0.0) return ceiling * statistic(shift(direction * effects.mean)).upperProbability(critical)

            // Integrate over the share of qualifying effects above each possible difference. This keeps the
            // interval finite even for very wide distributions. Always count just the favorable tail.
            fun at(share: Double): Double {
                val difference = mean + sd * normal.inverseSurvivalProbability(share * ceiling)
                val shift = (difference * errorsPerUnit).coerceIn(0.0, MAX_SHIFT)
                return statistic(shift).upperProbability(critical)
            }

            // In large studies power rises from almost zero to almost one in a tiny part of the range.
            // Place boundaries across that rise so both integration rules see it.
            val spread = sqrt(1 + 0.5 * critical * critical / df)
            var start = 0.0
            var area = 0.0
            for (distance in intArrayOf(8, 4, 2, 0, -2, -4, -8)) {
                val difference = (critical + distance * spread) / errorsPerUnit
                val end = normal.survivalProbability((difference - mean) / sd) / ceiling
                if (end > start && end < 1.0) {
                    area += gaussKronrod(start, end, ::at)
                    start = end
                }
            }
            area += gaussKronrod(start, 1.0, ::at)
            return ceiling * minOf(1.0, area)
        }
    }
}

private const val MAX_SHIFT = 1e15
private val normal = NormalDistribution.of(0.0, 1.0)

private fun validateTarget(
    target: Double,
    lower: Double,
) {
    require(target > lower && target < 1) { "The target must exceed $lower and be below one." }
}
