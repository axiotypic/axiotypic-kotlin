package com.axiotypic.studydesigner

import com.axiotypic.studydesigner.causal.RegressionDesign
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class StudyPlannerTest {
    private val example = StudyDesign.example().fields

    private fun TestFields.inputs() = MeansInputs(fields = this).inputs()

    private val TestFields.problems get() = MeansInputs(fields = this).problems

    @Test
    fun `four people fall short of 92 percent power at a low significance level`() {
        val form =
            PlanForm(
                design = StudyDesign.REGRESSION,
                regression = RegressionDesign("Cause", "Outcome", emptyList(), 1.0, false),
                gain = "1000",
                spread = "1",
                gainSd = null,
                size = "4",
                level = "0.000001",
                target = "92",
            )
        val plan = StudyPlanner().plan(assertNotNull(form.inputs()))
        // Condition on the cause and the normal error, then use the chi-squared CDF for
        // the residual variance. Integrating those two inputs in SciPy gives these powers.
        assertEquals(0.910557352454291, plan.result.power, 1e-9)
        assertEquals(5, plan.sizes.power.size)
        assertEquals(0.999976465830178, plan.sizes.power.probability, 1e-9)
    }

    @Test
    fun `a two sided regression resolves narrow tails at the edge and inside the angle range`() {
        val level = 1e-6
        val test = RegressionTest(6, 2, 1.0, true, level)
        // With two residual degrees of freedom the chance of missing both tails, given
        // numerator N and cutoff c, is exp(-N²/c²). Averaging first over the normal error
        // and then over the chi-squared variation in the cause gives this exact check.
        for (gain in listOf(0.0, 1.0, 100.0, 1000.0, 10_000.0)) {
            val miss = (1 - level) / (1 + gain * gain * level * (2 - level)).pow(1.5)
            assertEquals(1 - miss, test.power(gain), 1e-11, "gain=$gain")
        }
        val result = test.result(1000.0)
        assertEquals(0.000384899826634795, test.density(result.criticalEstimate, 1000.0), 1e-12)
        assertEquals(807.5503913950204, result.exaggeration * result.power * 1000, 1e-8)
    }

    @Test
    fun `study size cannot be rounded or read as a decimal`() {
        for (size in listOf("10,000", "2.0000000000000001")) {
            assertEquals(setOf(Field.SIZE), example.copy(size = size).problems.keys)
        }
        assertEquals(10000, example.copy(gain = "5,5", size = " 10000 ").inputs()?.size)
    }

    @Test
    fun `narrow charts distinguish ticks even when rounded endpoints differ`() {
        val line = Line("Gain", Ink.POWER, listOf(Point(4993.2, 0.0), Point(5006.8, 1.0)))
        val chart = Chart("Gain", "", "Points", listOf(line))
        assertEquals(listOf("4993", "4997", "5000", "5003", "5007"), chart.ticks.map { it.text })
    }

    @Test
    fun `rounding the assurance ceiling preserves its relation to the target`() {
        val inputs = assertNotNull(example.copy(gain = "0.6", gainSd = "1", target = "72.58").inputs())
        val plan = StudyPlanner().plan(inputs)
        assertTrue("No size" in assertNotNull(plan.notice))
        assertTrue("72.575%" in assertNotNull(plan.notice))
        assertTrue("72.575%" in plan.charts[1].description)
        assertTrue("72.6%" !in plan.report.markdown)
        assertEquals("just above 72.58%", inputs.ceilingLabel(inputs.target + 0.000001))
        assertEquals("just below 72.58%", inputs.ceilingLabel(inputs.target - 0.000001))
        assertEquals("72.58%", inputs.ceilingLabel(inputs.target))
    }

    @Test
    fun `incomplete inputs explain what to change and never produce a plan`() {
        assertEquals(setOf(Field.GAIN, Field.SPREAD, Field.GAIN_SD), TestFields().problems.keys)
        val invalid = TestFields(gain = "-1", size = "2.5", spread = "NaN", gainSd = "0", level = "0.5", target = "20")
        assertEquals(
            setOf(Field.GAIN, Field.GAIN_SD, Field.SPREAD, Field.SIZE, Field.LEVEL, Field.TARGET),
            invalid.problems.keys,
        )
        assertNull(invalid.inputs())
        assertNull(example.copy(level = "0.05", target = "5").inputs())
        assertNotNull(example.copy(gain = "0.001", gainIsUncertain = false, size = "100000", target = "99.9").inputs())
        assertEquals("95.2%", assertNotNull(example.copy(target = "95.2").inputs()).targetLabel)
    }

    @Test
    fun `impossible and over the search limit need different advice`() {
        val planner = StudyPlanner()
        val ceiling = planner.plan(checkNotNull(example.copy(target = "98").inputs()))
        assertTrue("No size" in assertNotNull(ceiling.notice))
        assertTrue("95.2%" in ceiling.report.markdown && "4.8%" in ceiling.report.html)
        val large = planner.plan(ceiling.inputs.copy(gain = 0.05, gainSd = 0.025, targetPercent = 80.0))
        assertTrue("1,000,000" in assertNotNull(large.notice))
        assertTrue("No size" !in large.report.html)
    }

    @Test
    fun `a changed range or spread replaces the curve and the report tracks the selected size`() {
        val planner = StudyPlanner()
        val plan = planner.plan(checkNotNull(example.copy(gainIsUncertain = false).inputs()))
        val far = planner.plan(plan.inputs.copy(size = 600))
        val other = planner.plan(far.inputs.copy(spread = 12.0))
        assertNotSame(plan.curve, far.curve)
        assertNotSame(far.curve, other.curve)
        assertTrue(far.curve.last().size >= 600)
        assertTrue("| 600 |" in far.report.markdown && "<td>600</td>" in far.report.html)
        assertTrue("Assurance" !in far.report.markdown)
        assertTrue("&gt;99.9%" in far.report.html)
    }

    @Test
    fun `two groups distinguish the gain as planned from uncertainty about the gain`() {
        val planner = StudyPlanner()
        val plan = planner.plan(assertNotNull(example.inputs()))
        assertEquals("80.1%", percent(plan.result.power))
        assertEquals("66.7%", percent(assertNotNull(plan.assurance)))
        assertEquals(64, plan.sizes.power.size)
        assertEquals(148, plan.sizes.assurance?.size)
        assertTrue(plan.table.rows.contains(listOf("64", "80.1%", "66.7%")))
        assertEquals("People per group", plan.table.headings.first())
        assertEquals(4, plan.charts.size)
        assertEquals(listOf("0", "50", "100", "150", "200"), plan.charts[1].ticks.map { it.text })
        val found =
            plan.charts[2]
                .lines
                .last()
                .points
        assertTrue(found.any { it.x == 0.0 })
        assertTrue(found.filter { it.x <= 0.0 }.all { it.y == 0.0 })
        val foundShare = found.zipWithNext().sumOf { (a, b) -> (b.x - a.x) * (a.y + b.y) / 2 }
        assertEquals(assertNotNull(plan.assurance), foundShare, 0.001)
        val next = planner.plan(plan.inputs.copy(size = 70))
        assertSame(plan.sizes, next.sizes)
        assertSame(plan.curve, next.curve)
        assertSame(plan.curve, planner.plan(plan.inputs.copy(size = 175)).curve)
        assertTrue(next.result.power > plan.result.power)
        val fixed = planner.plan(plan.inputs.copy(gainSd = null))
        assertNull(fixed.assurance)
        assertEquals(3, fixed.charts.size)
        assertEquals("4.99", rounded(fixed.smallestGain))
    }
}
