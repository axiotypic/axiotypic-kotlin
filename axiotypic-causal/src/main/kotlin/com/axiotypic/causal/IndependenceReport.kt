package com.axiotypic.causal

import java.util.Collections

/** The graph implies that [first] and [second] are independent when [given] are held fixed. */
public class IndependenceStatement internal constructor(
    public val first: DagVariable,
    public val second: DagVariable,
    public val given: List<DagVariable>,
)

/** One statement per separable observed pair. [isComplete] is false only if more pairs were available. */
public class IndependenceReport internal constructor(
    statements: List<IndependenceStatement>,
    public val isComplete: Boolean,
) {
    public val statements: List<IndependenceStatement> = Collections.unmodifiableList(statements)
}

internal fun Dag.independencies(
    limit: Int,
    isCancelled: () -> Boolean,
): IndependenceReport {
    require(limit >= 0) { "The result limit cannot be negative." }
    checkCancellation(isCancelled)
    val observed =
        variables.filter {
            if (it.index % 256 == 0) checkCancellation(isCancelled)
            !it.isLatent
        }
    val statements = mutableListOf<IndependenceStatement>()
    val joinedTo = arrayOfNulls<DagVariable>(variables.size)
    val latent = mutableListOf<DagVariable>()
    val connected = BooleanArray(variables.size)
    var search: SeparatorSearch? = null

    for (i in 0 until observed.lastIndex) {
        val first = observed[i]

        // A path that goes up and then down through only latent variables stays open under
        // every observed conditioning set. Use the first endpoint as a mark unique to this pass.
        fun mark(neighbors: List<DagVariable>) {
            checkCancellation(isCancelled)
            neighbors.forEachIndexed { index, v ->
                if (index % 256 == 0) checkCancellation(isCancelled)
                if (v.isLatent && joinedTo[v.index] !== first) latent.add(v)
                joinedTo[v.index] = first
            }
        }
        latent.clear()
        mark(parents(first))
        var next = 0
        while (next < latent.size) mark(parents(latent[next++]))
        mark(children(first))
        next = 0
        while (next < latent.size) mark(children(latent[next++]))

        var traced = false
        for (j in i + 1..observed.lastIndex) {
            checkCancellation(isCancelled)
            val second = observed[j]
            if (joinedTo[second.index] === first) continue

            // The same up-then-down traversal through all variables finds every partner
            // connected without conditioning. The others already have the empty separator.
            if (!traced) {
                connected.fill(false)
                connected[first.index] = true
                markRelatives(connected, true, isCancelled)
                markRelatives(connected, false, isCancelled)
                traced = true
            }
            val pair =
                if (connected[second.index]) {
                    if (search == null) search = SeparatorSearch(this, isCancelled)
                    if (!search.canSeparate(first, second)) continue
                    search
                } else {
                    null
                }
            // One extra separable pair establishes truncation without solving for its smallest set.
            if (statements.size == limit) return IndependenceReport(statements, false)
            statements.add(IndependenceStatement(first, second, pair?.smallest() ?: emptyList()))
        }
    }
    checkCancellation(isCancelled)
    return IndependenceReport(statements, true)
}
