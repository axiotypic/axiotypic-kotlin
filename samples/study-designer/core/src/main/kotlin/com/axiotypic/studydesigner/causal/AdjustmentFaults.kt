package com.axiotypic.studydesigner.causal

import com.axiotypic.causal.AdjustmentCheck
import com.axiotypic.causal.AdjustmentCode
import com.axiotypic.causal.AdjustmentDiagnostic
import com.axiotypic.causal.DagVariable

/** Translate the graph library's findings into the variables and arrows the editor can highlight. */
internal class AdjustmentFaults(
    private val graph: CausalGraph,
    private val cause: Int,
    private val outcome: Int,
) {
    private val ids = graph.variables.associate { it.name to it.id }

    private fun id(variable: DagVariable) = ids.getValue(variable.id)

    // A result of the outcome may also be reachable from the cause by a separate path.
    private val withoutOutcome =
        buildSet<Int> {
            add(cause)
            for (variable in graph.dag.topologicalOrder) {
                if (id(variable) != outcome && graph.dag.parents(variable).any { id(it) in this }) add(id(variable))
            }
        }

    fun explain(check: AdjustmentCheck): List<ChoiceFault> {
        val faults = mutableListOf<ChoiceFault>()
        for (finding in check.diagnostics) {
            if (finding.isAdvisory) continue
            val fault = describe(finding)
            val result = faults.indexOfFirst { it.kind == ChoiceFaultKind.RESULT && it.variable == fault.variable }
            if (result < 0) {
                faults.add(fault)
            } else if (fault.kind == ChoiceFaultKind.COLLIDER) {
                // The collider finding gives the full open path for the same variable.
                faults[result] = faults[result].copy(arrows = fault.arrows)
            }
        }
        return faults.sortedBy { it.kind }
    }

    private fun describe(finding: AdjustmentDiagnostic): ChoiceFault {
        val variables = finding.variables.map(::id)
        val arrows = finding.arrows.map { (from, to) -> graph.arrow(id(from), id(to)) }

        fun remove(
            kind: ChoiceFaultKind,
            sources: List<Int> = emptyList(),
        ) = ChoiceFault(kind, variables.first(), sources, arrows, variables.first())

        return when (finding.code) {
            AdjustmentCode.OPEN_BACK_DOOR -> {
                val source = finding.path.map(::id).first { v -> arrows.none { it.to == v } }
                val kind = if (source == outcome) ChoiceFaultKind.REVERSED else ChoiceFaultKind.COMMON_CAUSE
                val block = if (source in variables) source else variables.firstOrNull()
                ChoiceFault(kind, source, emptyList(), arrows, block)
            }

            AdjustmentCode.BLOCKED_CAUSAL_PATH -> {
                remove(ChoiceFaultKind.MEDIATOR)
            }

            AdjustmentCode.OUTCOME_DESCENDANT -> {
                val sources = if (variables.first() in withoutOutcome) listOf(cause, outcome) else listOf(outcome)
                remove(ChoiceFaultKind.RESULT, sources)
            }

            AdjustmentCode.MEDIATOR_DESCENDANT -> {
                remove(ChoiceFaultKind.MEDIATOR_RESULT, listOf(id(finding.path.first())))
            }

            AdjustmentCode.OPENED_COLLIDER -> {
                val trail = checkNotNull(finding.trail)
                // Adjustments follow declaration order. Colliders follow the path.
                val adjusted = finding.variables.first()
                val collider = trail.colliders.first { it == adjusted || graph.dag.canReach(it, adjusted) }
                val i = trail.variables.indexOf(collider)
                remove(ChoiceFaultKind.COLLIDER, listOf(id(trail.variables[i - 1]), id(trail.variables[i + 1])))
            }

            else -> {
                error("Only measured variables outside a complete question can be adjusted for.")
            }
        }
    }
}
