package com.axiotypic.causal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DagTest {
    @Test
    fun `the topological order starts with roots in declaration order`() {
        val builder = DagBuilder()
        val a = builder.observed("A")
        val b = builder.latent("B")
        val c = builder.observed("C")
        val d = builder.observed("D")
        val e = builder.observed("a")
        val graph =
            builder
                .arrow(b, c)
                .arrow(a, c)
                .arrow(c, d)
                .build()
        assertEquals(listOf(a, b, c, d, e), graph.variables)
        assertEquals(listOf(a, b, e, c, d), graph.topologicalOrder)
        assertEquals(listOf(b, a), graph.parents(c))
        assertEquals(listOf(c, b, a), graph.ancestors(d))
        assertEquals(listOf(c, d), graph.descendants(b))
        assertTrue(graph.canReach(b, d))
        assertFalse(graph.canReach(d, b))
        assertSame(a, graph["A"])
        assertSame(e, graph["a"])
        assertTrue(b.isLatent)
    }

    @Test
    fun `groups connect both causes to the outcome`() {
        val document = Dagitty.read("dag { {A B} -> Y Y [o] B [latent] }")
        val graph = document.graph
        assertEquals(listOf(graph["A"], graph["B"]), graph.parents(document.outcomes.single()))
        assertTrue(graph["B"].isLatent)
    }

    @Test
    fun `invalid arrows and cycles cannot form a graph`() {
        val builder = DagBuilder()
        val a = builder.observed("A")
        val b = builder.observed("B")
        builder.arrow(a, b)
        assertFailsWith<IllegalArgumentException> { builder.arrow(a, b) }
        assertFailsWith<IllegalArgumentException> { builder.arrow(a, a) }
        assertFailsWith<IllegalArgumentException> { builder.arrow(b, DagBuilder().observed("A")) }
        assertFailsWith<IllegalArgumentException> { builder.observed(" ") }
        assertFailsWith<IllegalArgumentException> { builder.latent("B") }
        assertFailsWith<IllegalArgumentException> { builder.arrow(b, a).build() }
    }

    @Test
    fun `the builder uses Unicode whitespace to check for blank IDs`() {
        val builder = DagBuilder()
        assertFailsWith<IllegalArgumentException> { builder.observed(" \u0085\t") }
        for (separator in '\u001c'..'\u001f') {
            val id = separator.toString()
            val variable = builder.latent(id)
            assertSame(variable, builder.build()[id])
        }
    }

    @Test
    fun `a snapshot accepts only its own variables`() {
        val builder = DagBuilder()
        val a = builder.observed("A")
        val b = builder.observed("B")
        val graph = builder.build()
        val other = DagBuilder().observed("A")
        val later = builder.latent("later")
        val extended = builder.arrow(a, b).build()
        assertSame(later, extended["later"])
        assertNull(graph.variableOrNull("later"))
        assertEquals(emptyList(), graph.children(a))
        assertFalse(graph.canReach(a, b))
        assertTrue(extended.canReach(a, b))
        assertFailsWith<IllegalArgumentException> { graph.parents(later) }
        assertFailsWith<IllegalArgumentException> { graph.children(other) }
        assertFailsWith<IllegalArgumentException> { graph.ancestors(other) }
        assertFailsWith<IllegalArgumentException> { graph.descendants(other) }
        assertFailsWith<IllegalArgumentException> { graph.canReach(a, other) }
        assertFailsWith<IllegalArgumentException> { graph.canReach(a, a) }
        assertFailsWith<IllegalArgumentException> { graph.simplePaths(a, other, 1) }
        assertFailsWith<IllegalArgumentException> { graph.simplePaths(b, b, 0) }
        val error = assertFailsWith<NoSuchElementException> { graph["private name"] }
        assertFalse(error.message.orEmpty().contains("private name"))
    }

    @Test
    fun `paths try parents before children and stop at the limit`() {
        val graph = Dagitty.read("dag { A -> B C -> B C -> D B -> D }").graph
        val a = graph["A"]
        val d = graph["D"]
        val first = listOf(a, graph["B"], graph["C"], d)
        val second = listOf(a, graph["B"], d)
        assertFailsWith<IllegalArgumentException> { graph.simplePaths(a, d, -1) }
        assertTrue(graph.simplePaths(a, d, 0).none())
        assertEquals(first, graph.simplePaths(a, d, 1).single())
        val paths = graph.simplePaths(a, d, 3)
        assertEquals(listOf(first, second), paths.toList())
        assertEquals(first, paths.first())
    }

    @Test
    fun `backtracking opens a branch that previously required revisiting B`() {
        val graph = Dagitty.read("dag { A -> {leaf B C} C -> B B -> end }").graph
        val paths = graph.simplePaths(graph["A"], graph["end"], 3)
        assertEquals(listOf("A B end", "A C B end"), paths.map { path -> path.joinToString(" ") { it.id } }.toList())
    }

    @Test
    fun `a dense dead end does not require trying every permutation`() {
        val builder = DagBuilder()
        val first = builder.observed("start")
        val end = builder.observed("end")
        val branch = List(16) { builder.observed(it.toString()) }
        for ((i, variable) in branch.withIndex()) {
            builder.arrow(first, variable)
            for (j in 0 until i) builder.arrow(branch[j], variable)
        }
        val graph = builder.arrow(first, end).build()
        assertEquals(listOf(first, end), graph.simplePaths(first, end, 1).single())
    }

    @Test
    fun `long chains and cycles do not use the call stack`() {
        val builder = DagBuilder()
        val nodes = List(30_000) { builder.observed(it.toString()) }
        for (i in 1 until nodes.size) builder.arrow(nodes[i - 1], nodes[i])
        val graph = builder.build()
        assertEquals(nodes.size - 1, graph.ancestors(nodes.last()).size)
        assertTrue(graph.canReach(nodes.first(), nodes.last()))
        assertEquals(nodes.asReversed(), graph.simplePaths(nodes.last(), nodes.first(), 1).single())
        assertFailsWith<IllegalArgumentException> { builder.arrow(nodes.last(), nodes.first()).build() }
    }
}
