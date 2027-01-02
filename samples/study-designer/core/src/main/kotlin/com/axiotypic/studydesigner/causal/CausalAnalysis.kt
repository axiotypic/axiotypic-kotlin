package com.axiotypic.studydesigner.causal

import kotlin.math.abs

/** All references to graph variables use their stable IDs, even when the declaration order differs. */
data class VarianceProblem(
    val variable: Int,
    val explained: Double,
)

enum class ChoiceFaultKind { REVERSED, COMMON_CAUSE, MEDIATOR, RESULT, COLLIDER, MEDIATOR_RESULT }

/** [fix] is one variable to add or remove before checking the whole choice again. */
data class ChoiceFault(
    val kind: ChoiceFaultKind,
    val variable: Int,
    val sources: List<Int>,
    val arrows: List<GraphArrow>,
    val fix: Int?,
)

enum class NoSize { IMPOSSIBLE, BIASED, NO_EFFECT, OVER_LIMIT }

internal const val SMALLEST_EFFECT = 1e-9

/**
 * [coefficient] is what this regression would estimate in a very large study. It can differ from
 * the total effect. [power] concerns that coefficient, even for an invalid choice.
 */
data class Choice(
    val adjusted: List<Int>,
    val faults: List<ChoiceFault>,
    val coefficient: Double? = null,
    val spread: Double? = null,
    val power: Double? = null,
    val peopleNeeded: Int? = null,
) {
    val isValid get() = faults.isEmpty()
    val noSize: NoSize? get() =
        when {
            coefficient == null -> NoSize.IMPOSSIBLE
            !isValid -> NoSize.BIASED
            abs(coefficient) <= SMALLEST_EFFECT -> NoSize.NO_EFFECT
            peopleNeeded == null -> NoSize.OVER_LIMIT
            else -> null
        }
}

/** A predicted independence of two variables after holding [given] fixed. */
data class Prediction(
    val first: Int,
    val second: Int,
    val given: List<Int>,
)

/** Measure [measured], measure every hidden variable if null, or randomly assign the cause if [isRandom]. */
data class Remedy(
    val measured: Int?,
    val isRandom: Boolean,
    val inputs: CausalInputs,
    val choice: Choice,
)

/** The two regression coefficients to multiply for one variable that carries the effect. */
data class FrontDoorStep(
    val fromCause: Double,
    val toOutcome: Double,
)

/** [others] enter the outcome regression alongside the cause and all [carriers]. */
data class FrontDoor(
    val carriers: List<Int>,
    val others: List<Int>,
    val steps: List<FrontDoorStep>,
) {
    /** No coefficients are available when the graph implies impossible variances. */
    val estimate: Double? = if (steps.isEmpty()) null else steps.sumOf { it.fromCause * it.toOutcome }
}

/** [effect] sums the directed paths. A missing [effect] leaves the structural checks available. */
data class CausalAnalysis(
    val inputs: CausalInputs,
    val impossible: VarianceProblem?,
    val effect: Double?,
    val effectArrows: List<GraphArrow>,
    val current: Choice,
    val choices: List<Choice>,
    val choiceCount: Int,
    val obstacle: ChoiceFault?,
    val remedies: List<Remedy>,
    val predictions: List<Prediction>,
    val hasAllPredictions: Boolean,
    val frontDoor: FrontDoor?,
) {
    /** Whether adjustment works. A front-door analysis is a separate option. */
    val hasAnswer get() = obstacle == null
    val hasAllChoices get() = choices.size == choiceCount
    val best get() = choices.firstOrNull { it.isValid }
    val mainFault get() = obstacle ?: current.faults.firstOrNull()
}
