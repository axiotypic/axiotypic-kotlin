package com.axiotypic.causal

// A shorter open trail can hide a collider. Look for two disjoint routes into its arrowheads.
// Disjointness excludes a detour that leaves a path and returns to the same variable.
internal fun Dag.colliderTrail(
    first: DagVariable,
    second: DagVariable,
    given: List<DagVariable>,
    activators: BooleanArray?,
): OpenTrail? {
    val marked = Routes(this, given, ::parents)
    val usedBy = IntArray(variables.size * 2)
    val previous = IntArray(usedBy.size)
    val next = IntArray(variables.size)
    val queue = ArrayDeque<Int>()

    // Split each variable into an entrance (even) and an exit (odd). Each can carry one route.
    // The second search may reverse part of the first route to make room for the other endpoint.
    fun connect(
        source: DagVariable,
        target: DagVariable,
    ): Boolean {
        val start = 2 * source.index
        val end = 2 * target.index
        previous.fill(-1)
        previous[start] = start
        queue.clear()
        queue.add(start)
        while (queue.isNotEmpty() && previous[end] < 0) {
            val current = queue.removeFirst()

            fun visit(to: Int) {
                if (previous[to] < 0 && usedBy[to] != current && to != 2 * first.index && to != 2 * second.index) {
                    previous[to] = current
                    queue.add(to)
                }
            }
            if (usedBy[current] >= 0) visit(usedBy[current])
            if (current % 2 == 0) {
                visit(current + 1)
                continue
            }
            val at = variables[current / 2]
            for (parent in parents(at)) {
                if (parent !== target && !marked.isRoot(parent)) visit(2 * parent.index)
            }
            // Following an arrow down requires a later turn up at an activated collider.
            if (!marked.isRoot(at)) {
                for (child in children(at)) {
                    if (child in marked) visit(2 * child.index)
                }
            }
        }
        if (previous[end] < 0) return false
        var to = end
        while (to != start) {
            val from = previous[to]
            if (from % 2 == 1 && from / 2 != to / 2) next[from / 2] = to / 2
            if (source === first) usedBy[to] = from
            to = from
        }
        return true
    }

    fun trace(collider: DagVariable): OpenTrail {
        fun side(start: DagVariable): List<DagVariable> {
            val path = mutableListOf<DagVariable>()
            var at = start
            while (at !== collider) {
                path.add(at)
                at = variables[next[at.index]]
            }
            return path
        }
        val path = side(first) + collider + side(second).asReversed()
        val colliders = mutableListOf<DagVariable>()
        for (i in 1 until path.lastIndex) {
            val parents = parents(path[i])
            if (path[i - 1] in parents && path[i + 1] in parents) colliders.add(path[i])
        }
        return OpenTrail(path, colliders, marked)
    }

    var witness: OpenTrail? = null
    for (v in variables) {
        if (v === first || v === second || v !in marked || parents(v).count { !marked.isRoot(it) } < 2) continue
        usedBy.fill(-1)
        if (connect(first, v) && connect(second, v)) {
            if (witness == null) witness = trace(v)
            if (activators == null) return witness
            activators[v.index] = true
        }
    }
    if (activators != null && witness != null) markRelatives(activators, false) { false }
    return witness
}
