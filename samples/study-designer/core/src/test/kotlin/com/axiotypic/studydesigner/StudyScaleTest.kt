package com.axiotypic.studydesigner

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// Acceptance examples from axiotypic-dotnet #2514.
class StudyScaleTest {
    private val planner = StudyPlanner()

    @Test
    fun `the graph accepts decimal commas and exponents but rejects type suffixes`() {
        assertEquals(1.25e-9, TestFields(spread = "1,25e-9").outcomeSd)
        assertTrue(TestFields(spread = "1f").outcomeSd.isNaN())
    }

    private fun plan(
        fields: TestFields,
        kind: MeansStudy = StudyDesign.TWO_GROUPS,
    ): StudyPlan = planner.plan(assertNotNull(MeansInputs(kind, fields).inputs()))

    @Test
    fun `changing units does not change power or the first size that actually reaches the target`() {
        val fields =
            TestFields(
                gain = "2e-10",
                spread = "5e-10",
                gainSd = null,
                size = "99",
                level = "0.05",
                twoSided = true,
            )
        val small = plan(fields)
        assertEquals("80.0%", small.chances.first().second)
        assertTrue(small.result.power < 0.8)
        assertEquals(100, small.sizes.power.size)
        assertTrue("2 × 10⁻¹⁰" in small.report.markdown)
        assertTrue("5 × 10⁻¹⁰" in small.report.html)
        for (scale in listOf("", "e-150", "e150")) {
            val other = plan(fields.copy(gain = "2$scale", spread = "5$scale"))
            assertEquals(small.result.power, other.result.power, 1e-13)
            assertEquals(small.sizes.power.size, other.sizes.power.size)
            for (chart in other.charts) {
                assertTrue(chart.last > chart.first)
                assertTrue(chart.highest.isFinite() && chart.highest > 0)
                assertTrue(chart.lines.all { line -> line.points.all { it.x.isFinite() && it.y.isFinite() } })
                assertEquals(chart.ticks.size, chart.ticks.distinctBy { it.text }.size)
            }
        }
    }

    @Test
    fun `five sigma retains the normal tail through the size search`() {
        val fields =
            TestFields(
                gain = "0.6",
                spread = "1",
                gainSd = null,
                size = "100",
                useSigma = true,
                sigma = "5",
            )
        val study = plan(fields, StudyDesign.ONE_GROUP)
        assertEquals(2.866515718791946e-7, study.inputs.level, 1e-20)
        assertEquals("73.3%", study.chances.first().second)
        assertEquals(108, study.sizes.power.size)
        assertTrue("5 sigma" in study.report.markdown)
        val rounded = plan(fields.copy(useSigma = false, level = "2.9e-7"), StudyDesign.ONE_GROUP)
        assertEquals(107, rounded.sizes.power.size)
        val both = plan(fields.copy(twoSided = true), StudyDesign.ONE_GROUP)
        assertEquals(2 * study.inputs.level, both.inputs.level)
        val direct = plan(fields.copy(useSigma = false, level = study.inputs.level.toString()), StudyDesign.ONE_GROUP)
        assertEquals(study.result, direct.result)
    }

    @Test
    fun `a fresh plan does not assume which scale a researcher uses`() {
        val blank = StudyDraft().inputs
        assertEquals("", blank.form.values[Field.SPREAD])
        assertEquals("", blank.form.values[Field.GAIN_SD])
        val fields = StudyDesign.example().fields

        fun problems(input: TestFields) = MeansInputs(fields = input).problems.keys
        for (value in listOf("0", "-1", "NaN", "Infinity", "1e-", "1f", "0x1p0", "1e999", "1e-999")) {
            assertTrue(Field.SPREAD in problems(fields.copy(spread = value)))
            assertTrue(Field.GAIN in problems(fields.copy(gain = value)))
            assertTrue(Field.GAIN_SD in problems(fields.copy(gainSd = value)))
            assertTrue(Field.SIGMA in problems(fields.copy(useSigma = true, sigma = value)))
        }
        assertEquals(setOf(Field.GAIN), problems(fields.copy(gain = "1e11")))
        assertEquals(setOf(Field.GAIN_SD), problems(fields.copy(gainSd = "1e-22")))
        assertEquals(setOf(Field.LEVEL), problems(fields.copy(level = "1e-13")))
        assertEquals(setOf(Field.SIGMA), problems(fields.copy(useSigma = true, sigma = "8")))
        assertEquals(setOf(Field.SIGMA), problems(fields.copy(useSigma = true, sigma = "0.5", twoSided = true)))
        assertTrue(plan(fields.copy(twoSided = true, level = "2e-12")).charts.size == 5)
    }
}
