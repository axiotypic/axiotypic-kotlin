package com.axiotypic.causal

import java.util.Collections
import java.util.concurrent.CancellationException

internal fun checkCancellation(isCancelled: () -> Boolean) {
    if (isCancelled()) throw CancellationException("Graph search canceled.")
}

// Parents in reverse topological order, children in forward order. A single pass includes all generations.
internal fun Dag.markRelatives(
    marked: BooleanArray,
    ancestors: Boolean,
    isCancelled: () -> Boolean,
) {
    val order = if (ancestors) topologicalOrder.asReversed() else topologicalOrder
    for (v in order) {
        checkCancellation(isCancelled)
        if (!marked[v.index]) continue
        val neighbors = if (ancestors) parents(v) else children(v)
        neighbors.forEachIndexed { i, next ->
            if (i % 256 == 0) checkCancellation(isCancelled)
            marked[next.index] = true
        }
    }
}

// Minimal adjustments are minimal separators among the ancestors in the proper back-door graph.
// See van der Zander, Liśkiewicz and Textor, https://doi.org/10.1016/j.artint.2018.12.006.
internal class AdjustmentSearch(
    private val graph: Dag,
    private val treatment: DagVariable,
    private val outcome: DagVariable,
    forbidden: (DagVariable) -> Boolean,
    private val isCancelled: () -> Boolean,
) {
    private val count = graph.variables.size
    private val ancestors = BooleanArray(count)
    private val allowed = BooleanArray(count)
    private val required = BooleanArray(count)
    private val joined = BooleanArray(count)
    private val boundary = BooleanArray(count)
    private val fromOutcome = BooleanArray(count)
    private val queue = ArrayDeque<DagVariable>()

    init {
        ancestors[treatment.index] = true
        ancestors[outcome.index] = true
        graph.markRelatives(ancestors, true, isCancelled)
        for (v in graph.variables) {
            if (v.index % 256 == 0) checkCancellation(isCancelled)
            allowed[v.index] = ancestors[v.index] && v !== treatment && v !== outcome && !v.isLatent && !forbidden(v)
        }
    }

    fun exists(): Boolean {
        reach(treatment, allowed, boundary)
        checkCancellation(isCancelled)
        return !boundary[outcome.index]
    }

    // Split on the first member of the current cut omitted by another solution. All earlier
    // decisions must hold. This needs one stack, even if there are exponentially many solutions.
    fun enumerate(): Sequence<List<DagVariable>> =
        sequence {
            val decisions = ArrayDeque<Int>()
            while (true) {
                checkCancellation(isCancelled)
                if (closestCut()) {
                    val members =
                        graph.variables.filter {
                            if (it.index % 256 == 0) checkCancellation(isCancelled)
                            boundary[it.index]
                        }
                    yield(Collections.unmodifiableList(members))
                    for (v in members) {
                        checkCancellation(isCancelled)
                        if (!required[v.index]) {
                            required[v.index] = true
                            decisions.addLast(v.index)
                        }
                    }
                }
                while (decisions.isNotEmpty() && !required[decisions.last()]) {
                    checkCancellation(isCancelled)
                    allowed[decisions.removeLast()] = true
                }
                if (decisions.isEmpty()) break
                val next = decisions.last()
                required[next] = false
                allowed[next] = false
            }
        }

    // Stop at the first eligible variables, then keep only those reachable from the outcome
    // without crossing the others. If a required member drops out, no minimal completion uses it.
    private fun closestCut(): Boolean {
        if (!exists()) return false
        for (i in boundary.indices) {
            if (i % 256 == 0) checkCancellation(isCancelled)
            boundary[i] = boundary[i] && allowed[i]
        }
        reach(outcome, boundary, fromOutcome)
        for (i in boundary.indices) {
            if (i % 256 == 0) checkCancellation(isCancelled)
            boundary[i] = boundary[i] && fromOutcome[i]
            if (required[i] && !boundary[i]) return false
        }
        return true
    }

    // In the moral graph each child and its parents are all adjacent, even when the child is fixed.
    // Visit a family just once per search without storing every pair of parents.
    private fun reach(
        start: DagVariable,
        stop: BooleanArray,
        reached: BooleanArray,
    ) {
        reached.fill(false)
        joined.fill(false)

        fun visit(v: DagVariable) {
            if (!reached[v.index]) {
                reached[v.index] = true
                if (!stop[v.index]) queue.add(v)
            }
        }

        fun join(child: DagVariable) {
            if (ancestors[child.index] && !joined[child.index]) {
                joined[child.index] = true
                visit(child)
                graph.parents(child).forEachIndexed { i, parent ->
                    if (i % 256 == 0) checkCancellation(isCancelled)
                    visit(parent)
                }
            }
        }

        visit(start)
        while (queue.isNotEmpty()) {
            checkCancellation(isCancelled)
            val at = queue.removeFirst()
            join(at)
            graph.children(at).forEachIndexed { i, child ->
                if (i % 256 == 0) checkCancellation(isCancelled)
                join(child)
            }
        }
    }
}
