package com.axiotypic.causal

import java.util.Collections

/**
 * A directed acyclic graph. An arrow goes from a proposed cause to a direct effect.
 * Queries take the variables declared by this graph's builder. A query with two endpoints needs distinct variables.
 */
public class Dag {
    /** Includes isolated and unmeasured variables in declaration order. */
    public val variables: List<DagVariable>
    private val byId: Map<String, DagVariable>
    private val incoming: List<List<DagVariable>>
    private val outgoing: List<List<DagVariable>>

    /** Each cause precedes its effects. Roots enter the queue in declaration order. */
    public val topologicalOrder: List<DagVariable>

    internal constructor(declared: List<DagVariable>, arrows: Collection<Arrow>) {
        variables = Collections.unmodifiableList(declared.toList())
        byId = variables.associateBy { it.id }
        val parents = List(variables.size) { mutableListOf<DagVariable>() }
        val children = List(variables.size) { mutableListOf<DagVariable>() }
        for ((from, to) in arrows) {
            parents[to].add(variables[from])
            children[from].add(variables[to])
        }
        incoming = parents.map { Collections.unmodifiableList(it) }
        outgoing = children.map { Collections.unmodifiableList(it) }
        topologicalOrder = order()
    }

    // Hide just the first arrow of each directed path from treatment to outcome. Removing arrows
    // preserves the topological order. Share all the lists that do not change with the original.
    private constructor(graph: Dag, treatment: DagVariable, toOutcome: Routes) {
        variables = graph.variables
        byId = graph.byId
        topologicalOrder = graph.topologicalOrder
        incoming = graph.incoming.toMutableList()
        outgoing = graph.outgoing.toMutableList()
        val children = graph.children(treatment)
        for (child in children) {
            if (child in toOutcome) incoming[child.index] = graph.parents(child).filterNot { it === treatment }
        }
        outgoing[treatment.index] = children.filterNot { it in toOutcome }
    }

    internal fun withoutCausalArrows(
        treatment: DagVariable,
        toOutcome: Routes,
    ): Dag = if (treatment in toOutcome) Dag(this, treatment, toOutcome) else this

    /** Looks up a case-sensitive ID, or throws [NoSuchElementException] if it is absent. */
    public operator fun get(id: String): DagVariable =
        byId[id] ?: throw NoSuchElementException("The graph has no variable with this ID. IDs are case sensitive.")

    /** Returns null for an unknown ID. */
    public fun variableOrNull(id: String): DagVariable? = byId[id]

    /** Direct causes, in arrow declaration order. */
    public fun parents(variable: DagVariable): List<DagVariable> {
        variable.checkMembership(variables)
        return incoming[variable.index]
    }

    /** Direct effects, in arrow declaration order. */
    public fun children(variable: DagVariable): List<DagVariable> {
        variable.checkMembership(variables)
        return outgoing[variable.index]
    }

    /** Variables that can reach [variable] by following arrows, nearest first. */
    public fun ancestors(variable: DagVariable): List<DagVariable> = relatives(variable, incoming).toList()

    /** Variables reachable from [variable] by following arrows, nearest first. */
    public fun descendants(variable: DagVariable): List<DagVariable> = relatives(variable, outgoing).toList()

    /** Whether a path leads from [first] to [second] in the direction of the arrows. */
    public fun canReach(
        first: DagVariable,
        second: DagVariable,
    ): Boolean {
        checkEndpoints(first, second)
        return second in relatives(first, outgoing)
    }

    /** Which observed variables can a study hold fixed to estimate all direct and indirect effects? */
    public fun totalEffect(
        treatment: DagVariable,
        outcome: DagVariable,
    ): TotalEffectQuestion {
        checkEndpoints(treatment, outcome)
        return TotalEffectQuestion(this, treatment, outcome)
    }

    /**
     * Whether the graph implies independence of the endpoints given the other variables in [given].
     * This graph query allows latent variables, even though a study cannot adjust for them.
     */
    public fun isDSeparated(
        first: DagVariable,
        second: DagVariable,
        given: Iterable<DagVariable> = emptyList(),
    ): Boolean = openTrail(first, second, given) == null

    /** One open trail between the endpoints given [given], or null if all trails are blocked. */
    public fun openTrail(
        first: DagVariable,
        second: DagVariable,
        given: Iterable<DagVariable> = emptyList(),
    ): OpenTrail? {
        checkEndpoints(first, second)
        return findTrail(first, second, readSet(first, second, given))
    }

