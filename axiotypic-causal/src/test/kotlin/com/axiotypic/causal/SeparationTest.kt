package com.axiotypic.causal

import java.util.concurrent.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SeparationTest {
    @Test
    fun `two colliders can share a route to the variable held fixed`() {
        val g = Dagitty.read("dag { X -> A <- U -> B <- Y A [latent] { A B } -> D -> E }").graph
        val x = g["X"]
        val y = g["Y"]
        assertNull(g.openTrail(x, y))
        assertTrue(g.isDSeparated(x, y, listOf(g["A"])))
        val trail = assertNotNull(g.openTrail(x, y, listOf(g["E"])))
        assertEquals(listOf("X", "A", "U", "B", "Y"), trail.variables.ids())
        assertEquals(listOf("A", "B"), trail.colliders.ids())
        for (v in trail.colliders) {
            assertEquals(listOf(v, g["D"], g["E"]), trail.openingRoute(v))
        }
        assertFailsWith<IllegalArgumentException> { trail.openingRoute(g["U"]) }
    }

    @Test
    fun `ties prefer the set with the earliest first variable`() {
        val g = Dagitty.read("dag { X Y A B C D X -> A -> B -> Y X -> D -> C -> Y D -> B }").graph
        val report = g.impliedIndependencies(1)
        val pair = report.statements.single()
        assertEquals(g["X"], pair.first)
        assertEquals(g["Y"], pair.second)
        assertTrue(g.isDSeparated(pair.first, pair.second, listOf(g["B"], g["C"])))
        assertEquals(listOf("A", "D"), pair.given.ids())
        assertFalse(report.isComplete)
    }

    @Test
    fun `limits apply to pairs and do not hide cancellation during a search`() {
        val g = Dagitty.read("dag { X -> A -> B -> Y }").graph
        assertFailsWith<IllegalArgumentException> { g.impliedIndependencies(-1) { true } }
        assertFailsWith<CancellationException> { g.impliedIndependencies(0) { true } }
        var polls = 0
        val full =
            g.impliedIndependencies(3) {
                polls++
                false
            }
        assertTrue(full.isComplete)
        assertEquals(3, full.statements.size)
        for (limit in 0..3) {
            val report = g.impliedIndependencies(limit)
            assertEquals(limit == 3, report.isComplete)
            assertEquals(full.statements.take(limit).map { it.given }, report.statements.map { it.given })
        }
        for (stop in listOf(1, polls / 2, polls)) {
            var calls = 0
            assertFailsWith<CancellationException> { g.impliedIndependencies(3) { ++calls == stop } }
        }
        assertTrue(g.impliedIndependencies(3).isComplete)
        val joined = Dagitty.read("dag { U [latent] U -> { X Y } }").graph
        assertTrue(joined.impliedIndependencies(0).isComplete)
    }

    @Test
    fun `a smallest separator needs no enumeration of equally small sets`() {
        val b = DagBuilder()
        val x = b.observed("X")
        val y = b.observed("Y")
        val near = List(40) { b.observed("A$it") }
        for ((i, a) in near.withIndex()) {
            val far = b.observed("B$i")
            b.arrow(x, a).arrow(a, far).arrow(far, y)
        }
        // There are two choices per path, hence 2^40 smallest separators.
        val report = b.build().impliedIndependencies(1)
        assertEquals(near, report.statements.single().given)
        assertFalse(report.isComplete)
    }

    @Test
    fun `a long chain needs no recursion`() {
        val b = DagBuilder()
        val start = b.observed("start")
        val end = b.observed("end")
        val middle = List(10_000) { b.observed("V$it") }
        var previous = start
        for (v in middle) {
            b.arrow(previous, v)
            previous = v
        }
        val graph = b.arrow(previous, end).build()
        val pair = graph.impliedIndependencies(1).statements.single()
        assertEquals(listOf(middle.first()), pair.given)
        val check = graph.totalEffect(start, end).checkAdjustment(listOf(middle.last()))
        assertEquals(
            middle.size + 2,
            check.diagnostics
                .single()
                .path.size,
        )
    }
}
