package com.axiotypic.studydesigner.causal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// The graphs and 0.3 coefficients from StudyDesigner.Core.Tests/Causal in axiotypic-dotnet.
class FrontDoorAnalysisTest {
    private val analyst = CausalAnalyst()

    private fun study(arrows: String): CausalInputs {
        val inputs = GraphFile.read("dag { T [e] Y [o] $arrows }").inputs
        return inputs.withGraph(inputs.graph.edited(arrows = inputs.graph.arrows.map { it.copy(effect = 0.3) }))
    }

    private val hidden = "U [latent] U -> { T Y }"
    private val simple = "$hidden T -> M -> Y"

    @Test
    fun `the smoking example reports the full effect without offering the biased plan`() {
        val editor = GraphEditor(study(simple))
        for ((id, name) in listOf("Smoking", "Cancer", "Genotype", "Tar").withIndex()) editor.rename(id, name)
        val result = analyst.analyze(editor.inputs)
        assertFalse(result.hasAnswer)
        assertNull(result.toPlan(10.0))
        assertNull(result.current.peopleNeeded)
        val plan = assertNotNull(result.frontDoor)
        assertEquals(0.09, assertNotNull(plan.estimate), 1e-12)
        val page = GraphPage(result)
        val guide = assertNotNull(page.frontDoor)
        assertEquals(listOf("Tar ~ Smoking", "Cancer ~ Smoking + Tar"), guide.rows.map { it.regression })
        assertEquals(listOf("Smoking (0.3)", "Tar (0.3)"), guide.rows.map { it.keep })
        assertTrue("0.09 SD" in guide.result && "through Tar" in guide.assumptions)
        assertTrue("cannot give a sample size" in guide.method)
        val report = page.report()
        assertTrue("## Front-door analysis" in report.markdown && guide.method in report.markdown)
        assertTrue("<td>Cancer ~ Smoking + Tar</td>" in report.html && guide.assumptions in report.html)
        assertEquals(2, result.remedies.size)
        for (remedy in result.remedies) {
            val changed = analyst.analyze(remedy.inputs)
            assertTrue(changed.hasAnswer)
            assertNull(changed.frontDoor)
            assertNotNull(changed.toPlan(10.0))
        }
    }

    @Test
    fun `choose a small set and distinguish carriers from additional predictors`() {
        fun check(
            arrows: String,
            carriers: String,
            others: String = "",
        ) {
            val result = analyst.analyze(study(arrows))
            val plan = assertNotNull(result.frontDoor, arrows)
            val graph = result.inputs.graph
            assertEquals(carriers, plan.carriers.joinToString(" ") { graph[it].name })
            assertEquals(others, plan.others.joinToString(" ") { graph[it].name })
            assertEquals(assertNotNull(result.effect), assertNotNull(plan.estimate), 1e-12)
        }
        check(simple, "M")
        check("$simple B -> Y", "M")
        check("$hidden T -> A -> M -> Y", "A")
        check("$simple W -> { M Y }", "M", "W")
        check("$simple T -> N -> Y", "M N")
        val both = analyst.analyze(study("$simple T -> N -> Y W -> { M Y }"))
        val guide = assertNotNull(GraphPage(both).frontDoor)
        assertEquals(listOf("M ~ T", "N ~ T", "Y ~ T + M + N + W"), guide.rows.map { it.regression })
        assertEquals("M (0.3), N (0.3)", guide.rows.last().keep)
        assertTrue("0.18 SD" in guide.result && "Add the products" in guide.method)
    }

    @Test
    fun `pair coefficients by carrier before adding effects with opposite signs`() {
        val editor = GraphEditor(study("$simple T -> N -> Y W -> { M Y }"))
        editor.setEffect(0, 3, 0.4)
        editor.setEffect(3, 1, 0.2)
        editor.setEffect(0, 4, -0.5)
        editor.setEffect(4, 1, 0.1)
        val result = analyst.analyze(editor.inputs)
        val plan = assertNotNull(result.frontDoor)
        assertEquals(0.03, assertNotNull(plan.estimate), 1e-12)
        assertEquals(assertNotNull(result.effect), assertNotNull(plan.estimate), 1e-12)
        assertEquals("M (0.2), N (0.1)", assertNotNull(GraphPage(result).frontDoor).rows.last().keep)
    }

    @Test
    fun `omit the guide if adjustment works or the graph does not support this rule`() {
        for (arrows in listOf(
            "$simple T -> Y",
            "$simple M [latent]",
            "$simple U -> M",
            hidden,
            "Y -> T",
            "C -> { T Y } T -> M -> Y",
            "$simple C -> { T M }",
        )) {
            val result = analyst.analyze(study(arrows))
            assertNull(result.frontDoor, arrows)
            assertFalse("Front-door analysis" in GraphPage(result).report().markdown)
        }
        val conditional = GraphPage(analyst.analyze(study("$simple C -> { T M }")))
        assertTrue("Another kind of analysis may work" in conditional.notice)
        assertFalse("Another kind" in GraphPage(analyst.analyze(study("Y -> T"))).notice)
    }

    @Test
    fun `impossible effects leave only the structural check`() {
        val editor = GraphEditor(study(simple))
        editor.setEffect(0, 3, 1.0)
        val result = analyst.analyze(editor.inputs)
        assertNotNull(result.impossible)
        assertNull(assertNotNull(result.frontDoor).estimate)
        assertNull(GraphPage(result).frontDoor)
        assertNull(result.toPlan(10.0))
    }

    @Test
    fun `edits invalidate the guide and undo restores it`() {
        val editor = GraphEditor(study(simple))
        val first = analyst.analyze(editor.inputs)
        editor.move(3, 0.1, 0.1)
        assertEquals(first.frontDoor, analyst.analyze(editor.inputs).frontDoor)
        editor.addArrow(0, 1, 0.1)
        assertNull(analyst.analyze(editor.inputs).frontDoor)
        editor.undo()
        assertEquals(first.frontDoor, analyst.analyze(editor.inputs).frontDoor)
        editor.rename(3, "<M> | &")
        val report = GraphPage(analyst.analyze(editor.inputs)).report()
        assertTrue("&lt;M&gt; | &amp; ~ T" in report.html)
        assertTrue("\\<M\\> \\| & \\~ T" in report.markdown)
    }
}
