package com.axiotypic.studydesigner.causal

import com.axiotypic.causal.DagVariable
import java.util.concurrent.CancellationException
import kotlin.math.abs
import kotlin.math.round

/** One analyst per worker. A move changes where to draw the graph, including any proposed remedies. */
class CausalAnalyst {
    private var last: CausalAnalysis? = null

    fun analyze(
        inputs: CausalInputs,
        isCancelled: () -> Boolean = { Thread.currentThread().isInterrupted },
    ): CausalAnalysis {
        require(inputs.problems.isEmpty()) { "Complete the question and study settings before comparing choices." }
        if (isCancelled()) throw CancellationException()
        val previous = last
        val result =
            if (previous != null && inputs.hasSameResults(previous.inputs)) {
                val remedies =
                    previous.remedies.map { remedy ->
                        val graph = remedy.inputs.graph
                        val moved =
                            graph.variables.map { variable ->
                                val position = inputs.graph[variable.id]
                                variable.copy(x = position.x, y = position.y)
                            }
                        remedy.copy(
                            inputs = remedy.inputs.withGraph(CausalGraph(moved, graph.arrows, inputs.graph.lines)),
                        )
                    }
                previous.copy(inputs = inputs, remedies = remedies)
            } else {
                Study(inputs, isCancelled).analyze()
            }
        if (isCancelled()) throw CancellationException()
        last = result
        return result
    }
}

// Sort stably. Ignore power differences below the precision used for ties by Study Designer.
private val ranking =
    compareByDescending<Choice> { it.isValid }
        .thenBy { it.peopleNeeded ?: Int.MAX_VALUE }
        .thenByDescending { if (it.isValid) round((it.power ?: 0.0) * 1e12) else 0.0 }
        .thenBy { it.adjusted.size }

