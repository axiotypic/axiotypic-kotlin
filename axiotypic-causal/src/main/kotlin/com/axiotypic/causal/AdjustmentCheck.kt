package com.axiotypic.causal

import java.util.Collections

/** What the graph says about a proposed adjustment or the question itself. */
public enum class AdjustmentCode {
    LATENT_ENDPOINT,
    LATENT_INPUT,
    NO_ADJUSTMENT_SET,
    OPEN_BACK_DOOR,
    OPENED_COLLIDER,
    BLOCKED_CAUSAL_PATH,
    OUTCOME_DESCENDANT,
    MEDIATOR_DESCENDANT,
    NO_CAUSAL_PATH,
    TREATMENT_DESCENDANT,
}

/**
 * One finding and the part of the graph that explains it.
 *
 * @property variables Inputs responsible for the finding. For an open back-door path these are observed
 *   variables on the path that could block it. Check the whole set again after any change.
 * @property trail An open trail, when the finding concerns a path that allows an association.
 */
public class AdjustmentDiagnostic internal constructor(
    private val graph: Dag,
    public val code: AdjustmentCode,
    variables: List<DagVariable>,
    public val trail: OpenTrail? = null,
    private val route: () -> List<DagVariable> = { emptyList() },
) {
    public val variables: List<DagVariable> = Collections.unmodifiableList(variables)

    /** Advice alone leaves an adjustment valid. */
    public val isAdvisory: Boolean
        get() = code == AdjustmentCode.NO_CAUSAL_PATH || code == AdjustmentCode.TREATMENT_DESCENDANT

    /** Variables in traversal order. Expand routes only when requested, as many can share the same prefix. */
    public val path: List<DagVariable> get() = trail?.variables ?: route()

    /** The same path in order, with each pair pointing from cause to effect as in the graph. */
    public val arrows: List<Pair<DagVariable, DagVariable>>
        get() = path.zipWithNext { a, b -> if (trail == null || a in graph.parents(b)) a to b else b to a }
}

/** A proposed set in declaration order, and the reasons for accepting or rejecting it. */
public class AdjustmentCheck internal constructor(
    public val variables: List<DagVariable>,
    diagnostics: List<AdjustmentDiagnostic>,
) {
    public val diagnostics: List<AdjustmentDiagnostic> = Collections.unmodifiableList(diagnostics)
    public val isValid: Boolean = diagnostics.all { it.isAdvisory }
}

/**
 * @property sets Each set is valid and has no valid proper subset. An empty set means no adjustment is needed.
 * @property hasAdjustmentSet Whether an observed solution exists, even when the requested limit was zero.
 * @property isComplete Whether the question is supported and the search returned every minimal set.
 */
public class AdjustmentSets internal constructor(
    sets: List<List<DagVariable>>,
    public val hasAdjustmentSet: Boolean,
    public val isComplete: Boolean,
    public val diagnostics: List<AdjustmentDiagnostic>,
) {
    public val sets: List<List<DagVariable>> = Collections.unmodifiableList(sets)
}
