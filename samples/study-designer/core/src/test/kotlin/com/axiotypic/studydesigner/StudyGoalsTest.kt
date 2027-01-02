package com.axiotypic.studydesigner

import com.axiotypic.studydesigner.causal.CausalAnalyst
import com.axiotypic.studydesigner.causal.toPlan
import com.axiotypic.studydesigner.causal.tutoringStudy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// Examples and review cases from axiotypic-dotnet #2602.
class StudyGoalsTest {
    private val example = StudyDesign.example().fields
    private val planner = StudyPlanner()

    private fun plan(
        fields: TestFields,
        kind: MeansStudy = StudyDesign.TWO_GROUPS,
    ) = planner.plan(assertNotNull(MeansInputs(kind, fields).inputs()))

    @Test
    fun `the precision curve passes through both markers even after editing a cached plan`() {
        val fields =
            example.copy(
                gainIsUncertain = false,
                size = "64000",
                level = "0.05",
                twoSided = true,
                narrowWidth = "0.22",
            )
        val study = plan(fields)
        assertEquals(63_709, study.sizes.precision?.size)
        assertEquals(0.9773851039488427, assertNotNull(study.narrow), 1e-9)
        for (current in listOf(study, plan(fields.copy(size = "63990", target = "75")))) {
            val line =
                current.charts
                    .single { it.title == "Precision by size" }
                    .lines
                    .single()
            assertTrue(assertNotNull(line.marker) in line.points)
            assertTrue(assertNotNull(line.targetMarker) in line.points)
            assertTrue(
                line.points.zipWithNext().all { (a, b) ->
                    a.x < b.x &&
                        (b.x - a.x == 1.0 || kotlin.math.abs(b.y - a.y) < 0.05)
                },
            )
        }
    }

    @Test
    fun `the first qualifying interval can precede a dip in probability`() {
        val study =
            plan(
                example.copy(
                    gainIsUncertain = false,
                    level = "0.0001",
                    twoSided = true,
                    narrowWidth = "11.9",
                    target = "0.01061",
                ),
                StudyDesign.ONE_GROUP,
            )
        assertEquals(3, study.sizes.precision?.size)
    }

    @Test
    fun `the minimum applies only to assurance and follows the direction and units`() {
        val words = StudyWords("thickness", "nm", "plates", decrease = true)
        val fields = example.copy(words = words, gainThatMatters = "2")
        val study = plan(fields)
        assertEquals(189, study.sizes.assurance?.size)
        assertEquals(64, study.sizes.power.size)
        assertEquals(0.6552858223607911, assertNotNull(study.assurance), 1e-9)
        assertTrue("Smallest decrease that matters (nm)" in study.report.markdown)
        assertTrue("at least 2 nm" in study.report.html)
        val plausible = study.charts.single { it.title.startsWith("Which plausible") }
        assertEquals(listOf(2.0), plausible.verticals)
        assertTrue(
            plausible.lines
                .last()
                .points
                .filter { it.x < 2 }
                .all { it.y == 0.0 },
        )
        val high = plan(fields.copy(target = "85"))
        assertTrue("84.1%" in assertNotNull(high.notice) && "below 2 nm" in high.notice)
        assertTrue("Wrong direction" !in high.report.markdown && "Narrow interval" !in high.report.markdown)
    }

    @Test
    fun `wrong direction is conditional on significance and width is the full interval`() {
        val fields = example.copy(twoSided = true, level = "0.05")
        val study = plan(fields)
        assertEquals(71, study.sizes.precision?.size)
        assertEquals("52.0%", study.chances.toMap()["Narrow interval"])
        assertTrue(study.table.rows.contains(listOf("64", "80.1%", "66.7%", "52.0%")))
        val small = plan(fields.copy(gain = "2", size = "20", gainIsUncertain = false))
        assertEquals("5.3%", small.chances.toMap()["Wrong direction"])
        assertTrue("Assurance" !in small.report.markdown)
        assertTrue("Over 1,000,000" in plan(fields.copy(narrowWidth = "0.05")).report.markdown)
    }

    @Test
    fun `hidden goals retain unfinished edits without blocking another study`() {
        val draft =
            StudyDraft()
                .open(StudyDesign.example())
                .edit(Field.MINIMUM, "-1")
                .edit(TWO_SIDED, "true")
                .edit(Field.WIDTH, "1e-")
        assertEquals(setOf(Field.MINIMUM, Field.WIDTH), draft.inputs.problems.keys)
        val fixed = draft.edit(UNCERTAIN, "false").edit(TWO_SIDED, "false").choose(StudyDesign.PAIRED)
        assertTrue(fixed.inputs.problems.isEmpty())
        assertTrue(
            fixed.inputs.form.hidden
                .containsAll(listOf(Field.MINIMUM, Field.WIDTH)),
        )
        val restored = fixed.edit(UNCERTAIN, "true").edit(TWO_SIDED, "true")
        assertEquals("-1", restored.inputs.form.values[Field.MINIMUM])
        assertEquals("1e-", restored.inputs.form.values[Field.WIDTH])
        assertEquals(draft.inputs.problems.keys, restored.inputs.problems.keys)
        assertTrue(
            restored
                .edit(Field.WIDTH, "7e-2")
                .edit(Field.MINIMUM, "2,5")
                .inputs.problems
                .isEmpty(),
        )
    }

    @Test
    fun `the tutoring regression matches the two independent reference calculations`() {
        val form = assertNotNull(CausalAnalyst().analyze(tutoringStudy()).toPlan(10.0))

        fun calculate(
            size: String,
            width: String,
        ): StudyPlan {
            val fields =
                form.fields.copy(
                    size = size,
                    level = "0.05",
                    twoSided = true,
                    gainThatMatters = "1",
                    narrowWidth = width,
                )
            return planner.plan(assertNotNull(form.copy(fields = fields).inputs()))
        }
        val large = calculate("150", "3")
        assertEquals(132, large.sizes.precision?.size)
        assertEquals(0.9586518410771161, assertNotNull(large.narrow), 1e-9)
        assertEquals(0.69541097590432, assertNotNull(large.assurance), 1e-9)
        assertEquals(5.532099481826542e-7, large.result.wrongSignRate, 1e-9)
        val small = calculate("12", "12")
        assertEquals(0.48206786992585593, assertNotNull(small.narrow), 1e-9)
        assertEquals(0.10324500632178192, assertNotNull(small.assurance), 1e-9)
        assertEquals(0.04787747518816476, small.result.wrongSignRate, 1e-9)
    }
}
