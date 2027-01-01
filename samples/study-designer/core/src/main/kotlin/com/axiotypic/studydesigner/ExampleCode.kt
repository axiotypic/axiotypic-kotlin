package com.axiotypic.studydesigner

/** A plain Kotlin string literal. In particular, a dollar in a name must never start a template. */
internal fun String.literal() =
    buildString {
        append('"')
        for (c in this@literal) {
            if (c == '"' || c == '\\' || c == '$') append('\\')
            append(c)
        }
        append('"')
    }

internal fun PlanInputs.regressionCode(): String =
    buildString {
        val model = checkNotNull(regression)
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
        appendLine("    )")
        appendLine("    val plan = StudyPlanner().plan(checkNotNull(form.inputs()))")
        appendLine("    println(plan.report.markdown)")
        appendLine("}")
    }
