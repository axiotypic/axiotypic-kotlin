package com.axiotypic.studydesigner.causal

import com.axiotypic.studydesigner.Report
import com.axiotypic.studydesigner.ReportWriter
import com.axiotypic.studydesigner.checkCancelled
import com.axiotypic.studydesigner.entered
import com.axiotypic.studydesigner.literal
import com.axiotypic.studydesigner.rounded
import java.util.Locale

data class FrontDoorRow(
    val regression: String,
    val keep: String,
    val instruction: String,
)

data class FrontDoorGuide(
    val result: String,
    val rows: List<FrontDoorRow>,
    val method: String,
    val assumptions: String,
)

/** Prepare the text once on the analysis worker. The screen, clipboard and example use the same choices. */
class GraphPage(
    val analysis: CausalAnalysis,
) {
    private val inputs = analysis.inputs
    private val graph = inputs.graph
    val cause = name(checkNotNull(inputs.cause))
    val outcome = name(checkNotNull(inputs.outcome))
    val adjusted = names(analysis.current.adjusted)
    val target = entered(checkNotNull(inputs.targetPercent)) + "%"
    val people = entered(checkNotNull(inputs.people))
    val power = analysis.current.power.powerText()
    val size = analysis.current.sizeText()
    val effect = analysis.effect?.let(::rounded)
    val estimate = analysis.current.coefficient?.let(::rounded)
    val frontDoor = analysis.frontDoor?.let(::guide)

    private fun name(id: Int) = graph[id].name

    private fun names(ids: List<Int>) = ids.joinToString { name(it) }.ifEmpty { "None" }

    private fun guide(plan: FrontDoor): FrontDoorGuide? {
        val total = plan.estimate ?: return null
        val carriers = names(plan.carriers)
        val predictors = listOf(cause) + (plan.carriers + plan.others).map(::name)
        val inputsText = predictors.dropLast(1).joinToString() + " and " + predictors.last()
        val rows =
            plan.carriers.mapIndexed { index, id ->
                val response = name(id)
                FrontDoorRow(
                    "$response ~ $cause",
                    "$cause (${rounded(plan.steps[index].fromCause)})",
                    "Predict $response from $cause.",
                )
            }
        val keep =
            plan.carriers.zip(plan.steps).joinToString { (id, step) ->
                "${name(id)} (${rounded(step.toOutcome)})"
            }
        val method =
            if (plan.carriers.size == 1) {
                "Multiply the two coefficients."
            } else {
                "For each intermediate variable, multiply the two coefficients. Add the products."
            }
        return FrontDoorGuide(
            "The graph predicts a total effect of ${rounded(total)} SD through $carriers.",
            rows +
                FrontDoorRow(
                    "$outcome ~ ${predictors.joinToString(" + ")}",
                    keep,
                    "Predict $outcome from $inputsText.",
                ),
            "$method The planner cannot give a sample size for this analysis.",
            "Check that every effect of $cause on $outcome passes through $carriers. " +
                "Check for missing causes that affect an intermediate variable and also $cause or $outcome.",
        )
    }

    private fun Double?.powerText() =
        when {
            this == null -> "Unavailable"
            this > 0.99995 && this < 1 -> ">99.99%"
            else -> String.format(Locale.US, "%.2f%%", 100 * this)
        }

    private fun Choice.sizeText() =
        when (noSize) {
            NoSize.BIASED -> "No recommendation"
            NoSize.IMPOSSIBLE -> "Unavailable"
            NoSize.NO_EFFECT -> if (coefficient == 0.0) "No effect" else "Effect too small"
            NoSize.OVER_LIMIT -> "Over 100,000"
            null -> peopleNeeded.toString()
        }

    private fun reason(fault: ChoiceFault): String {
        val v = name(fault.variable)
        val sources = fault.sources.joinToString(" and ") { name(it) }
        return when (fault.kind) {
            ChoiceFaultKind.REVERSED -> "$outcome affects $cause. Check the direction of the question."
            ChoiceFaultKind.COMMON_CAUSE -> "$v affects both $cause and $outcome. This path stays open."
            ChoiceFaultKind.MEDIATOR -> "Holding $v fixed blocks part of the effect."
            ChoiceFaultKind.RESULT -> "$v follows from $sources. Holding it fixed can bias the estimate."
            ChoiceFaultKind.COLLIDER -> "Holding $v fixed links $sources and opens a path that can cause bias."
            ChoiceFaultKind.MEDIATOR_RESULT -> "$v follows from $sources, which carries part of the effect."
        }
    }

    private fun Choice.reasonText() = faults.joinToString(" ", transform = ::reason).ifEmpty { "Valid" }

    val notice =
        buildList {
            analysis.impossible?.let {
                add("Less than 0.1% of the variance of ${name(it.variable)} remains unexplained. Check the effects.")
            }
            analysis.obstacle?.let {
                add("No measured adjustment works. ${reason(it)}")
                if (frontDoor != null) return@buildList
                if (analysis.effectArrows.isNotEmpty() && analysis.impossible == null) {
                    add("Another kind of analysis may work.")
                }
            }
            if (!analysis.current.isValid) {
                if (analysis.obstacle == null) add(analysis.current.reasonText())
                if (effect != null && estimate != effect) {
                    add("More people cannot remove this bias.")
                } else {
                    add("A larger study cannot rule out bias from this choice.")
                }
            } else if (analysis.current.noSize == NoSize.NO_EFFECT) {
                add("The effect is zero or too small for the planner to calculate a study size.")
            } else if (analysis.impossible == null) {
                add("This choice estimates the total effect of $cause on $outcome.")
            }
        }.joinToString(" ")

    val comparison =
        if (analysis.hasAllChoices) {
            "All ${analysis.choiceCount} choices"
        } else {
            "Partial list. Showing ${analysis.choices.size} of ${analysis.choiceCount} choices."
        }
    val choices =
        analysis.choices.map { choice ->
            checkCancelled()
            listOf(
                names(choice.adjusted),
                choice.coefficient?.let(::rounded) ?: "Unavailable",
                choice.power.powerText(),
                choice.sizeText(),
                choice.reasonText(),
            )
        }
    val remedies =
        analysis.remedies.map {
            val title =
                when {
                    it.isRandom -> "Assign $cause at random"
                    it.measured != null -> "Measure ${name(it.measured)}"
                    else -> "Measure all hidden variables"
                }
            val adjust = names(it.choice.adjusted)
            "$title. Adjust for $adjust. Power ${it.choice.power.powerText()}. People ${it.choice.sizeText()}."
        }
    val predictionCount =
        if (analysis.hasAllPredictions) {
            "${analysis.predictions.size} predicted independencies"
        } else {
            "First ${analysis.predictions.size} predicted independencies. Partial list."
        }
    val predictions =
        analysis.predictions.map {
            val condition = if (it.given.isEmpty()) "" else " when holding ${names(it.given)} fixed"
            "${name(it.first)} and ${name(it.second)} should be independent$condition."
        }

    // Match the short .NET report. Keep the current choice even when it is far down the list.
    private fun reportChoices(): List<List<String>> {
        val best = analysis.best?.adjusted
        val worse =
            analysis.choices
                .asSequence()
                .filter {
                    best != null && !it.isValid && it.adjusted.size == best.size + 1 && it.adjusted.containsAll(best)
                }.take(2)
                .toList()
        return choices.filterIndexed { index, _ ->
            val choice = analysis.choices[index]
            (index < 4 && choice.isValid) || choice.adjusted.isEmpty() || choice == analysis.current || choice in worse
        }
    }

    fun report(): Report =
        with(ReportWriter()) {
            heading(1, "Causal graph")
            table(
                listOf("Question", "Value"),
                listOf(
                    listOf("Cause", cause),
                    listOf("Outcome", outcome),
                    listOf("Adjust for", adjusted),
                    listOf("People", people),
                    listOf("Target power", target),
                    listOf("Test", "One-sided at 0.025"),
                ),
            )
            heading(2, "Result")
            paragraph(notice)
            if (frontDoor != null) {
                heading(2, "Front-door analysis")
                paragraph(frontDoor.result)
                paragraph("In each regression, predict the variable on the left from those on the right.")
                table(
                    listOf("Regression", "Coefficients to keep"),
                    frontDoor.rows.map { listOf(it.regression, it.keep) },
                )
                paragraph(frontDoor.method)
                paragraph(frontDoor.assumptions)
            } else if (effect != null) {
                paragraph("Total effect $effect SD. Estimate $estimate SD. Power $power.")
                table(listOf("Target power", "People needed"), listOf(listOf(target, size)))
            }
            heading(2, "Arrows")

            fun label(id: Int) = name(id) + if (graph[id].isMeasured) "" else " (unmeasured)"
            table(
                listOf("Cause", "Affects", "Effect (SD)"),
                graph.arrows.map {
                    listOf(label(it.from), label(it.to), entered(it.effect))
                },
            )
            heading(2, "Adjustments")
            val rows = reportChoices()
            paragraph("Showing ${rows.size} of ${analysis.choiceCount} choices, including the current adjustment.")
            table(listOf("Adjust for", "Estimate", "Power", "People", "Assessment"), rows)
            if (frontDoor != null && remedies.isNotEmpty()) heading(2, "Other ways to answer the question")
            remedies.forEach(::paragraph)
            heading(2, "Predictions")
            paragraph(predictionCount)
            predictions.forEach(::paragraph)
            finish()
        }

    fun code(): String =
        buildString {
            appendLine("import com.axiotypic.studydesigner.causal.*")
            appendLine()
            appendLine("fun main() {")
            appendLine("    val variables = listOf(")
            for (v in graph.variables) {
                appendLine("        GraphVariable(${v.id}, ${v.name.literal()}, ${v.isMeasured}, ${v.x}, ${v.y}),")
            }
            appendLine("    )")
            appendLine("    val arrows = listOf<GraphArrow>(")
            for (a in graph.arrows) appendLine("        GraphArrow(${a.from}, ${a.to}, ${a.effect}),")
            appendLine("    )")
            appendLine("    val study = CausalInputs(")
            appendLine("        CausalGraph(variables, arrows), ${inputs.cause}, ${inputs.outcome},")
            appendLine("        listOf(${inputs.adjusted.joinToString()}), ${inputs.people}, ${inputs.targetPercent},")
            appendLine("    )")
            appendLine("    val result = CausalAnalyst().analyze(study)")
            appendLine("    println(GraphPage(result).report().markdown)")
            appendLine("}")
        }
}
