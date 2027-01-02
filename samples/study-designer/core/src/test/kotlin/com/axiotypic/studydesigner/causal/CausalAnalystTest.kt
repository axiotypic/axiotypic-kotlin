package com.axiotypic.studydesigner.causal

import java.util.concurrent.CancellationException
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CausalAnalystTest {
    private val analyst = CausalAnalyst()

    private fun study(body: String) = GraphFile.read("dag { T [e] Y [o] $body }").inputs

    private fun direct(effect: Double) =
        CausalInputs(
            CausalGraph(listOf(GraphVariable(8, "Y"), GraphVariable(3, "T")), listOf(GraphArrow(3, 8, effect))),
            cause = 3,
            outcome = 8,
        )

    @Test
    fun `random assignment preserves cancellation between direct and indirect effects`() {
        val editor = GraphEditor(study("U [latent] U -> T U -> Y U -> M T -> M M -> Y T -> Y"))
        editor.setEffect(2, 0, 0.4)
        editor.setEffect(2, 1, 0.4)
        editor.setEffect(2, 3, 0.3)
        editor.setEffect(0, 3, 0.3)
        editor.setEffect(3, 1, 0.3)
        editor.setEffect(0, 1, -0.09)
        val remedy = analyst.analyze(editor.inputs).remedies.single { it.isRandom }
        val random = analyst.analyze(remedy.inputs)
        assertEquals(0.0, assertNotNull(remedy.choice.coefficient), 1e-15)
        assertNull(remedy.choice.peopleNeeded)
        assertEquals(0.0, assertNotNull(random.effect), 1e-15)
        assertNull(random.toPlan(10.0))
    }

    @Test
    fun `the regression test uses the residual spread and degrees of freedom`() {
        val plan = RegressionTestPlan(Regression(0.2, 0.7969435661444588), 2)
        val result = plan.at(150).result(0.2)
        assertEquals(146.0, result.degreesOfFreedom)
        assertEquals(0.7969435661444588 / sqrt(145.0), result.standardError, 1e-12)
        assertEquals(0.8511812559, result.power, 1e-9)
        assertEquals(132, plan.findSize(0.8))
        assertTrue(plan.power(131) < 0.8 && plan.power(132) >= 0.8)
        assertFailsWith<IllegalArgumentException> { plan.power(5) }
        assertEquals(6, RegressionTestPlan(Regression(-10.0, 1.0), 2).findSize(0.8))
        val small = RegressionTestPlan(Regression(0.01, 1.0), 2)
        val limit = small.power(100_000)
        assertEquals(100_000, small.findSize(limit))
        assertNull(small.findSize(limit + 1e-8))
    }

    @Test
    fun `small studies can have little variation in the cause`() {
        val editor = GraphEditor(direct(0.8))
        editor.setPlan(20.0, 99.9)
        val choice = analyst.analyze(editor.inputs).current
        assertEquals(0.9958459023509348, assertNotNull(choice.power), 1e-9)
        assertEquals(24, choice.peopleNeeded)
    }

    @Test
    fun `the direction changes the coefficient while zero and tiny effects have no size`() {
        val up = analyst.analyze(direct(0.3)).current
        val down = analyst.analyze(direct(-0.3)).current
        assertEquals(-0.3, down.coefficient)
        assertEquals(up.power, down.power)
        assertEquals(up.peopleNeeded, down.peopleNeeded)
        for (effect in listOf(0.0, 1e-9, -1e-9)) {
            val choice = analyst.analyze(direct(effect)).current
            assertEquals(NoSize.NO_EFFECT, choice.noSize)
            assertNull(choice.peopleNeeded)
            assertEquals(0.025, assertNotNull(choice.power), 1e-7)
        }
        assertEquals(NoSize.OVER_LIMIT, analyst.analyze(direct(1.1e-9)).current.noSize)
    }

    @Test
    fun `graph transfer keeps a large scale and falls back only for unusable spreads`() {
        val editor = GraphEditor(study("Z [adjusted] Z -> T Z -> Y T -> Y"))
        editor.setEffect(2, 0, 0.8)
        editor.setEffect(2, 1, -1.2)
        editor.setEffect(0, 1, 1.5)
        val analysis = analyst.analyze(editor.inputs)
        assertEquals(1.5, analysis.effect)
        val plan = assertNotNull(analysis.toPlan(100_000.0)?.inputs())
        assertEquals(100_000.0, plan.spread)
        assertEquals(150_000.0, plan.gain)
        for (invalid in listOf(0.0, -1.0, Double.POSITIVE_INFINITY, Double.NaN)) {
            val fallback = assertNotNull(analysis.toPlan(invalid)?.inputs())
            assertEquals(10.0, fallback.spread)
            assertEquals(15.0, fallback.gain)
        }
    }

    @Test
    fun `an effect below the planning limit is distinct from zero`() {
        val page = GraphPage(analyst.analyze(direct(1e-9)))
        assertNotEquals("No effect", page.size)
        assertTrue("too small" in page.notice)
        assertEquals("No effect", GraphPage(analyst.analyze(direct(0.0))).size)
    }

    @Test
    fun `the graph decides validity even when bias happens to be zero`() {
        val editor = GraphEditor(study("G -> T G -> Y T -> Y"))
        editor.setEffect(2, 0, 0.0)
        val result = analyst.analyze(editor.inputs)
        assertEquals(result.effect, result.current.coefficient)
        assertFalse("this bias" in GraphPage(result).notice)
        assertFalse(result.current.isValid)
        assertEquals(NoSize.BIASED, result.current.noSize)
        assertNull(result.current.peopleNeeded)
        assertEquals(listOf(2), result.best?.adjusted)
        assertEquals(listOf(GraphArrow(0, 1)), result.effectArrows)
        assertEquals(2, result.mainFault?.fix)
    }

    @Test
    fun `less than a thousandth of unexplained variance withholds every estimate`() {
        assertNull(analyst.analyze(direct(0.99949)).impossible)
        val editor = GraphEditor(study("G -> T G -> Y T -> Y"))
        editor.setEffect(2, 0, 0.9995)
        val result = analyst.analyze(editor.inputs)
        assertEquals(0, result.impossible?.variable)
        assertEquals(0.9995 * 0.9995, result.impossible?.explained)
        assertNull(result.effect)
        assertEquals(listOf(true, false), result.choices.map { it.isValid })
        assertEquals(ChoiceFaultKind.COMMON_CAUSE, result.mainFault?.kind)
        for (choice in result.choices) {
            assertNull(choice.coefficient)
            assertNull(choice.spread)
            assertNull(choice.power)
            assertNull(choice.peopleNeeded)
            assertEquals(NoSize.IMPOSSIBLE, choice.noSize)
        }
    }

    @Test
    fun `ten eligible variables give every subset with stable ties in declaration order`() {
        val variables = (12 downTo 0).map { GraphVariable(it, "V$it", isMeasured = it != 0) }
        val result = analyst.analyze(CausalInputs(CausalGraph(variables), 12, 11, listOf(1, 10)))
        assertTrue(result.hasAllChoices)
        assertEquals(1024, result.choices.size)
        assertEquals(
            1024,
            result.choices
                .map { it.adjusted }
                .distinct()
                .size,
        )
        assertEquals(listOf(10, 1), result.current.adjusted)
        assertEquals(emptyList(), result.best?.adjusted)
        assertEquals(
            (10 downTo 1).toList(),
            result.choices
                .drop(1)
                .take(10)
                .map { it.adjusted.single() },
        )
        assertEquals(listOf(10, 9), result.choices[11].adjusted)
    }

    @Test
    fun `a tie in required size goes to higher power before declaration order`() {
        val editor = GraphEditor(study("T -> Y A -> Y B -> Y"))
        editor.setEffect(3, 1, 0.200001)
        val singles = analyst.analyze(editor.inputs).choices.filter { it.adjusted.size == 1 }
        assertEquals(listOf(3, 2), singles.map { it.adjusted.single() })
        assertEquals(assertNotNull(singles.first().peopleNeeded), singles.last().peopleNeeded)
        assertTrue(assertNotNull(singles.first().power) > assertNotNull(singles.last().power))
        // Differences that vanish at twelve decimal places do not break the tie.
        editor.setEffect(3, 1, 0.20000000000000004)
        val tied = analyst.analyze(editor.inputs).choices.filter { it.adjusted.size == 1 }
        assertEquals(listOf(2, 3), tied.map { it.adjusted.single() })
    }

    @Test
    fun `only arrows on a directed path contribute to the tutoring effect`() {
        val analysis = analyst.analyze(tutoringStudy())
        assertEquals(0.12 + 0.4 * 0.2, analysis.effect)
        assertEquals(setOf(3 to 4, 4 to 5, 3 to 5), analysis.effectArrows.map { it.from to it.to }.toSet())
        val reversed = analyst.analyze(study("Y -> T"))
        assertTrue(reversed.effectArrows.isEmpty())
        assertEquals(ChoiceFaultKind.REVERSED, reversed.obstacle?.kind)
        val mediated = analyst.analyze(study("T -> M M -> Y M -> K K [adjusted]"))
        val fault = assertNotNull(mediated.mainFault)
        assertEquals(ChoiceFaultKind.MEDIATOR_RESULT, fault.kind)
        assertEquals(listOf(2), fault.sources)
        assertEquals(3, fault.fix)
    }

    @Test
    fun `random assignment can increase the outcome spread and shrink the standardized effect`() {
        val editor = GraphEditor(tutoringStudy())
        editor.setMeasured(0, false)
        editor.setEffect(0, 5, -0.4)
        val random = analyst.analyze(editor.inputs).remedies.single { it.isRandom }
        assertTrue(
            random.inputs.graph.arrows
                .none { it.to == 3 },
        )
        // Removing the negative cross term raises the score variance from 1 to 1.064.
        assertEquals(
            0.12 / sqrt(1.064),
            random.inputs.graph
                .arrow(3, 5)
                .effect,
            1e-15,
        )
        assertEquals(167, random.choice.peopleNeeded)
        assertEquals(0.7561985276756911, assertNotNull(random.choice.power), 1e-9)
    }

    private fun sixPaths(): CausalGraph {
        val body = (1..6).joinToString(" ") { "A$it -> T A$it -> B$it B$it -> Y" }
        return study("T -> Y $body").graph
    }

    @Test
    fun `above ten a tied current choice precedes the minimal sets as in dotnet`() {
        val paths = sixPaths()
        val graph = CausalGraph(paths.variables, paths.arrows.map { it.copy(effect = 0.0) })
        val allA = (2..12 step 2).toList()
        val allB = (3..13 step 2).toList()
        val initial = analyst.analyze(CausalInputs(graph, 0, 1))
        val selected = analyst.analyze(CausalInputs(graph, 0, 1, allB))

        // CausalAnalyst.GetUsefulSets in .NET emits the current set before the minimal sets.
        // Its stable sort preserves this order only when the ranking criteria tie.
        assertFalse(selected.hasAllChoices)
        assertEquals(allA, initial.best?.adjusted)
        assertEquals(allB, selected.best?.adjusted)
        assertEquals(initial.best?.power, selected.best?.power)
        assertEquals(initial.best?.peopleNeeded, selected.best?.peopleNeeded)
    }

    @Test
    fun `above ten include the first fifty minimal sets plus the optimum and current choice`() {
        // Each of six paths can be blocked at A or B. The optimum uses all B variables,
        // which is the last of the 64 minimal sets and outside the first fifty.
        val graph = sixPaths()
        val current = listOf(2, 4)
        val inputs = CausalInputs(graph, 0, 1, current)
        val result = analyst.analyze(inputs)
        val firstFifty =
            (0 until 50).map { mask ->
                (0..5).map { i -> 2 + 2 * i + ((mask shr (5 - i)) and 1) }
            }
        val optimum = (3..13 step 2).toList()
        val all = (2..13).toList()
        val expected = firstFifty + listOf(optimum, all, current, emptyList()) + all.map { listOf(it) }
        assertFalse(result.hasAllChoices)
        assertEquals(4096, result.choiceCount)
        assertEquals(expected.size, result.choices.size)
        assertEquals(expected.toSet(), result.choices.map { it.adjusted }.toSet())
        assertEquals(optimum, result.best?.adjusted)
        assertEquals(current, result.current.adjusted)
    }

    @Test
    fun `a partial list of predictions is distinct from the comparison limit`() {
        val graph = CausalGraph((0..14).map { GraphVariable(it, "V$it") })
        val result = analyst.analyze(CausalInputs(graph, 0, 1))
        assertFalse(result.hasAllPredictions)
        assertEquals(100, result.predictions.size)
        assertEquals(100, result.predictions.distinct().size)
        assertEquals(Prediction(0, 1, emptyList()), result.predictions.first())
        assertEquals(14, result.choices.size)
        val page = GraphPage(result)
        assertTrue("Partial list" in page.comparison && "Partial list" in page.predictionCount)
        assertEquals(100, page.predictions.size)
        assertTrue(page.predictionCount in page.report().html)
    }

    @Test
    fun `a fault names the parents of the collider opened by the suggested removal`() {
        // The path meets A first, but B (or its child D) is the first adjustment in declaration order.
        for (adjusted in listOf("B", "D")) {
            val inputs = study("$adjusted [adjusted] A [adjusted] T -> Y T <- V -> A <- U -> B <- W -> Y B -> D")
            val current = analyst.analyze(inputs).current
            val fault = current.faults.single()

            assertEquals(ChoiceFaultKind.COLLIDER, fault.kind)
            assertEquals(adjusted, inputs.graph[fault.variable].name)
            assertEquals(fault.variable, fault.fix)
            assertEquals(listOf("U", "W"), fault.sources.map { inputs.graph[it].name })
        }
    }

    @Test
    fun `a hidden variable can make it wrong both to adjust and to omit`() {
        val result = analyst.analyze(study("A [latent] B [latent] A -> T A -> C B -> C B -> Y C -> T T -> Y"))
        assertFalse(result.hasAnswer)
        assertNull(result.best)
        val obstacle = assertNotNull(result.obstacle)
        assertEquals(ChoiceFaultKind.COLLIDER, obstacle.kind)
        assertNull(obstacle.fix)
        assertEquals(listOf("A", "B"), obstacle.sources.map { result.inputs.graph[it].name })
    }

    @Test
    fun `when no single measurement works try them all and preserve positions in both remedies`() {
        val inputs = study("A [latent] B [latent] A -> T A -> Y B -> T B -> Y T -> Y")
        val first = analyst.analyze(inputs)
        assertEquals(listOf(false, true), first.remedies.map { it.isRandom })
        assertTrue(first.remedies.all { it.measured == null && it.choice.isValid })
        val editor = GraphEditor(inputs)
        editor.move(2, 0.1, 0.9)
        val moved = analyst.analyze(editor.inputs)
        assertSame(first.current, moved.current)
        assertSame(editor.inputs, moved.inputs)
        for (remedy in moved.remedies) {
            assertEquals(0.1, remedy.inputs.graph[2].x)
            assertEquals(0.9, remedy.inputs.graph[2].y)
            assertEquals(!remedy.isRandom, remedy.inputs.graph[2].isMeasured)
            assertEquals(remedy.choice, CausalAnalyst().analyze(remedy.inputs).current)
        }
        editor.setPlan(200.0, 80.0)
        assertNotEquals(first.current.power, analyst.analyze(editor.inputs).current.power)
    }

    @Test
    fun `reject incomplete inputs and never cache a canceled comparison`() {
        assertFailsWith<IllegalArgumentException> { analyst.analyze(CausalInputs()) }
        val inputs = study("T -> Y A B C D")
        var checks = 0
        assertFailsWith<CancellationException> { analyst.analyze(inputs) { ++checks == 5 } }
        assertEquals(16, analyst.analyze(inputs).choices.size)
    }
}
