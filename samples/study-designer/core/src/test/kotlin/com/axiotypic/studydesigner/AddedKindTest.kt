package com.axiotypic.studydesigner

import com.axiotypic.statistics.standardNormalQuantile
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

// The extra study in the .NET module tests. It has no t test, gain, target or chart.
internal object PrecisionStudy : StudyKind {
    override val id = "precision"
    override val title = "How precise a mean is"

    override fun create() = PrecisionInputs()
}

internal data class PrecisionInputs(
    val people: String = "",
    val spreads: List<String> = listOf("10", "20"),
) : StudyInputs {
    override val kind = PrecisionStudy
    private val measures = listOf("Reading", "Spelling")
    override val problems =
        buildMap {
            if (people.isEmpty()) {
                put("people", "Enter the number of people.")
            } else if (people.toIntOrNull() !in 2..1000) {
                put("people", "Enter a whole number from 2 to 1,000.")
            }
            for ((name, text) in measures.zip(spreads)) {
                val sd = text.toDoubleOrNull()
                if (sd == null || !sd.isFinite() || sd <= 0) put(name, "Enter two numbers above 0.")
            }
        }

    override val form get() =
        StudyForm(
            listOf(
                FormSection(
                    "The study",
                    listOf(
                        FormField("people", "People", FieldType.WHOLE, promptWhenEmpty = true),
                        FormTable(
                            "How much people differ",
                            listOf("SD"),
                            measures.map { it to listOf(FormField(it, "$it SD")) },
                        ),
                    ),
                ),
            ),
            mapOf("people" to people) + measures.zip(spreads),
        ) { key, text ->
            if (key == "people") {
                copy(people = text)
            } else {
                copy(spreads = spreads.toMutableList().apply { set(measures.indexOf(key), text) })
            }
        }

    override fun calculate(planner: StudyPlanner): StudyPage {
        val scale = standardNormalQuantile(0.975) / sqrt(people.toInt().toDouble())
        val scores = measures.zip(spreads.map(String::toDouble))
        return StudyPage(
            assumptions =
                listOf("Design" to kind.title, "People" to people) +
                    scores.map { (name, sd) -> "Standard deviation of $name" to "${entered(sd)} points" },
            chances = scores.map { (name, sd) -> name to rounded(scale * sd) },
            code =
                buildString {
                    appendLine("import com.axiotypic.statistics.standardNormalQuantile")
                    appendLine("fun main() {")
                    appendLine("    val scale = standardNormalQuantile(0.975) / kotlin.math.sqrt(${people.toInt()}.0)")
                    for ((name, sd) in scores) {
                        appendLine("    System.out.printf(java.util.Locale.US, \"$name: %.2f%n\", scale * $sd)")
                    }
                    appendLine("}")
                },
        )
    }
}

class AddedKindTest {
    @Test
    fun `an empty people field still has a prompt when the reading spread is zero`() {
        val inputs = PrecisionStudy.create().form.edit("Reading", "0")
        val form = inputs.form
        val items = form.sections.single().items
        val people = items.first() as FormField
        val reading =
            (items.last() as FormTable)
                .rows
                .first()
                .second
                .single()

        fun inline(field: FormField) = field.inlineProblem(form.values.getValue(field.key), inputs.problems)
        assertEquals("Enter the number of people.", inputs.problems[people.key])
        assertNull(inline(people))
        assertEquals("Enter two numbers above 0.", inline(reading))
        val invalid = form.edit("people", "1.5")
        assertEquals("Enter a whole number from 2 to 1,000.", people.inlineProblem("1.5", invalid.problems))
    }

    @Test
    fun `a new kind supplies its own inputs results and report`() {
        val extra: StudyKind = PrecisionStudy
        val planner = StudyPlanner()
        assertFailsWith<IllegalArgumentException> { planner.calculate(extra.create()!!) }
        val page = planner.calculate(PrecisionInputs("100"))
        assertEquals(listOf("Reading" to "1.96", "Spelling" to "3.92"), page.chances)
        assertTrue("| Standard deviation of Spelling | 20 points |" in page.report.markdown)
        assertTrue("<td>Reading</td><td>1.96</td>" in page.report.html)
        assertTrue("Chances by size" !in page.report.markdown)
    }
}
