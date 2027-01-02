package com.axiotypic.studydesigner.causal

import java.util.Collections

/** A study can be saved before the question is complete or its numbers are ready for analysis. */
class CausalInputs(
    val graph: CausalGraph = CausalGraph(),
    val cause: Int? = null,
    val outcome: Int? = null,
    adjusted: Collection<Int> = emptyList(),
    val people: Double? = 150.0,
    val targetPercent: Double? = 80.0,
) {
    val adjusted: List<Int> = Collections.unmodifiableList(adjusted.toSortedSet().toList())

    init {
        if (cause != null) graph[cause]
        if (outcome != null) graph[outcome]
        if (cause != null && cause == outcome) reject(GraphProblem.CAUSE_IS_OUTCOME)
        for (id in this.adjusted) {
            if (!graph[id].isMeasured || id == cause || id == outcome) reject(GraphProblem.CANNOT_ADJUST)
        }
        if (people != null && !people.isFinite()) reject(GraphProblem.NONFINITE_PEOPLE)
        if (targetPercent != null && !targetPercent.isFinite()) reject(GraphProblem.NONFINITE_TARGET)
    }

    val causeChoices get() = choices(cause, outcome)
    val outcomeChoices get() = choices(outcome, cause)

    // Keep a selection visible if it becomes unmeasured. Swapping roles only works for a complete question.
    private fun choices(
        selected: Int?,
        other: Int?,
    ) = graph.variables.filter { (it.isMeasured || it.id == selected) && (selected != null || it.id != other) }

    /** Fields the user needs to complete or correct, in the order shown by Study Designer. */
    val problems: List<String> get() =
        buildList {
            if (cause == null) add("cause")
            if (outcome == null) add("outcome")
            if (cause != null && !graph[cause].isMeasured) add("cause")
            if (outcome != null && !graph[outcome].isMeasured) add("outcome")
            if (people == null || people !in 20.0..100_000.0 || people % 1.0 != 0.0) add("people")
            if (targetPercent == null || targetPercent <= 2.5 || targetPercent > 99.9) add("targetPercent")
        }

    /** An analysis of the other study can be reused if only the positions changed. */
    fun hasSameResults(other: CausalInputs): Boolean =
        cause == other.cause && outcome == other.outcome && adjusted == other.adjusted &&
            people == other.people && targetPercent == other.targetPercent &&
            sameGraph(other.graph)

    private fun sameGraph(other: CausalGraph): Boolean {
        if (graph.dag === other.dag) return true
        if (graph.arrows != other.arrows || graph.variables.size != other.variables.size) return false
        return graph.variables.indices.all { index ->
            val a = graph.variables[index]
            val b = other.variables[index]
            a.id == b.id && a.name == b.name && a.isMeasured == b.isMeasured
        }
    }

    internal fun withGraph(next: CausalGraph): CausalInputs {
        val remaining = next.variables.associateBy { it.id }
        return CausalInputs(
            next,
            cause?.takeIf { it in remaining },
            outcome?.takeIf { it in remaining },
            adjusted.filter { remaining[it]?.isMeasured == true },
            people,
            targetPercent,
        )
    }
}
