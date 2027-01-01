package com.axiotypic.causal

import java.util.Collections

// A smallest observed separator is a minimum vertex cut in the moral graph of the two endpoints'
// ancestors. Each observed variable carries one unit of flow. Latent variables cannot be cut.
// See van der Zander, Liśkiewicz and Textor, https://doi.org/10.1016/j.artint.2018.12.006.
internal class SeparatorSearch(
    private val graph: Dag,
    private val isCancelled: () -> Boolean,
) {
    // Variable v has an entry (3v), exit (3v + 1) and family (3v + 2). Connecting a child
    // and all its parents to one family node avoids storing an edge for every pair of parents.
    private val count = graph.variables.size
    private val nodes = count * 3
    private val edges =
        count * 6 + 4 *
            graph.variables.sumOf {
                if (it.index % 256 == 0) checkCancellation(isCancelled)
                graph.parents(it).size
            }
    private val head = IntArray(nodes) { -1 }
    private val next = IntArray(edges)
    private val target = IntArray(edges)
    private val capacity = IntArray(edges)
    private var edgeCount = 0
    private val ancestors = BooleanArray(count)
    private val reached = BooleanArray(nodes)
    private val stops = BooleanArray(nodes)
    private val arrivedBy = IntArray(nodes)
    private val queue = IntArray(nodes)
    private var visited = 0
    private var start = 0
    private var end = 0

    init {
        // Add every entry-to-exit edge first, so variable v always has edge 2v.
        for (v in graph.variables) {
            if (v.index % 256 == 0) checkCancellation(isCancelled)
            connect(entry(v), exit(v))
        }
        for (child in graph.variables) {
            checkCancellation(isCancelled)
            join(child, child)
            graph.parents(child).forEachIndexed { i, parent ->
                if (i % 256 == 0) checkCancellation(isCancelled)
                join(parent, child)
            }
        }
    }

    fun canSeparate(
        first: DagVariable,
        second: DagVariable,
    ): Boolean {
        start = exit(first)
        end = entry(second)
        ancestors.fill(false)
        ancestors[first.index] = true
        ancestors[second.index] = true
        graph.markRelatives(ancestors, true, isCancelled)
        stops.fill(false)
        stops[end] = true
        // No observed set can block a path through the family nodes and latent variables alone.
        reset(0)
        return !findPath()
    }

    fun smallest(): List<DagVariable> {
        reset(1)
        var size = 0
        while (findPath()) {
            var at = end
            while (at != start) {
                val edge = arrivedBy[at]
                capacity[edge]--
                capacity[edge xor 1]++
                at = target[edge xor 1]
            }
            size++
        }

        // The failed search marked the near side of a minimum cut. Take the earliest variable
        // whose entry can join that side without reaching its exit or any previously excluded exit.
        // This resolves ties without enumerating cuts. See https://doi.org/10.1007/BFb0120902.
        val members = mutableListOf<DagVariable>()
        for (v in graph.variables) {
            if (members.size == size) break
            checkCancellation(isCancelled)
            if (capacity[2 * v.index] != 0 || reached[exit(v)]) continue
            stops[exit(v)] = true
            if (reachesStop(entry(v))) {
                stops[exit(v)] = false
                for (i in 0 until visited) reached[queue[i]] = false
            } else {
                members.add(v)
            }
        }
        return Collections.unmodifiableList(members)
    }

    // A capacity of count cannot fill because there are fewer observed inputs than variables.
    private fun reset(observed: Int) {
        for (edge in 0 until edges step 2) {
            if (edge % 256 == 0) checkCancellation(isCancelled)
            capacity[edge] = if (edge < 2 * count && !graph.variables[edge / 2].isLatent) observed else count
            capacity[edge + 1] = 0
        }
    }

    private fun findPath(): Boolean {
        reached.fill(false)
        return reachesStop(start)
    }

    private fun reachesStop(source: Int): Boolean {
        visited = 0
        if (reached[source]) return false
        reached[source] = true
        queue[visited++] = source
        var position = 0
        while (position < visited) {
            checkCancellation(isCancelled)
            var edge = head[queue[position++]]
            var scanned = 0
            while (edge >= 0) {
                if (++scanned % 256 == 0) checkCancellation(isCancelled)
                val to = target[edge]
                if (capacity[edge] > 0 && !reached[to] && ancestors[to / 3]) {
                    reached[to] = true
                    arrivedBy[to] = edge
                    queue[visited++] = to
                    if (stops[to]) return true
                }
                edge = next[edge]
            }
        }
        return false
    }

    private fun entry(v: DagVariable) = 3 * v.index

    private fun exit(v: DagVariable) = entry(v) + 1

    private fun join(
        member: DagVariable,
        child: DagVariable,
    ) {
        val family = entry(child) + 2
        connect(exit(member), family)
        connect(family, entry(member))
    }

    // Store the reverse edge beside each forward edge. Flipping the low bit reverses a step.
    private fun connect(
        from: Int,
        to: Int,
    ) {
        fun add(
            a: Int,
            b: Int,
        ) {
            target[edgeCount] = b
            next[edgeCount] = head[a]
            head[a] = edgeCount++
        }
        add(from, to)
        add(to, from)
    }
}
