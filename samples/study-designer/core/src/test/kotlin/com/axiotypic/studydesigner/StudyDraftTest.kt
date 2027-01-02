package com.axiotypic.studydesigner

import com.axiotypic.studydesigner.causal.CausalAnalyst
import com.axiotypic.studydesigner.causal.toPlan
import com.axiotypic.studydesigner.causal.tutoringStudy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

// StudyDraftTests and AddedKindTests in the .NET sample.
class StudyDraftTest {
    private val draft = StudyDraft(StudyDesign.entries + PrecisionStudy).open(StudyDesign.example())

    @Test
    fun `only a graph can supply regression inputs and changing designs keeps the graph`() {
        assertEquals(StudyDesign.entries.dropLast(1), StudyDraft().kinds)
        assertFailsWith<IllegalArgumentException> { draft.choose(RegressionStudy) }
        val transfer = assertNotNull(CausalAnalyst().analyze(tutoringStudy()).toPlan(10.0))
        val opened = draft.open(transfer)
        assertEquals(StudyDesign.entries + PrecisionStudy, opened.kinds)
        assertEquals(transfer, opened.inputs)
        val paired = opened.choose(StudyDesign.PAIRED)
        val fields = assertIs<MeansInputs>(paired.inputs).fields
        assertEquals("2", fields.gain)
        assertEquals("150", fields.size)
        val back = paired.edit(Field.SIZE, "170").choose(RegressionStudy)
        val inputs = assertIs<RegressionInputs>(back.inputs)
        assertEquals("170", inputs.fields.size)
        assertEquals("Tutoring", inputs.regression.cause)
        assertEquals(transfer.regression, inputs.regression)
        assertEquals("150", transfer.fields.size)
    }

    @Test
    fun `an unrelated study keeps its own table without losing shared fields`() {
        val original = draft.edit(Field.GAIN, "6").edit(TWO_SIDED, "true").edit(Field.TARGET, "90")
        val extra = original.choose(PrecisionStudy)
        val items =
            extra.inputs.form.sections
                .single()
                .items
        assertEquals(FieldType.WHOLE, assertIs<FormField>(items.first()).type)
        assertEquals(listOf("SD"), assertIs<FormTable>(items.last()).columns)
        val bad = extra.edit("people", "1.5")
        assertEquals("Enter a whole number from 2 to 1,000.", bad.inputs.problems["people"])
        val changed = bad.edit("people", "100").edit("Spelling", "30")
        assertEquals(PrecisionInputs("100", listOf("10", "30")), changed.inputs)
        assertEquals(
            "5.88",
            StudyPlanner()
                .calculate(changed.inputs)
                .chances
                .last()
                .second,
        )
        val next = changed.choose(StudyDesign.ONE_GROUP)
        assertEquals(original.shared, next.shared)
        assertEquals(original.inputs, next.choose(StudyDesign.TWO_GROUPS).inputs)
        assertEquals(changed.inputs, next.choose(PrecisionStudy).inputs)
    }

    @Test
    fun `an unfinished or hidden value is not replaced with a default`() {
        val edit = draft.edit(Field.GAIN, "2,5").edit(Field.GAIN_SD, "").edit(UNCERTAIN, "false")
        val paired = edit.choose(StudyDesign.PAIRED)
        assertTrue(paired.inputs.problems.isEmpty())
        assertTrue(Field.GAIN_SD in paired.inputs.form.hidden)
        assertEquals("2,5", paired.inputs.form.values[Field.GAIN])
        val visible = paired.edit(UNCERTAIN, "true")
        assertEquals("", visible.inputs.form.values[Field.GAIN_SD])
        assertTrue(Field.GAIN_SD in visible.inputs.problems)
        assertSame(visible, visible.edit(Field.GAIN, "2,5"))
        assertSame(visible, visible.choose(StudyDesign.PAIRED))
    }

    @Test
    fun `custom words follow the design and keep unfinished edits`() {
        val study =
            draft
                .edit(Field.GAIN, "5")
                .edit(Field.COUNTED, "plates")
                .edit(Field.UNIT, "nm")
                .edit(Field.OUTCOME, "thickness")
                .edit(Field.DECREASE, "true")
        val paired = study.choose(StudyDesign.PAIRED)
        val page = StudyPlanner().calculate(paired.inputs)
        assertEquals("Pairs of plates", assertNotNull(page.table).headings.first())
        assertTrue("changes in thickness" in page.report.markdown)
        assertTrue("True decrease (nm)" in page.charts.last().axis)
        assertEquals(study.inputs, paired.choose(StudyDesign.TWO_GROUPS).inputs)
        for (value in listOf(" ", "x".repeat(61), "two\nlines")) {
            val invalid = paired.edit(Field.UNIT, value)
            assertEquals(value, invalid.inputs.form.values[Field.UNIT])
            assertEquals(setOf(Field.UNIT), invalid.inputs.problems.keys)
        }
    }

    @Test
    fun `the first kind supplies defaults and identifiers are unique`() {
        assertFailsWith<IllegalArgumentException> { StudyDraft(emptyList()) }
        assertFailsWith<IllegalArgumentException> { StudyDraft(listOf(RegressionStudy)) }
        assertFailsWith<IllegalArgumentException> { StudyDraft(listOf(PrecisionStudy, PrecisionStudy)) }
        assertFailsWith<IllegalArgumentException> { StudyDraft().open(PrecisionInputs("50")) }
    }
}
