package com.axiotypic.studydesigner

import com.axiotypic.statistics.AlternativeHypothesis
import com.axiotypic.statistics.standardNormalQuantile

// Leave room for density heights, critical values at low degrees of freedom and the ends of chart axes.
internal fun usableSpread(sd: Double) = sd > 0 && (1e6 / sd).isFinite() && (1e16 * sd).isFinite()

// The bounds are on multiples of the outcome SD, independent of the measurement unit.
internal val relativeRange = 1e-14..1e8

// Invert the library quantile in the lower tail. Subtracting a rounded CDF from one loses
// digits at high sigma. 100 halvings resolve probabilities down to 1e-12 to double precision.
private fun sigmaTail(sigma: Double): Double {
    if (!sigma.isFinite() || sigma <= 0.0) return Double.NaN
    var low = 0.0
    var high = 0.5
    repeat(100) {
        val mid = (low + high) / 2
        if (mid == low || mid == high) return mid
        if (standardNormalQuantile(mid) < -sigma) low = mid else high = mid
    }
    return (low + high) / 2
}

object Field {
    const val OUTCOME = "outcome"
    const val UNIT = "unit"
    const val COUNTED = "counted"
    const val DECREASE = "decrease"
    const val GAIN = "gain"
    const val SPREAD = "spread"
    const val GAIN_SD = "gainSd"
    const val SIZE = "size"
    const val USE_SIGMA = "useSigma"
    const val SIGMA = "sigma"
    const val LEVEL = "level"
    const val TARGET = "target"
    const val MINIMUM = "gainThatMatters"
    const val WIDTH = "narrowWidth"
}

/** Keep incomplete edits separate from the numbers that can be used in a calculation. */
data class TestFields(
    val gain: String = "",
    val spread: String = "",
    val gainSd: String? = "",
    val size: String = "64",
    val level: String = "0.025",
    val target: String = "80",
    val twoSided: Boolean = false,
    val gainIsUncertain: Boolean = gainSd != null,
    val words: StudyWords = StudyWords(),
    val useSigma: Boolean = false,
    val sigma: String = "",
    val gainThatMatters: String = "0",
    val narrowWidth: String = "7",
) {
    private fun String.number(): Double {
        val value = trim().replace(',', '.')
        // Do not interpret language-specific suffixes or hexadecimal literals as measurements.
        if (value.any { it !in "0123456789.+-eE" }) return Double.NaN
        return value.toDoubleOrNull() ?: Double.NaN
    }

    /** The planner and graph share this value. Unrecognized input gives NaN. */
    val outcomeSd = spread.number()

    private val minimum = if (gainIsUncertain) gainThatMatters.number() else 0.0
    private val width = if (twoSided) narrowWidth.number() else null
    private val tails = if (twoSided) 2 else 1
    private val alpha = if (useSigma) tails * sigmaTail(sigma.number()) else level.number()
    private val count = size.trim().toIntOrNull()

    internal fun problems(model: TestModel): Map<String, String> =
        buildMap {
            val change = model.words.change
            val unit = model.words.unit
            putAll(model.words.problems())
            val sd = outcomeSd
            val validSpread = usableSpread(sd) && usableSpread(sd * model.spreadRatio)
            val smallest = model.minimum
            val amount = gain.number()
            if (gain.isBlank()) {
                put(Field.GAIN, "Enter the $change you expect in $unit.")
            } else if (!amount.isFinite() || amount <= 0) {
                put(Field.GAIN, "Enter a positive $change in $unit.")
            } else if (validSpread && amount / sd !in relativeRange) {
                put(Field.GAIN, "Enter a $change between 1e-14 and 1e8 times the outcome SD.")
            }
            if (!validSpread) {
                put(Field.SPREAD, "Enter a positive SD in $unit. Rescale extreme values.")
            }
            if (gainIsUncertain) {
                val variation = gainSd?.number() ?: Double.NaN
                if (!usableSpread(variation)) {
                    put(Field.GAIN_SD, "Enter a positive SD of plausible ${change}s in $unit.")
                } else if (validSpread && variation / sd !in relativeRange) {
                    put(Field.GAIN_SD, "Enter a $change SD between 1e-14 and 1e8 times the outcome SD.")
                } else if (amount.isFinite() && amount + variation == amount) {
                    put(Field.GAIN_SD, "Treat the $change as fixed or increase its SD.")
                }
            }
            if (count == null || count !in smallest..100_000) {
                put(Field.SIZE, "Enter a whole number from $smallest to 100000 without separators.")
            }
            if (!(alpha / tails >= 1e-12 && alpha < 0.5)) {
                val minimum = if (twoSided) "2e-12" else "1e-12"
                if (useSigma) {
                    put(Field.SIGMA, "Enter a positive sigma giving a level of at least $minimum and below 0.5.")
                } else {
                    put(Field.LEVEL, "Enter a significance level of at least $minimum and below 0.5.")
                }
            }
            if (!minimum.isFinite() || minimum < 0) {
                put(Field.MINIMUM, "Enter the smallest $change that matters in $unit. Use zero to count every $change.")
            }
            if (width != null && (!width.isFinite() || width <= 0)) {
                put(Field.WIDTH, "Enter a positive interval width in $unit.")
            }
            val percent = target.number()
            if (!(percent > 0 && percent <= 99.9) || percent / 100 <= alpha) {
                put(Field.TARGET, "Enter a target above the significance level in percent, up to 99.9%.")
            }
        }

    internal fun inputs(model: TestModel): PlanInputs? =
        if (problems(model).isEmpty()) {
            PlanInputs(
                model,
                gain.number(),
                outcomeSd,
                gainSd?.takeIf { gainIsUncertain }?.number(),
                checkNotNull(count),
                alpha,
                target.number(),
                twoSided,
                if (useSigma) sigma.number() else null,
                minimum,
                width ?: 7.0,
            )
        } else {
            null
        }
}

@ConsistentCopyVisibility
data class PlanInputs internal constructor(
    internal val model: TestModel,
    val gain: Double,
    val spread: Double,
    val gainSd: Double?,
    val size: Int,
    val level: Double,
    val targetPercent: Double,
    val twoSided: Boolean,
    val sigma: Double? = null,
    val gainThatMatters: Double = 0.0,
    val narrowWidth: Double = 7.0,
) {
    internal val words get() = model.words
    internal val target get() = targetPercent / 100
    internal val alternative get() = if (twoSided) AlternativeHypothesis.TWO_SIDED else AlternativeHypothesis.GREATER

    internal fun test(
        sd: Double = spread,
        direction: AlternativeHypothesis = alternative,
        alpha: Double = level,
    ) = model.test(sd, direction, alpha)
}
