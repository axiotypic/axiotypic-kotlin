package com.axiotypic.studydesigner

import com.axiotypic.statistics.AlternativeHypothesis
import com.axiotypic.statistics.TTestDesign
import com.axiotypic.studydesigner.causal.RegressionDesign
import com.axiotypic.studydesigner.causal.SMALLEST_EFFECT

internal val scoreRange = 0.001..100_000.0
internal val regressionGainRange = SMALLEST_EFFECT..scoreRange.endInclusive

enum class StudyDesign(
    val title: String,
    val unit: String,
    internal val test: TTestDesign,
) {
    TWO_GROUPS("Two equal groups", "People per group", TTestDesign.TWO_SAMPLE),
    PAIRED("Paired changes", "Pairs", TTestDesign.PAIRED),
    ONE_GROUP("One group", "People", TTestDesign.ONE_SAMPLE),
    REGRESSION("Regression from graph", "People", TTestDesign.ONE_SAMPLE),
    ;

    val spreadLabel: String get() = if (this == PAIRED) "SD of changes" else "SD of scores"
}

enum class Field { GAIN, SPREAD, GAIN_SD, SIZE, LEVEL, TARGET }

/** Keep incomplete edits separate from the numbers that can be used in a calculation. */
data class PlanForm(
    val design: StudyDesign = StudyDesign.TWO_GROUPS,
    val gain: String = "",
    val spread: String = "10",
    val gainSd: String? = "3",
    val size: String = "64",
    val level: String = "0.025",
    val target: String = "80",
    val twoSided: Boolean = false,
    val regression: RegressionDesign? = null,
    val gainIsUncertain: Boolean = gainSd != null,
) {
    private fun String.number() = trim().replace(',', '.').toDoubleOrNull() ?: Double.NaN

    private val count = size.trim().toIntOrNull()

    val problems: Map<Field, String> =
        buildMap {
            val model = regression.takeIf { design == StudyDesign.REGRESSION }
            val range = if (model == null) scoreRange else regressionGainRange
            val smallest = model?.let { it.adjusted.size + 4 } ?: 2
            if (gain.isBlank()) {
                put(Field.GAIN, "Enter the gain you expect in points.")
            } else if (gain.number() !in range) {
                put(Field.GAIN, "Enter a gain from ${entered(range.start)} to 100,000 points.")
            }
            if (spread.number() !in scoreRange) {
                put(Field.SPREAD, "Enter a standard deviation from 0.001 to 100,000.")
            }
            if (gainIsUncertain && (gainSd == null || gainSd.number() !in range)) {
                put(Field.GAIN_SD, "Enter an SD of plausible gains from ${entered(range.start)} to 100,000.")
            }
            if (design == StudyDesign.REGRESSION && model == null) {
                put(Field.SIZE, "Choose an analysis on the causal graph page first.")
            } else if (count == null || count !in smallest..100_000) {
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

    fun inputs(): PlanInputs? =
        if (problems.isEmpty()) {
            PlanInputs(
                design,
                gain.number(),
                spread.number(),
                gainSd?.takeIf { gainIsUncertain }?.number(),
                checkNotNull(count),
                level.number(),
                target.number(),
                twoSided,
                regression.takeIf { design == StudyDesign.REGRESSION },
            )
        } else {
            null
        }
}

@ConsistentCopyVisibility
data class PlanInputs internal constructor(
    val design: StudyDesign,
    val gain: Double,
    val spread: Double,
    val gainSd: Double?,
    val size: Int,
    val level: Double,
    val targetPercent: Double,
    val twoSided: Boolean,
    val regression: RegressionDesign?,
) {
    internal val target get() = targetPercent / 100
    internal val alternative get() = if (twoSided) AlternativeHypothesis.TWO_SIDED else AlternativeHypothesis.GREATER

    internal fun test(
        sd: Double = spread,
        direction: AlternativeHypothesis = alternative,
        alpha: Double = level,
    ) = StudyTest(design.test, sd, direction, alpha, regression)
}
