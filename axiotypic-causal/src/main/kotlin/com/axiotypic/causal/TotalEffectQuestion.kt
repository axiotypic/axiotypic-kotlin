package com.axiotypic.causal

import java.util.Collections

/**
 * Estimate the effect of [treatment] on [outcome] through all directed paths. Use [Dag.totalEffect] to ask
 * the question once and check several sets against the same graph. No fitted coefficients enter the checks.
 */
public class TotalEffectQuestion internal constructor(
    public val graph: Dag,
    public val treatment: DagVariable,
    public val outcome: DagVariable,
) {
    private val fromTreatment = Routes(graph, listOf(treatment), graph::children)
    private val toOutcome = Routes(graph, listOf(outcome), graph::parents)
    private val backDoor = graph.withoutCausalArrows(treatment, toOutcome)
    private val hasPath = treatment in toOutcome

    // Without a directed path, a descendant of the outcome may be needed to block a path in reverse.
    private val fromOutcome = Routes(graph, if (hasPath) listOf(outcome) else emptyList(), graph::children)
    private val fromMediator = Routes(graph, graph.variables.filter(::isMediator), graph::children)

    /** Both endpoints must be observed. That alone does not guarantee a solution. */
    public val isSupported: Boolean = !treatment.isLatent && !outcome.isLatent

    public val diagnostics: List<AdjustmentDiagnostic> =
        buildList {
            if (isSupported && !hasPath) {
                add(AdjustmentDiagnostic(graph, AdjustmentCode.NO_CAUSAL_PATH, listOf(treatment, outcome)))
            }
            for (v in listOf(treatment, outcome)) {
                if (v.isLatent) add(AdjustmentDiagnostic(graph, AdjustmentCode.LATENT_ENDPOINT, listOf(v)))
            }
        }

    private fun isMediator(v: DagVariable) = v !== treatment && v !== outcome && v in fromTreatment && v in toOutcome

    private fun forbidden(v: DagVariable) = v in fromOutcome || v in fromMediator

    /**
     * Check whether [mediators] identify the total effect by the front-door rule.
     * Repeated inputs count once. An endpoint or a variable from another graph is an argument error.
     */
    public fun checkFrontDoor(mediators: Iterable<DagVariable> = emptyList()): FrontDoorCheck =
        FrontDoorSearch(this, toOutcome).check(graph.readSet(treatment, outcome, mediators))

    /** Find one observed front-door set in linear time. The set need not be the smallest. */
    public fun findFrontDoorSet(): FrontDoorCheck = FrontDoorSearch(this, toOutcome).find()

    /**
     * Check the entire set, including any collider paths it opens. Repeated variables count once.
     * A latent input is a finding. An endpoint or a variable outside this graph is an argument error.
     */
    public fun checkAdjustment(adjustment: Iterable<DagVariable> = emptyList()): AdjustmentCheck {
        val set = graph.readSet(treatment, outcome, adjustment)
        if (!isSupported) return AdjustmentCheck(set, diagnostics)
        val findings = diagnostics.toMutableList()
        val descendants = mutableListOf<DagVariable>()
        for (v in set) {
            fun report(
                code: AdjustmentCode,
                route: () -> List<DagVariable> = { emptyList() },
            ) {
                findings.add(AdjustmentDiagnostic(graph, code, listOf(v), route = route))
            }
            when {
                v.isLatent -> {
                    report(AdjustmentCode.LATENT_INPUT)
                }

                isMediator(v) -> {
                    report(AdjustmentCode.BLOCKED_CAUSAL_PATH) {
                        fromTreatment.pathFrom(v).asReversed() + toOutcome.pathFrom(v).drop(1)
                    }
                }

                v in fromOutcome -> {
                    report(AdjustmentCode.OUTCOME_DESCENDANT) { fromOutcome.pathFrom(v).asReversed() }
                }

                v in fromMediator -> {
                    report(AdjustmentCode.MEDIATOR_DESCENDANT) { fromMediator.pathFrom(v).asReversed() }
                }

                v in fromTreatment -> {
                    descendants.add(v)
                }
            }
        }

        // An open path without a collider and a path opened by conditioning call for different remedies.
        val witness = backDoor.findTrail(treatment, outcome, set)
        var collider = witness?.takeIf { it.colliders.isNotEmpty() }
        val direct =
            when {
                collider == null -> witness
                else -> backDoor.findTrail(treatment, outcome, set, allowColliders = false)
            }
        if (direct != null) {
            val blockers =
                direct.variables.filter { v ->
                    v !== treatment && v !== outcome && !v.isLatent && !forbidden(v)
                }
            findings.add(AdjustmentDiagnostic(graph, AdjustmentCode.OPEN_BACK_DOOR, blockers, direct))
        }

        // A forbidden input can also open a collider on an arrow hidden in the back-door graph.
        // Check all such openings when another descendant might deserve advice instead.
        val activators = if (descendants.isNotEmpty() && set.size > 1) BooleanArray(graph.variables.size) else null
        if (set.isNotEmpty() && (witness != null || set.any(::forbidden)) && (collider == null || activators != null)) {
            val opened = graph.colliderTrail(treatment, outcome, set, activators)
            if (collider == null) collider = opened
        }
        if (collider != null) {
            val openedBy = Routes(graph, collider.colliders, graph::children)
            findings.add(
                AdjustmentDiagnostic(graph, AdjustmentCode.OPENED_COLLIDER, set.filter { it in openedBy }, collider),
            )
        }
        for (v in descendants) {
            if (collider == null || activators?.get(v.index) == false) {
                findings.add(AdjustmentDiagnostic(graph, AdjustmentCode.TREATMENT_DESCENDANT, listOf(v)))
            }
        }
        return AdjustmentCheck(set, findings)
    }

    /** Whether any observed adjustment set works, including the empty set. */
    public fun hasAdjustmentSet(): Boolean = isSupported && search { false }.exists()

    /** One minimal set in declaration order, or null if no observed set works. */
    public fun findAdjustmentSet(): List<DagVariable>? =
        if (isSupported) search { false }.enumerate().firstOrNull() else null

    /**
     * List at most [limit] minimal sets. A zero limit checks existence. A negative limit is invalid.
     * Cancellation throws [java.util.concurrent.CancellationException] without returning a partial list.
     */
    public fun minimalAdjustmentSets(
        limit: Int,
        isCancelled: () -> Boolean = { Thread.currentThread().isInterrupted },
    ): AdjustmentSets {
        require(limit >= 0) { "The result limit cannot be negative." }
        checkCancellation(isCancelled)
        if (!isSupported) return AdjustmentSets(emptyList(), false, false, diagnostics)
        val search = search(isCancelled)
        val sets = mutableListOf<List<DagVariable>>()
        if (limit == 0) {
            if (search.exists()) return AdjustmentSets(sets, true, false, diagnostics)
        } else {
            for (set in search.enumerate()) {
                checkCancellation(isCancelled)
                if (sets.size == limit) return AdjustmentSets(sets, true, false, diagnostics)
                sets.add(set)
            }
        }
        checkCancellation(isCancelled)
        val report =
            if (sets.isEmpty()) {
                diagnostics + AdjustmentDiagnostic(graph, AdjustmentCode.NO_ADJUSTMENT_SET, listOf(treatment, outcome))
            } else {
                diagnostics
            }
        return AdjustmentSets(sets, sets.isNotEmpty(), true, Collections.unmodifiableList(report))
    }

    private fun search(isCancelled: () -> Boolean) =
        AdjustmentSearch(backDoor, treatment, outcome, ::forbidden, isCancelled)

    /**
     * Parents of the outcome and mediators, excluding the treatment and forbidden variables. This choice
     * minimizes large-sample variance for least squares in a fully observed linear model. Return null if
     * there is no causal path or the required variables cannot all be observed.
     */
    public fun optimalAdjustmentSet(): List<DagVariable>? {
        if (!isSupported || !hasPath) return null
        val parents =
            graph.variables
                .asSequence()
                .filter { it === outcome || isMediator(it) }
                .flatMap { graph.parents(it) }
                .filter { it !== treatment && !forbidden(it) }
        val check = checkAdjustment(parents.asIterable())
        return check.variables.takeIf { check.isValid }
    }
}