private class Study(
    private val inputs: CausalInputs,
    private val isCancelled: () -> Boolean,
) {
    private val graph = inputs.graph
    private val dag = graph.dag
    private val cause = checkNotNull(inputs.cause)
    private val outcome = checkNotNull(inputs.outcome)
    private val byName = graph.variables.associate { it.name to it.id }

    private fun id(variable: DagVariable) = byName.getValue(variable.id)

    private fun variable(id: Int) = dag[graph[id].name]

    private val question = dag.totalEffect(variable(cause), variable(outcome))
    private val faults = AdjustmentFaults(graph, cause, outcome)
    private val model = LinearModel(graph)
    private val others = graph.variables.filter { it.id != cause && it.id != outcome }
    private val eligible = others.filter { it.isMeasured }.map { it.id }
    private val fromCause = dag.descendants(variable(cause)).map(::id) + cause
    private val toOutcome = dag.ancestors(variable(outcome)).map(::id) + outcome
    private val toCause = dag.ancestors(variable(cause)).map(::id)

    // If any adjustment works, measured ancestors of either endpoint, excluding effects of
    // the cause, also work. Otherwise this choice shows what even those variables cannot fix.
    private val measuredCauses = eligible.filter { (it in toCause || it in toOutcome) && it !in fromCause }

    fun analyze(): CausalAnalysis {
        val count = 1 shl eligible.size
        val current = eligible.filter { it in inputs.adjusted }
        val sets =
            if (eligible.size <= 10) {
                (0 until count).map { mask -> eligible.filterIndexed { bit, _ -> mask and (1 shl bit) != 0 } }
            } else {
                (eligible.map { listOf(it) } + listOf(emptyList(), current) + candidates()).distinct()
            }
        val choices = sets.map(::compare).sortedWith(ranking)
        val hasAnswer = question.hasAdjustmentSet()
        val obstacle =
            if (hasAnswer) {
                null
            } else {
                val problems = choices.first { it.adjusted == measuredCauses }.faults
                (problems.firstOrNull { it.fix == null } ?: problems.first()).copy(fix = null)
            }
        val predictions = dag.impliedIndependencies(100, isCancelled)
        return CausalAnalysis(
            inputs = inputs,
            impossible = model.impossible,
            effect = if (model.impossible == null) model.effect(cause, outcome) else null,
            effectArrows = graph.arrows.filter { it.from in fromCause && it.to in toOutcome },
            current = choices.first { it.adjusted == current },
            choices = choices,
            choiceCount = count,
            obstacle = obstacle,
            remedies = if (hasAnswer) emptyList() else remedies(),
            predictions =
                predictions.statements.map {
                    Prediction(id(it.first), id(it.second), it.given.map(::id))
                },
            hasAllPredictions = predictions.isComplete,
            frontDoor = if (hasAnswer) null else frontDoor(),
        )
    }

    private fun frontDoor(): FrontDoor? {
        val found = question.findFrontDoorSet().formula?.variables ?: return null
        // As in .NET, try subsets of the returned set in order of size, then by mask.
        // The editor allows at most 13 variables besides the two endpoints.
        val ids =
            (1 until (1 shl found.size))
                .sortedBy { it.countOneBits() }
                .asSequence()
                .map { mask ->
                    if (isCancelled()) throw CancellationException()
                    found.filterIndexed { i, _ -> mask and (1 shl i) != 0 }
                }.first { question.checkFrontDoor(it).hasFormula }
                .map(::id)
        val (carriers, others) = ids.partition { it in fromCause }
        if (model.impossible != null) return FrontDoor(carriers, others, emptyList())

        // Regress each carrier on the cause alone. In the joint outcome regression, read
        // each carrier's coefficient while holding the cause and all other members fixed.
        val steps =
            carriers.map { carrier ->
                FrontDoorStep(
                    model.regress(cause, carrier, emptyList()).coefficient,
                    model.regress(carrier, outcome, listOf(cause) + (ids - carrier)).coefficient,
                )
            }
        return FrontDoor(carriers, others, steps)
    }

    private fun candidates(): List<List<Int>> =
        buildList {
            val minimal = question.minimalAdjustmentSets(50, isCancelled)
            for (set in minimal.sets) add(set.map(::id))
            question.optimalAdjustmentSet()?.let { add(it.map(::id)) }
            add(measuredCauses)
        }

    private fun compare(adjusted: List<Int>): Choice {
        if (isCancelled()) throw CancellationException()
        val check = question.checkAdjustment(adjusted.map(::variable))
        val reasons = faults.explain(check)
        if (model.impossible != null) return Choice(adjusted, reasons)
        val regression = model.regress(cause, outcome, adjusted)
        val test = RegressionTestPlan(regression, adjusted.size)
        val power = test.power(checkNotNull(inputs.people).toInt())
        val size =
            if (check.isValid && abs(regression.coefficient) > SMALLEST_EFFECT) {
                test.findSize(checkNotNull(inputs.targetPercent) / 100)
            } else {
                null
            }
        return Choice(adjusted, reasons, regression.coefficient, regression.spread, power, size)
    }

    private fun remedies(): List<Remedy> =
        buildList {
            val hidden = others.filterNot { it.isMeasured }
            for (v in hidden) {
                val measured = graph.replace(v.copy(isMeasured = true))
                tryChange(measured, v.id, false)?.let(::add)
            }
            if (isEmpty() && hidden.size > 1) {
                val measured = graph.edited(variables = graph.variables.map { it.copy(isMeasured = true) })
                tryChange(measured, null, false)?.let(::add)
            }
            if (model.impossible == null) {
                model.randomize(cause)?.let { tryChange(it, null, true) }?.let(::add)
            }
        }

    private fun tryChange(
        changed: CausalGraph,
        measured: Int?,
        random: Boolean,
    ): Remedy? {
        val study = Study(inputs.withGraph(changed), isCancelled)
        val best =
            study
                .candidates()
                .distinct()
                .map(study::compare)
                .minWith(ranking)
        if (!best.isValid) return null
        val proposed = CausalInputs(changed, cause, outcome, best.adjusted, inputs.people, inputs.targetPercent)
        return Remedy(measured, random, proposed, best)
    }
}