    /**
     * Return up to [limit] pairs of observed variables with a smallest observed set that separates them.
     * Declaration order breaks ties. A negative limit is invalid. Cancellation throws
     * [java.util.concurrent.CancellationException] without returning partial results.
     */
    public fun impliedIndependencies(
        limit: Int,
        isCancelled: () -> Boolean = { Thread.currentThread().isInterrupted },
    ): IndependenceReport = independencies(limit, isCancelled)

    /**
     * At most [limit] paths, including both endpoints. A path can follow arrows in either direction but cannot
     * visit a variable twice. Search parents before children, each in arrow declaration order. There can be
     * exponentially many paths, so the search is lazy and requires a nonnegative limit.
     */
    public fun simplePaths(
        first: DagVariable,
        second: DagVariable,
        limit: Int,
    ): Sequence<List<DagVariable>> {
        checkEndpoints(first, second)
        require(limit >= 0) { "The path limit cannot be negative." }
        return paths(first, second).take(limit)
    }

    private fun checkEndpoints(
        first: DagVariable,
        second: DagVariable,
    ) {
        first.checkMembership(variables)
        second.checkMembership(variables)
        require(first !== second) { "The endpoints must be distinct." }
    }

    private fun order(): List<DagVariable> {
        val remaining = IntArray(variables.size) { incoming[it].size }
        val sorted = variables.filterTo(mutableListOf()) { remaining[it.index] == 0 }
        var head = 0
        while (head < sorted.size) {
            for (child in outgoing[sorted[head++].index]) {
                if (--remaining[child.index] == 0) sorted.add(child)
            }
        }
        if (sorted.size != variables.size) throw findCycle(remaining)
        return Collections.unmodifiableList(sorted)
    }

    // A variable left out of the order may follow a cycle without belonging to it. Trace one actual cycle
    // so that the reader can locate the last arrow of that cycle in the text.
    private fun findCycle(remaining: IntArray): DirectedCycle {
        val depth = IntArray(variables.size)
        val next = IntArray(variables.size)
        val path = mutableListOf<Int>()
        for (root in variables.indices) {
            if (remaining[root] == 0) continue
            path.add(root)
            while (path.isNotEmpty()) {
                val at = path.last()
                depth[at] = path.size
                if (next[at] == outgoing[at].size) {
                    remaining[at] = 0
                    path.removeAt(path.lastIndex)
                    continue
                }
                val child = outgoing[at][next[at]++].index
                if (remaining[child] == 0) continue
                if (depth[child] > 0) return DirectedCycle(path.drop(depth[child] - 1) + child)
                path.add(child)
            }
        }
        error("An unsorted graph must contain a cycle.")
    }

    private fun relatives(
        start: DagVariable,
        neighbors: List<List<DagVariable>>,
    ): Sequence<DagVariable> =
        sequence {
            start.checkMembership(variables)
            val seen = BooleanArray(variables.size)
            seen[start.index] = true
            val pending = ArrayDeque<DagVariable>()
            pending.add(start)
            while (pending.isNotEmpty()) {
                for (neighbor in neighbors[pending.removeFirst().index]) {
                    if (!seen[neighbor.index]) {
                        seen[neighbor.index] = true
                        pending.add(neighbor)
                        yield(neighbor)
                    }
                }
            }
        }

    private fun paths(
        first: DagVariable,
        second: DagVariable,
    ): Sequence<List<DagVariable>> =
        sequence {
            val blocked = BooleanArray(variables.size)
            val next = IntArray(variables.size)
            val path = mutableListOf(first)
            blocked[first.index] = true
            val deadEnds = mutableListOf<Int>()
            var successfulDepth = 0
            while (path.isNotEmpty()) {
                val at = path.last().index
                val parents = incoming[at]
                val children = outgoing[at]
                val position = next[at]++
                if (position == parents.size + children.size) {
                    // A failed branch can reach the destination only through the current path. Keep it blocked
                    // until we backtrack past a vertex on a successful path. Otherwise even finding the first
                    // path could mean trying every permutation of a dead end.
                    if (path.size == successfulDepth) {
                        blocked[at] = false
                        successfulDepth--
                        for (index in deadEnds) blocked[index] = false
                        deadEnds.clear()
                    } else {
                        deadEnds.add(at)
                    }
                    path.removeAt(path.lastIndex)
                    next[at] = 0
                    continue
                }
                val neighbor = if (position < parents.size) parents[position] else children[position - parents.size]
                if (neighbor === second) {
                    yield(Collections.unmodifiableList(path + second))
                    successfulDepth = path.size
                } else if (!blocked[neighbor.index]) {
                    blocked[neighbor.index] = true
                    path.add(neighbor)
                }
            }
        }
}

internal class DirectedCycle(
    val path: List<Int>,
) : IllegalArgumentException("The graph contains a directed cycle.")
