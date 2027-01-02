package com.axiotypic.causal

import java.util.Collections

/**
 * An open trail allows dependence between the endpoints. It does not prove that they are dependent.
 * At each [colliders] entry both arrows point in. Conditioning on it or one of its descendants opens that turn.
 */
public class OpenTrail internal constructor(
    variables: List<DagVariable>,
    colliders: List<DagVariable>,
    private val towardGiven: Routes,
) {
    public val variables: List<DagVariable> = Collections.unmodifiableList(variables)
    public val colliders: List<DagVariable> = Collections.unmodifiableList(colliders)

    /** One directed path from [collider] to a variable held fixed, possibly the collider itself. */
    public fun openingRoute(collider: DagVariable): List<DagVariable> {
        require(collider in colliders) { "The variable must be a collider on this trail." }
        return towardGiven.pathFrom(collider)
    }
}

internal fun Dag.readSet(
    first: DagVariable,
    second: DagVariable,
    given: Iterable<DagVariable>,
): List<DagVariable> {
    val included = BooleanArray(variables.size)
    for (variable in given) {
        variable.checkMembership(variables)
        require(variable !== first && variable !== second) { "The set must exclude both endpoints." }
        included[variable.index] = true
    }
    return Collections.unmodifiableList(variables.filter { included[it.index] })
}

// Keep one step toward the nearest root per variable. Paths that share a long suffix need only linear space.
internal class Routes(
    graph: Dag,
    roots: Iterable<DagVariable>,
    neighbors: (DagVariable) -> List<DagVariable>,
) {
    private val toward = arrayOfNulls<DagVariable>(graph.variables.size)

    init {
        val queue = ArrayDeque<DagVariable>()
        for (root in roots) {
            toward[root.index] = root
            queue.add(root)
        }
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            for (next in neighbors(current)) {
                if (next !in this) {
                    toward[next.index] = current
                    queue.add(next)
                }
            }
        }
    }

    operator fun contains(variable: DagVariable): Boolean = toward[variable.index] != null

    fun isRoot(variable: DagVariable): Boolean = toward[variable.index] === variable

    fun pathFrom(start: DagVariable): List<DagVariable> {
        val path = mutableListOf(start)
        while (!isRoot(path.last())) path.add(toward[path.last().index]!!)
        return path
    }
}

// An arrival at v has state 2v when traveling against an arrow and 2v + 1 when traveling with it.
// Each state permits different moves. Visit each at most once instead of enumerating simple paths.
internal fun Dag.findTrail(
    first: DagVariable,
    second: DagVariable,
    given: List<DagVariable>,
    allowColliders: Boolean = true,
): OpenTrail? = findTrail(listOf(first), second, Routes(this, given, ::parents), allowColliders)

// Start at all members together. For a front-door check, cut their outgoing arrows both here
// and when building the routes to the variable held fixed.
internal fun Dag.findTrail(
    starts: List<DagVariable>,
    second: DagVariable,
    towardGiven: Routes,
    allowColliders: Boolean = true,
    cut: BooleanArray? = null,
): OpenTrail? {
    val previous = IntArray(2 * variables.size) { -1 }
    val queue = ArrayDeque<Int>()
    for (first in starts) {
        val start = 2 * first.index
        previous[start] = start
        queue.add(start)
    }

    fun visit(
        from: Int,
        next: Int,
    ) {
        if (previous[next] < 0) {
            previous[next] = from
            queue.add(next)
        }
    }

    while (queue.isNotEmpty()) {
        val state = queue.removeFirst()
        val at = variables[state / 2]
        if (at === second) {
            val path = mutableListOf(second)
            val colliders = mutableListOf<DagVariable>()
            var end = state
            while (end != previous[end]) {
                val before = previous[end]
                val variable = variables[before / 2]
                if (before % 2 == 1 && end % 2 == 0) colliders.add(variable)
                path.add(variable)
                end = before
            }
            return OpenTrail(path.asReversed(), colliders.asReversed(), towardGiven)
        }
        val fixed = towardGiven.isRoot(at)
        // From a parent we may turn up to another parent only at an activated collider.
        val canGoUp = if (state % 2 == 1) allowColliders && at in towardGiven else !fixed
        if (canGoUp) {
            for (parent in parents(at)) visit(state, 2 * parent.index)
        }
        if (!fixed && cut?.get(at.index) != true) {
            for (child in children(at)) visit(state, 2 * child.index + 1)
        }
    }
    return null
}
