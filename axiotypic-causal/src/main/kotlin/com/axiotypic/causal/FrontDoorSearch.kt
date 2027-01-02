package com.axiotypic.causal

internal class FrontDoorSearch(
    private val question: TotalEffectQuestion,
    private val toOutcome: Routes,
) {
    private val graph = question.graph
    private val treatment = question.treatment
    private val outcome = question.outcome
    private val endpoints = listOf(treatment, outcome)

    // Without conditioning, a back door goes up to an ancestor of treatment and then down
    // without passing through treatment again. Keep both halves for an explanation.
    private val toTreatment = Routes(graph, listOf(treatment), graph::parents)
    private val causes = graph.variables.filter { it !== treatment && it in toTreatment }
    private val toCause = Routes(graph, causes) { if (it === treatment) emptyList() else graph.children(it) }

    fun check(set: List<DagVariable>): FrontDoorCheck {
        val findings = mutableListOf<FrontDoorDiagnostic>()
        for (v in endpoints.filter { it.isLatent }) {
            findings.add(FrontDoorDiagnostic(graph, FrontDoorCode.LATENT_ENDPOINT, listOf(v)))
        }
        for (v in set.filter { it.isLatent }) {
            findings.add(FrontDoorDiagnostic(graph, FrontDoorCode.LATENT_INPUT, listOf(v)))
        }
        if (question.isSupported && treatment !in toOutcome) {
            findings.add(FrontDoorDiagnostic(graph, FrontDoorCode.NO_CAUSAL_PATH, endpoints))
        }
        if (!question.isSupported || treatment !in toOutcome) return FrontDoorCheck(question, set, findings)

        // Every directed path from treatment to outcome must meet the set.
        val member = BooleanArray(graph.variables.size)
        for (v in set) member[v.index] = true
        val bypass = Routes(graph, listOf(treatment)) { if (member[it.index]) emptyList() else graph.children(it) }
        if (outcome in bypass) {
            val path = bypass.pathFrom(outcome).asReversed()
            findings.add(FrontDoorDiagnostic(graph, FrontDoorCode.UNINTERCEPTED_CAUSAL_PATH, endpoints, path))
        }

        // No open back door may connect treatment to a member.
        set.firstOrNull { it in toCause }?.let { v ->
            val branch = toCause.pathFrom(v)
            val path = toTreatment.pathFrom(branch.last()).asReversed() + branch.asReversed().drop(1)
            findings.add(FrontDoorDiagnostic(graph, FrontDoorCode.TREATMENT_BACK_DOOR, listOf(v), path))
        }

        // Holding treatment fixed must block every back door from the set to outcome.
        val towardGiven = Routes(graph, listOf(treatment)) { if (member[it.index]) emptyList() else graph.parents(it) }
        graph.findTrail(set, outcome, towardGiven, cut = member)?.let { trail ->
            val start = trail.variables.first()
            findings.add(FrontDoorDiagnostic(graph, FrontDoorCode.OUTCOME_BACK_DOOR, listOf(start), trail.variables))
        }
        return FrontDoorCheck(question, set, findings)
    }

    // Algorithms 1 and 2 of Wienöbst et al. (2024), https://doi.org/10.1609/aaai.v38i18.30043
    fun find(): FrontDoorCheck {
        if (!question.isSupported || treatment !in toOutcome) return check(emptyList())
        val allowed =
            BooleanArray(graph.variables.size) { i ->
                val v = graph.variables[i]
                !v.isLatent && v !in endpoints && v in toOutcome && v !in toCause
            }
        excludeOutcomeBackDoors(allowed)
        val result = check(graph.variables.filter { allowed[it.index] })
        if (result.hasFormula) return result

        // Every possible member on a causal path was considered. A bypass now rules out all sets.
        val missed = result.diagnostics.single { it.code == FrontDoorCode.UNINTERCEPTED_CAUSAL_PATH }
        val failure = FrontDoorDiagnostic(graph, FrontDoorCode.NO_FRONT_DOOR_SET, endpoints, missed.path)
        return FrontDoorCheck(question, emptyList(), listOf(failure))
    }

    private fun excludeOutcomeBackDoors(allowed: BooleanArray) {
        // Trace paths backward from outcome. A candidate cuts its outgoing arrows, so wait
        // there until another path reaches it from a parent and disqualifies it. Then resume.
        val upstream = BooleanArray(allowed.size)
        val downstream = BooleanArray(allowed.size)
        val queue = ArrayDeque<Pair<DagVariable, Boolean>>()
        upstream[outcome.index] = true
        queue.add(outcome to true)
        while (queue.isNotEmpty()) {
            val (v, visitParents) = queue.removeFirst()
            if (v === treatment) continue
            if (visitParents) {
                for (parent in graph.parents(v)) {
                    if (upstream[parent.index]) continue
                    upstream[parent.index] = true
                    if (!allowed[parent.index]) queue.add(parent to true)
                }
            }
            for (child in graph.children(v)) {
                val i = child.index
                if (downstream[i]) continue
                downstream[i] = true
                queue.add(child to (allowed[i] && upstream[i]))
                allowed[i] = false
            }
        }
    }
}
