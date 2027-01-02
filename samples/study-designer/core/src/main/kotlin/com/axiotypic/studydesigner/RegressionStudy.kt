package com.axiotypic.studydesigner

import com.axiotypic.statistics.AlternativeHypothesis
import com.axiotypic.statistics.NormalEffects
import com.axiotypic.statistics.PlannedRegressionInterval
import com.axiotypic.statistics.PlannedSizeStatus
import com.axiotypic.studydesigner.causal.RegressionDesign
import com.axiotypic.studydesigner.causal.firstSize
import java.util.Locale

object RegressionStudy : StudyKind {
    override val id = "regression"
    override val title = "Regression from graph"

    override fun create(): RegressionInputs? = null

    fun open(
        regression: RegressionDesign,
        fields: TestFields,
    ) = RegressionInputs(regression, fields)
}

data class RegressionInputs(
    val regression: RegressionDesign,
    val fields: TestFields,
) : StudyInputs {
    override val kind = RegressionStudy
    private val model = RegressionModel(regression, fields.words.copy(decrease = regression.lowersOutcome))
    override val problems = fields.problems(model)
    override val form get() = fields.form(model, regression.description) { copy(fields = it) }

    override fun share(parts: SharedParts) = parts.copy(test = fields)

    override fun take(parts: SharedParts) = copy(fields = parts.test)

    fun inputs() = fields.inputs(model)

    override fun calculate(planner: StudyPlanner) = planner.plan(requireNotNull(inputs())).page
}

/** Keep previously copied regression programs runnable with the sample core. */
@Suppress("FunctionName")
fun PlanForm(
    design: RegressionStudy,
    gain: String,
    spread: String,
    gainSd: String?,
    size: String,
    level: String,
    target: String,
    twoSided: Boolean = false,
    regression: RegressionDesign,
    words: StudyWords = StudyWords(),
    sigma: String? = null,
    gainThatMatters: String = "0",
    narrowWidth: String = "7",
) = design.open(
    regression,
    TestFields(
        gain,
        spread,
        gainSd,
        size,
        level,
        target,
        twoSided,
        words = words,
        useSigma = sigma != null,
        sigma = sigma.orEmpty(),
        gainThatMatters = gainThatMatters,
        narrowWidth = narrowWidth,
    ),
)

private data class RegressionModel(
    val regression: RegressionDesign,
    override val words: StudyWords,
) : TestModel {
    override val kind = RegressionStudy
    override val minimum = regression.adjusted.size + 4
    override val spreadRatio = regression.spread
    override val notes =
        listOf(
            regression.description,
            "Ratio of residual standard deviations (outcome to cause) ${entered(regression.spread)}.",
        )

    override fun displayPower(value: Double) = String.format(Locale.US, "%.2f%%", 100 * value)

    override fun code(inputs: PlanInputs) = inputs.regressionCode(regression)

    override fun test(
        sd: Double,
        direction: AlternativeHypothesis,
        level: Double,
    ) = CoefficientTest(regression.adjusted.size, sd * regression.spread, direction, level)
}

private class CoefficientTest(
    private val adjusted: Int,
    private val sd: Double,
    private val direction: AlternativeHypothesis,
    private val level: Double,
) : StudyTest {
    private val minimum = adjusted + 4

    // A curve or chart can use the same distribution for many different gains.
    private var last: RegressionTest? = null

    private fun at(size: Int): RegressionTest {
        last?.takeIf { it.size == size }?.let { return it }
        return RegressionTest(
            size,
            adjusted,
            sd,
            direction == AlternativeHypothesis.TWO_SIDED,
            level,
        ).also { last = it }
    }

    override fun power(
        size: Int,
        gain: Double,
    ) = at(size).power(gain)

    override fun result(
        size: Int,
        gain: Double,
    ) = at(size).result(gain)

    override fun density(
        size: Int,
        gain: Double,
        result: StudyResult,
    ): (Double) -> Double {
        val test = at(size)
        return { x -> test.density(x, gain) }
    }

    override fun assurance(
        size: Int,
        effects: NormalEffects,
        minimumEffect: Double,
    ) = at(size).assurance(effects, minimumEffect)

    private val interval = PlannedRegressionInterval(sd, adjusted, level)

    override fun probabilityOfWidth(
        size: Int,
        width: Double,
    ) = interval.probabilityOfWidth(size, width)

    override fun findSizeForWidth(
        target: Double,
        width: Double,
    ) = StudySize(interval.findSizeForWidth(target, width))

    override fun findEffect(
        size: Int,
        target: Double,
    ) = at(size).findEffect(target)

    override fun findSize(
        target: Double,
        gain: Double,
    ) = search(target, 1.0) { power(it, gain) }

    override fun findSize(
        target: Double,
        effects: NormalEffects,
        minimumEffect: Double,
    ) = search(target, effects.probabilityAbove(minimumEffect)) { assurance(it, effects, minimumEffect) }

    private fun search(
        target: Double,
        ceiling: Double,
        chance: (Int) -> Double,
    ): StudySize {
        val limit = 1_000_000
        val size =
            if (target >= ceiling) {
                null
            } else {
                firstSize(minimum, limit, target) {
                    checkCancelled()
                    chance(it)
                }
            }
        val status =
            when {
                size != null -> PlannedSizeStatus.FOUND
                target >= ceiling -> PlannedSizeStatus.OUT_OF_REACH
                else -> PlannedSizeStatus.LARGEST_SIZE_TOO_SMALL
            }
        return StudySize(status, size, chance(size ?: limit), ceiling, limit)
    }
}

private fun PlanInputs.regressionCode(model: RegressionDesign): String =
    buildString {
        appendLine("import com.axiotypic.studydesigner.*")
        appendLine("import com.axiotypic.studydesigner.causal.RegressionDesign")
        appendLine()
        appendLine("fun main() {")
        appendLine("    val regression = RegressionDesign(")
        appendLine("        ${model.cause.literal()}, ${model.outcome.literal()},")
        appendLine("        listOf(${model.adjusted.joinToString { it.literal() }}),")
        appendLine("        ${model.spread}, ${model.lowersOutcome},")
        appendLine("    )")
        appendLine("    val form = PlanForm(")
        appendLine(
            "        StudyDesign.REGRESSION, \"${entered(
                gain,
            )}\", \"${entered(spread)}\", ${gainSd?.let { entered(it).literal() }},",
        )
        appendLine("        \"$size\", \"$level\", \"$targetPercent\", $twoSided, regression,")
        if (words.custom) {
            val names = listOf(words.outcome, words.unit, words.counted).joinToString { it.literal() }
            appendLine("        StudyWords($names, decrease = ${words.decrease}),")
        }
        if (gainSd != null) appendLine("        gainThatMatters = \"$gainThatMatters\",")
        if (twoSided) appendLine("        narrowWidth = \"$narrowWidth\",")
        if (sigma != null) appendLine("        sigma = \"$sigma\",")
        appendLine("    )")
        appendLine("    val plan = StudyPlanner().plan(checkNotNull(form.inputs()))")
        appendLine("    println(plan.report.markdown)")
        appendLine("}")
    }
