package com.axiotypic.studydesigner

import com.axiotypic.statistics.AlternativeHypothesis
import com.axiotypic.statistics.PlannedTTest
import com.axiotypic.statistics.TTestDesign

enum class StudyDesign(
    val title: String,
    val unit: String,
    internal val test: TTestDesign,
) {
    TWO_GROUPS("Two equal groups", "People per group", TTestDesign.TWO_SAMPLE),
    PAIRED("Paired changes", "Pairs", TTestDesign.PAIRED),
    ONE_GROUP("One group", "People", TTestDesign.ONE_SAMPLE),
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
) {
    private fun String.number() = trim().replace(',', '.').toDoubleOrNull() ?: Double.NaN

    val problems: Map<Field, String> =
        buildMap {
            val range = 0.001..100_000.0
            if (gain.isBlank()) {
                put(Field.GAIN, "Enter the gain you expect in points.")
            } else if (gain.number() !in range) {
                put(Field.GAIN, "Enter a gain from 0.001 to 100,000 points. If lower is better, enter the improvement.")
            }
            if (spread.number() !in range) put(Field.SPREAD, "Enter a standard deviation from 0.001 to 100,000.")
            if (gainSd != null && gainSd.number() !in range) {
                put(Field.GAIN_SD, "Enter a standard deviation of plausible gains from 0.001 to 100,000.")
            }
            val count = this@PlanForm.size.number()
            if (count !in 2.0..100_000.0 || count != count.toInt().toDouble()) {
                put(Field.SIZE, "Enter a whole number from 2 to 100,000 for the study size.")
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
                gainSd?.number(),
                size.number().toInt(),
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
    val design: StudyDesign,
    val gain: Double,
    val spread: Double,
    val gainSd: Double?,
    val size: Int,
    val level: Double,
    val targetPercent: Double,
    val twoSided: Boolean,
) {
    internal val target get() = targetPercent / 100
    internal val alternative get() = if (twoSided) AlternativeHypothesis.TWO_SIDED else AlternativeHypothesis.GREATER

    internal fun test(sd: Double = spread) = PlannedTTest(design.test, sd, alternative, level)
}
