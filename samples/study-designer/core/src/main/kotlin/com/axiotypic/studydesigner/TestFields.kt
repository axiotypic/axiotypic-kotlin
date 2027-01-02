package com.axiotypic.studydesigner

import com.axiotypic.statistics.AlternativeHypothesis
import com.axiotypic.studydesigner.causal.SMALLEST_EFFECT

internal val scoreRange = 0.001..100_000.0
internal val regressionGainRange = SMALLEST_EFFECT..scoreRange.endInclusive

object Field {
    const val OUTCOME = "outcome"
    const val UNIT = "unit"
    const val COUNTED = "counted"
    const val DECREASE = "decrease"
    const val GAIN = "gain"
    const val SPREAD = "spread"
    const val GAIN_SD = "gainSd"
    const val SIZE = "size"
    const val LEVEL = "level"
    const val TARGET = "target"
}

/** Keep incomplete edits separate from the numbers that can be used in a calculation. */
data class TestFields(
    val gain: String = "",
    val spread: String = "10",
    val gainSd: String? = "3",
    val size: String = "64",
    val level: String = "0.025",
    val target: String = "80",
    val twoSided: Boolean = false,
    val gainIsUncertain: Boolean = gainSd != null,
    val words: StudyWords = StudyWords(),
) {
    private fun String.number() = trim().replace(',', '.').toDoubleOrNull() ?: Double.NaN

    private val count = size.trim().toIntOrNull()

    internal fun problems(model: TestModel): Map<String, String> =
        buildMap {
            val change = model.words.change
            val unit = model.words.unit
            putAll(model.words.problems())
            val range = model.gainRange
            val smallest = model.minimum
            if (gain.isBlank()) {
                put(Field.GAIN, "Enter the $change you expect in $unit.")
            } else if (gain.number() !in range) {
                put(Field.GAIN, "Enter a $change from ${entered(range.start)} to 100,000 $unit.")
            }
            if (spread.number() !in scoreRange) {
                put(Field.SPREAD, "Enter a standard deviation from 0.001 to 100,000.")
            }
            if (gainIsUncertain && (gainSd == null || gainSd.number() !in range)) {
                put(Field.GAIN_SD, "Enter an SD of plausible ${change}s from ${entered(range.start)} to 100,000.")
            }
            if (count == null || count !in smallest..100_000) {
                put(Field.SIZE, "Enter a whole number from $smallest to 100000 without separators.")
            }
            val alpha = level.number()
            if (!(alpha >= 0.000001 && alpha < 0.5)) {
                put(Field.LEVEL, "Enter a significance level of at least 0.000001 and below 0.5.")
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
                spread.number(),
                gainSd?.takeIf { gainIsUncertain }?.number(),
                checkNotNull(count),
                level.number(),
                target.number(),
                twoSided,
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
