package com.axiotypic.causal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class FrontDoorTest {
    private fun ask(text: String): TotalEffectQuestion {
        val g = Dagitty.read("dag { $text }").graph
        return g.totalEffect(g["T"], g["Y"])
    }

    @Test
    fun `a measured intermediate variable works despite a hidden common cause`() {
        val question = ask("U [latent] U -> { T Y } T -> M -> Y")
        val m = question.graph["M"]
        assertFalse(question.hasAdjustmentSet())
        val input = mutableListOf(m, m)
        val check = question.checkFrontDoor(input)
        input.clear()
        assertEquals(listOf(m), check.variables)
        val formula = assertNotNull(check.formula)
        assertSame(question, formula.question)
        assertEquals(listOf(m), formula.variables)
        assertEquals(check.variables, question.findFrontDoorSet().variables)
        assertEquals(
            listOf("T", "M", "Y"),
            question
                .checkFrontDoor()
                .diagnostics
                .single()
                .path
                .ids(),
        )
        val bypass = ask("T -> M -> Y T -> Y").findFrontDoorSet()
        assertNull(bypass.formula)
        assertEquals(
            listOf("T", "Y"),
            bypass.diagnostics
                .single()
                .path
                .ids(),
        )
    }

    @Test
    fun `holding treatment fixed opens a collider on the way to the outcome`() {
        val q = ask("U [latent] V [latent] U -> { T Y } V -> { T M } T -> M -> Y")
        val g = q.graph
        val failures = q.checkFrontDoor(listOf(g["M"])).diagnostics
        assertEquals(
            listOf(FrontDoorCode.TREATMENT_BACK_DOOR, FrontDoorCode.OUTCOME_BACK_DOOR),
            failures.map { it.code },
        )
        assertEquals(listOf("T", "V", "M"), failures.first().path.ids())
        assertEquals(listOf("M", "V", "T", "U", "Y"), failures.last().path.ids())
        assertEquals(listOf("VM", "VT", "UT", "UY"), failures.last().arrows.map { it.first.id + it.second.id })
    }

    @Test
    fun `a required member can be outside every causal path`() {
        val text = "D [latent] T -> A -> Y D -> { A C } C -> Y"
        val q = ask(text)
        val g = q.graph
        assertEquals(
            listOf("A", "D", "C", "Y"),
            q
                .checkFrontDoor(listOf(g["A"]))
                .diagnostics
                .single()
                .path
                .ids(),
        )
        val set = listOf(g["A"], g["C"])
        assertEquals(set, q.checkFrontDoor(set.reversed()).formula?.variables)
        assertEquals(set, q.findFrontDoorSet().variables)
        val excluded = ask("$text V [latent] V -> { C Y }").findFrontDoorSet()
        assertEquals(
            listOf("T", "A", "Y"),
            excluded.diagnostics
                .single()
                .path
                .ids(),
        )
    }

    @Test
    fun `reject foreign inputs and explain hidden variables or a missing causal path`() {
        val q = ask("M [latent] T -> M -> Y")
        val g = q.graph
        for (invalid in listOf(g["T"], g["Y"], DagBuilder().observed("M"))) {
            assertFailsWith<IllegalArgumentException> { q.checkFrontDoor(listOf(invalid)) }
        }
        val hidden = q.checkFrontDoor(listOf(g["M"]))
        assertEquals(FrontDoorCode.LATENT_INPUT, hidden.diagnostics.single().code)
        assertFalse(q.findFrontDoorSet().hasFormula)
        val unsupported = g.totalEffect(g["M"], g["Y"])
        assertEquals(
            FrontDoorCode.LATENT_ENDPOINT,
            unsupported
                .findFrontDoorSet()
                .diagnostics
                .single()
                .code,
        )
        assertEquals(
            FrontDoorCode.NO_CAUSAL_PATH,
            ask("Y -> T")
                .findFrontDoorSet()
                .diagnostics
                .single()
                .code,
        )
    }

    @Test
    fun `a search can require every one of ten thousand parallel paths`() {
        val builder = DagBuilder()
        val t = builder.observed("T")
        val y = builder.observed("Y")
        repeat(10_000) {
            val m = builder.observed("M$it")
            builder.arrow(t, m).arrow(m, y)
        }
        val found = builder.build().totalEffect(t, y).findFrontDoorSet()
        assertTrue(found.hasFormula)
        assertEquals(10_000, found.variables.size)
    }
}
