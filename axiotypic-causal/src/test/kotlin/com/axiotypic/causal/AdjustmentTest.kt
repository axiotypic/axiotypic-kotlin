package com.axiotypic.causal

import java.util.concurrent.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AdjustmentTest {
    private fun ask(text: String): TotalEffectQuestion {
        val g = Dagitty.read("dag { $text }").graph
        return g.totalEffect(g["T"], g["Y"])
    }

    private fun AdjustmentCheck.find(code: AdjustmentCode) = diagnostics.single { it.code == code }

    @Test
    fun `tutoring can share a cause with the score and act through practice`() {
        val q = ask("prior -> { T Y } T -> practice -> Y T -> Y { T Y } -> reply")
        val g = q.graph
        val common = q.checkAdjustment().find(AdjustmentCode.OPEN_BACK_DOOR)
        assertEquals(listOf(g["prior"]), common.variables)
        assertEquals(listOf("T", "prior", "Y"), common.path.ids())
        assertEquals(listOf(g["prior"] to g["T"], g["prior"] to g["Y"]), common.arrows)
        assertEquals(listOf(g["prior"]), q.findAdjustmentSet())
        assertTrue(q.checkAdjustment(common.variables).isValid)

        val blocked = q.checkAdjustment(listOf(g["prior"], g["practice"]))
        assertFalse(blocked.isValid)
        val mediator = blocked.find(AdjustmentCode.BLOCKED_CAUSAL_PATH)
        assertEquals(listOf("T", "practice", "Y"), mediator.path.ids())
        assertEquals(listOf(g["T"] to g["practice"], g["practice"] to g["Y"]), mediator.arrows)

        val selected = q.checkAdjustment(listOf(g["reply"]))
        assertEquals(listOf("Y", "reply"), selected.find(AdjustmentCode.OUTCOME_DESCENDANT).path.ids())
        assertEquals(common.path, selected.find(AdjustmentCode.OPEN_BACK_DOOR).path)
        val collider = selected.find(AdjustmentCode.OPENED_COLLIDER)
        assertEquals(listOf("T", "reply", "Y"), collider.path.ids())
        assertEquals(listOf(g["T"] to g["reply"], g["Y"] to g["reply"]), collider.arrows)
        assertEquals(listOf(g["reply"]), collider.trail!!.openingRoute(g["reply"]))
    }

    @Test
    fun `holding a child of a mediator fixed can also open a path through it`() {
        val q = ask("T -> M -> Y A -> { M Y } M -> child -> later")
        val g = q.graph
        val set = listOf(g["later"], g["child"])
        val check = q.checkAdjustment(set)
        assertEquals(listOf(g["child"], g["later"]), check.variables)
        assertEquals(
            listOf("M", "child"),
            check.diagnostics
                .first()
                .path
                .ids(),
        )
        assertEquals(2, check.diagnostics.count { it.code == AdjustmentCode.MEDIATOR_DESCENDANT })
        val collider = check.find(AdjustmentCode.OPENED_COLLIDER)
        assertEquals(check.variables, collider.variables)
        assertEquals(listOf("T", "M", "A", "Y"), collider.path.ids())
        assertEquals(listOf("M", "child"), collider.trail!!.openingRoute(g["M"]).ids())
    }

    @Test
    fun `only a descendant that does not open either path gets advice`() {
        val q = ask("T -> { Y A B D } C -> { A B Y }")
        val g = q.graph
        val check = q.checkAdjustment(listOf(g["A"], g["B"], g["D"]))
        assertFalse(check.isValid)
        val advisory = check.diagnostics.single { it.isAdvisory }
        assertEquals(AdjustmentCode.TREATMENT_DESCENDANT, advisory.code)
        assertEquals(listOf(g["D"]), advisory.variables)
        assertTrue(q.checkAdjustment(listOf(g["D"])).isValid)
    }

    @Test
    fun `a detour through a collider does not open a second path`() {
        val q = ask("A -> { T Y B C } { B C } -> D")
        val check = q.checkAdjustment(listOf(q.graph["D"]))
        assertEquals(
            listOf(AdjustmentCode.NO_CAUSAL_PATH, AdjustmentCode.OPEN_BACK_DOOR),
            check.diagnostics.map { it.code },
        )
    }

    @Test
    fun `with reversed arrows a descendant of the outcome can be required`() {
        val q = ask("Y -> D -> T")
        val d = q.graph["D"]
        assertTrue(q.isSupported)
        assertTrue(q.diagnostics.single().isAdvisory)
        assertEquals(AdjustmentCode.NO_CAUSAL_PATH, q.diagnostics.single().code)
        assertEquals(
            listOf("T", "D", "Y"),
            q
                .checkAdjustment()
                .find(AdjustmentCode.OPEN_BACK_DOOR)
                .path
                .ids(),
        )
        assertEquals(listOf(d), q.findAdjustmentSet())
        assertTrue(q.checkAdjustment(listOf(d)).isValid)
        assertNull(q.optimalAdjustmentSet())
    }

    @Test
    fun `an unobserved endpoint is different from an unobserved common cause`() {
        val unsupported = ask("T [latent] Y [latent] T -> Y")
        assertFalse(unsupported.isSupported)
        assertEquals(2, unsupported.diagnostics.count { it.code == AdjustmentCode.LATENT_ENDPOINT })
        assertFalse(unsupported.checkAdjustment().isValid)
        assertFalse(unsupported.minimalAdjustmentSets(10).isComplete)
        assertNull(unsupported.findAdjustmentSet())
        assertNull(unsupported.optimalAdjustmentSet())

        val q = ask("U [latent] U -> { T Y } T -> Y")
        assertTrue(q.isSupported)
        assertFalse(q.hasAdjustmentSet())
        assertNull(q.findAdjustmentSet())
        assertTrue(
            q
                .checkAdjustment()
                .find(AdjustmentCode.OPEN_BACK_DOOR)
                .variables
                .isEmpty(),
        )
        val hidden = q.checkAdjustment(listOf(q.graph["U"]))
        assertEquals(AdjustmentCode.LATENT_INPUT, hidden.diagnostics.single().code)
        val none = q.minimalAdjustmentSets(0)
        assertTrue(none.isComplete)
        assertFalse(none.hasAdjustmentSet)
        assertEquals(AdjustmentCode.NO_ADJUSTMENT_SET, none.diagnostics.single().code)
    }

    @Test
    fun `the optimal set can differ from an empty minimal set or need unavailable measurements`() {
        val q = ask("T -> M -> Y P -> M")
        assertEquals(emptyList(), q.findAdjustmentSet())
        assertEquals(listOf(emptyList()), q.minimalAdjustmentSets(1).sets)
        assertEquals(listOf(q.graph["P"]), q.optimalAdjustmentSet())
        val hidden = ask("T -> M -> Y P [latent] P -> M")
        assertTrue(hidden.hasAdjustmentSet())
        assertNull(hidden.optimalAdjustmentSet())
        assertEquals(emptyList(), ask("T -> Y").optimalAdjustmentSet())
    }

    @Test
    fun `the limit distinguishes an exact fit from a prefix and cancellation returns no list`() {
        val q = ask("T -> Y A -> T A -> B -> Y")
        val zero = q.minimalAdjustmentSets(0)
        assertTrue(zero.hasAdjustmentSet)
        assertFalse(zero.isComplete)
        assertTrue(zero.sets.isEmpty())
        assertFailsWith<IllegalArgumentException> { q.minimalAdjustmentSets(-1) { true } }
        assertFailsWith<CancellationException> { q.minimalAdjustmentSets(0) { true } }
        val one = q.minimalAdjustmentSets(1)
        assertFalse(one.isComplete)
        assertEquals(listOf(q.graph["A"]), one.sets.single())
        var polls = 0
        val both =
            q.minimalAdjustmentSets(2) {
                polls++
                false
            }
        assertTrue(both.isComplete)
        assertEquals(listOf(listOf("A"), listOf("B")), both.sets.map { it.ids() })
        for (stop in listOf(2, polls / 2, polls)) {
            var calls = 0
            assertFailsWith<CancellationException> { q.minimalAdjustmentSets(2) { ++calls == stop } }
        }
        assertEquals(both.sets, q.minimalAdjustmentSets(2).sets)
    }

    @Test
    fun `a short prefix does not require listing two to the power of 64 choices`() {
        val b = DagBuilder()
        val t = b.observed("T")
        val y = b.observed("Y")
        repeat(64) {
            val left = b.observed("A$it")
            val right = b.observed("B$it")
            b.arrow(left, t).arrow(left, right).arrow(right, y)
        }
        val q = b.arrow(t, y).build().totalEffect(t, y)
        val report = q.minimalAdjustmentSets(3)
        assertTrue(report.hasAdjustmentSet)
        assertFalse(report.isComplete)
        assertEquals(3, report.sets.distinct().size)
        for (set in report.sets) {
            assertEquals(64, set.size)
            assertTrue(q.checkAdjustment(set).isValid)
        }
    }

    @Test
    fun `a query reads its inputs once and checks membership and endpoints`() {
        val q = ask("T -> Y A B")
        val g = q.graph
        val foreign = DagBuilder().observed("A")
        assertFailsWith<IllegalArgumentException> { g.totalEffect(q.treatment, foreign) }
        assertFailsWith<IllegalArgumentException> { g.totalEffect(q.treatment, q.treatment) }
        for (invalid in listOf(q.treatment, q.outcome, foreign)) {
            assertFailsWith<IllegalArgumentException> { q.checkAdjustment(listOf(invalid)) }
            assertFailsWith<IllegalArgumentException> { g.openTrail(q.treatment, q.outcome, listOf(invalid)) }
        }
        val input = mutableListOf(g["B"], g["A"], g["B"])
        val check = q.checkAdjustment(input.iterator().asSequence().asIterable())
        input.clear()
        assertEquals(listOf("A", "B"), check.variables.ids())
        assertNotNull(q.findAdjustmentSet())
    }
}
