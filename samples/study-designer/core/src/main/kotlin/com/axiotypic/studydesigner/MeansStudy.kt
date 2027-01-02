package com.axiotypic.studydesigner

import com.axiotypic.statistics.AlternativeHypothesis
import com.axiotypic.statistics.NoncentralStudentT
import com.axiotypic.statistics.NormalEffects
import com.axiotypic.statistics.PlannedTTest
import com.axiotypic.statistics.TTestDesign

class MeansStudy internal constructor(
    override val id: String,
    override val title: String,
    internal val test: TTestDesign,
) : StudyKind {
    override fun create() = MeansInputs(this)
}

data class MeansInputs(
    override val kind: MeansStudy = StudyDesign.TWO_GROUPS,
    val fields: TestFields = TestFields(),
) : StudyInputs {
    private val model = MeansModel(kind, fields.words)
    override val problems = fields.problems(model)
    override val form get() = fields.form(model) { copy(fields = it) }

    override fun share(parts: SharedParts) = parts.copy(test = fields)

    override fun take(parts: SharedParts) = copy(fields = parts.test)

    fun inputs() = fields.inputs(model)

    override fun calculate(planner: StudyPlanner) = planner.plan(requireNotNull(inputs())).page
}

private data class MeansModel(
    override val kind: MeansStudy,
    override val words: StudyWords,
) : TestModel {
    override val countLabel get() =
        when (kind.test) {
            TTestDesign.TWO_SAMPLE -> "${words.counted} per group"
            TTestDesign.PAIRED -> if (words.counted == "people") "pairs" else "pairs of ${words.counted}"
            TTestDesign.ONE_SAMPLE -> words.counted
        }
    override val spreadLabel get() =
        when {
            kind.test != TTestDesign.PAIRED -> super.spreadLabel
            words.outcome == "scores" -> "SD of changes"
            else -> "SD of changes in ${words.outcome}"
        }
    override val minimum = 2
    override val notes = emptyList<String>()

    override fun displayPower(value: Double) = percent(value)

    override fun test(
        sd: Double,
        direction: AlternativeHypothesis,
        level: Double,
    ) = MeansTest(PlannedTTest(kind.test, sd, direction, level))

    override fun code(inputs: PlanInputs) = inputs.meansCode(kind.test)
}

private class MeansTest(
    private val test: PlannedTTest,
) : StudyTest {
    override fun power(
        size: Int,
        gain: Double,
    ) = test.power(size, gain)

    override fun result(
        size: Int,
        gain: Double,
    ) = test.result(size, gain).run {
        StudyResult(standardError, degreesOfFreedom, criticalEstimate, power, wrongSignRate, exaggeration)
    }

    override fun density(
        size: Int,
        gain: Double,
        result: StudyResult,
    ) = NoncentralStudentT(result.degreesOfFreedom, gain / result.standardError)::density

    override fun assurance(
        size: Int,
        effects: NormalEffects,
        minimumEffect: Double,
    ) = test.assurance(size, effects, minimumEffect)

    override fun probabilityOfWidth(
        size: Int,
        width: Double,
    ) = test.probabilityOfWidth(size, width)

    override fun findSizeForWidth(
        target: Double,
        width: Double,
    ) = StudySize(test.findSizeForWidth(target, width))

    override fun findEffect(
        size: Int,
        target: Double,
    ) = test.findEffect(size, target)

    override fun findSize(
        target: Double,
        gain: Double,
    ) = StudySize(test.findSize(target, gain))

    override fun findSize(
        target: Double,
        effects: NormalEffects,
        minimumEffect: Double,
    ) = StudySize(test.findSize(target, effects, minimumEffect))
}

private fun PlanInputs.meansCode(design: TTestDesign) =
    buildString {
        appendLine("import com.axiotypic.statistics.*")
        appendLine()
        appendLine("fun main() {")
        if (words.custom) {
            val description = words.describe(model.countLabel)
            appendLine("    println(${description.literal()})")
        }
        appendLine("    val size = $size")
        val change = words.change
        appendLine("    val $change = $gain")
        appendLine("    val target = $target")
        if (sigma != null) appendLine("    // $sigma sigma, ${if (twoSided) "two tails" else "one tail"}.")
        appendLine("    val test = PlannedTTest(")
        appendLine("        TTestDesign.$design, $spread,")
        appendLine("        AlternativeHypothesis.$alternative, $level,")
        appendLine("    )")
        appendLine("    println(test.result(size, $change))")
        appendLine("    println(test.findSize(target, $change))")
        if (gainSd == null) {
            appendLine("    println(test.findEffect(size, target))")
        } else {
            appendLine("    val effects = NormalEffects($change, $gainSd)")
            appendLine("    val minimumEffect = $gainThatMatters")
            appendLine("    println(test.assurance(size, effects, minimumEffect))")
            appendLine("    println(test.findSize(target, effects, minimumEffect))")
        }
        if (twoSided) {
            appendLine("    val width = $narrowWidth")
            appendLine("    println(test.probabilityOfWidth(size, width))")
            appendLine("    println(test.findSizeForWidth(target, width))")
        }
        appendLine("}")
    }
