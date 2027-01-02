package com.axiotypic.causal

import java.util.Collections

/** Why the graph did not give a front-door formula. */
public enum class FrontDoorCode {
    LATENT_ENDPOINT,
    LATENT_INPUT,
    NO_CAUSAL_PATH,
    UNINTERCEPTED_CAUSAL_PATH,
    TREATMENT_BACK_DOOR,
    OUTCOME_BACK_DOOR,
    NO_FRONT_DOOR_SET,
}

/** The member or endpoints responsible for a finding, with one path in traversal order where applicable. */
public class FrontDoorDiagnostic internal constructor(
    graph: Dag,
    public val code: FrontDoorCode,
    variables: List<DagVariable>,
    path: List<DagVariable> = emptyList(),
) {
    public val variables: List<DagVariable> = Collections.unmodifiableList(variables)
    public val path: List<DagVariable> = Collections.unmodifiableList(path)

    /** Arrows follow the path in order but point from parent to child even on a backward step. */
    public val arrows: List<Pair<DagVariable, DagVariable>> by lazy {
        Collections.unmodifiableList(path.zipWithNext { a, b -> if (a in graph.parents(b)) a to b else b to a })
    }
}

/**
 * Average the outcome over the population distribution of treatment for each joint value of
 * [variables], then average over those values at the chosen treatment. The graph alone cannot
 * check that the data contain all the combinations the formula requires.
 */
public class FrontDoorFormula internal constructor(
    public val question: TotalEffectQuestion,
    public val variables: List<DagVariable>,
) {
    /** Here m is a joint value of the front-door set and t' ranges over treatment levels. */
    public val expression: String = "P(y | do(t)) = sum over m of P(m | t) * sum over t' of P(y | m, t') P(t')"
    public val supportRequirement: String =
        "Each treatment level must occur with each joint value of the front-door set that the formula uses."
}

/** The checked set in declaration order, or an empty list on a failed search. */
public class FrontDoorCheck internal constructor(
    public val question: TotalEffectQuestion,
    variables: List<DagVariable>,
    diagnostics: List<FrontDoorDiagnostic>,
) {
    public val variables: List<DagVariable> = Collections.unmodifiableList(variables)
    public val diagnostics: List<FrontDoorDiagnostic> = Collections.unmodifiableList(diagnostics)
    public val hasFormula: Boolean = diagnostics.isEmpty()
    public val formula: FrontDoorFormula? = if (hasFormula) FrontDoorFormula(question, this.variables) else null
}
