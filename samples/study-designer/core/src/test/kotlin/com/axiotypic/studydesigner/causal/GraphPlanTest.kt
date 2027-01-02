package com.axiotypic.studydesigner.causal

import com.axiotypic.statistics.NormalEffects
import com.axiotypic.studydesigner.RegressionInputs
import com.axiotypic.studydesigner.StudyDesign
import com.axiotypic.studydesigner.StudyDraft
import com.axiotypic.studydesigner.StudyPlanner
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GraphPlanTest {
    private val cases =
        Json
            .parseToJsonElement(
                File("../../../test-data/axiotypic-dotnet/study-designer-graphs.json").readText(),
            ).jsonObject

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

    private fun JsonObject.compare(
        key: String,
        value: Double?,
    ) {
        val tolerance =
            cases
                .getValue("tolerances")
                .jsonObject
                .text(key)
                .toDouble()
        assertEquals(text(key).toDouble(), assertNotNull(value), tolerance, key)
    }

    @TestFactory
    fun transfers() =
        cases.getValue("analyses").jsonArray.flatMap { item ->
            val case = item.jsonObject
            case.getValue("plans").jsonArray.map { entry ->
                dynamicTest(case.text("name")) {
                    val inputs = GraphFile.read(case.getValue("study").toString()).inputs
                    val analysis = CausalAnalyst().analyze(inputs)
                    val expected = entry.jsonObject
                    val before = expected.getValue("before").jsonObject
                    val sd = before.text("standardDeviation").toDoubleOrNull()
                    val uncertain = before.text("gainIsUncertain").toBooleanStrict()
                    val transfer = analysis.toPlan(sd, uncertain)
                    if (expected["inputs"] == JsonNull) {
                        assertNull(transfer)
                        return@dynamicTest
                    }
                    val opened = StudyDraft().open(assertNotNull(transfer))
                    val back = opened.choose(StudyDesign.TWO_GROUPS).choose(StudyDesign.REGRESSION)
                    val form = assertIs<RegressionInputs>(back.inputs)
                    assertEquals(transfer, form)
                    val request = assertNotNull(form.inputs(), form.problems.toString())
                    val regression = form.regression
                    assertEquals(StudyDesign.REGRESSION, form.kind)
                    with(expected.getValue("inputs").jsonObject) {
                        assertEquals(text("cause"), regression.cause)
                        assertEquals(text("outcome"), regression.outcome)
                        assertEquals(
                            getValue("adjusted").jsonArray.map { it.jsonPrimitive.content },
                            regression.adjusted,
                        )
                        assertEquals(text("lowersOutcome").toBoolean(), regression.lowersOutcome)
                        compare("spread", regression.spread)
                        compare("standardDeviation", request.spread)
                        compare("gain", request.gain)
                        assertEquals(text("gainIsUncertain").toBoolean(), form.fields.gainIsUncertain)
                        compare("gainStandardDeviation", form.fields.gainSd?.toDouble())
                        assertEquals(
                            form.fields.gainSd
                                ?.takeIf { uncertain }
                                ?.toDouble(),
                            request.gainSd,
                        )
                        compare("level", request.level)
                        compare("targetPercent", request.targetPercent)
                        assertEquals(text("people").toInt(), request.size)
                        assertEquals("pValue", text("analysis"))
                        assertEquals(text("claim") == "gainOrLoss", request.twoSided)
                    }
                    val plan = StudyPlanner().plan(request)
                    with(expected.getValue("results").jsonObject) {
                        assertEquals(text("degreesOfFreedom").toDouble(), plan.result.degreesOfFreedom)
                        compare("power", plan.result.power)
                        if (getValue("success") == JsonNull) {
                            assertNull(plan.assurance)
                            assertNull(plan.sizes.assurance)
                        } else {
                            compare("success", plan.assurance)
                        }
                        compare("standardError", plan.result.standardError)
                        compare("criticalEstimate", plan.result.criticalEstimate)
                        compare("smallestGain", plan.smallestGain)
                        for ((key, actual) in listOf(
                            "sizeForPower" to plan.sizes.power,
                            "sizeForSuccess" to plan.sizes.assurance,
                        )) {
                            if (getValue(key) == JsonNull) {
                                assertNull(actual)
                                continue
                            }
                            assertNotNull(actual)
                            val size = getValue(key).jsonObject
                            if (key == "sizeForSuccess") size.compare("ceiling", actual.ceiling)
                            assertEquals(size.text("size").toIntOrNull(), actual.size)
                            assertEquals(
                                size.text("status").lowercase(),
                                actual.status.name
                                    .replace("_", "")
                                    .lowercase(),
                            )
                        }
                    }
                    assertEquals(assertNotNull(analysis.current.power), plan.result.power, 1e-9)
                    assertTrue(plan.curve.first().size == regression.adjusted.size + 4)
                    assertTrue(regression.cause in plan.report.markdown)
                    assertTrue(regression.outcome in plan.report.html)
                }
            }
        }

    @Test
    fun `the tutoring regression matches the small one and two sided studies in dotnet`() {
        val form = assertNotNull(CausalAnalyst().analyze(tutoringStudy()).toPlan(10.0))
        val inputs = assertNotNull(form.copy(fields = form.fields.copy(size = "12")).inputs())
        val planner = StudyPlanner()
        val one = planner.plan(inputs)
        assertEquals(0.0974730149348409, one.result.power, 1e-9)
        assertEquals(3.1284813229573847, one.result.exaggeration, 1e-9)
        assertEquals(0.10868495082086084, assertNotNull(one.assurance), 1e-9)
        val both = planner.plan(inputs.copy(twoSided = true))
        assertEquals(0.05727006063062786, both.result.power, 1e-9)
        val gainOnly = inputs.copy(level = inputs.level / 2).test()
        assertEquals(gainOnly.power(12, inputs.gain), both.result.power * (1 - both.result.wrongSignRate), 1e-12)
        assertEquals(gainOnly.assurance(12, NormalEffects(2.0, 1.0)), both.assurance)
    }

    @Test
    fun `the short report includes the rejected choice and the remedies can each be undone`() {
        val editor = GraphEditor(tutoringStudy())
        val analyst = CausalAnalyst()
        editor.adjustFor(listOf(4, 6))
        val page = GraphPage(analyst.analyze(editor.inputs))
        assertEquals(32, page.choices.size)
        assertTrue("<td>Practice, Survey reply</td>" in page.report().html)
        assertTrue("More people cannot remove this bias" in page.notice)
        editor.undo()
        editor.setMeasured(0, false)
        val blocked = GraphPage(analyst.analyze(editor.inputs))
        assertEquals(2, blocked.remedies.size)
        assertNull(blocked.analysis.toPlan(10.0))
        for (remedy in blocked.analysis.remedies) {
            editor.replaceStudy(remedy.inputs)
            assertNotNull(analyst.analyze(editor.inputs).toPlan(10.0))
            editor.undo()
            assertEquals(blocked.analysis.inputs, editor.inputs)
        }
    }

    @Test
    fun `transfer requires a valid choice a positive spread and a nonzero effect`() {
        val study = CausalAnalyst().analyze(tutoringStudy())
        assertEquals(
            "85.12%",
            StudyPlanner()
                .plan(assertNotNull(study.toPlan(10.0)?.inputs()))
                .chances
                .first()
                .second,
        )
        for (choice in study.choices) {
            assertEquals(choice.isValid, study.copy(current = choice).toPlan(10.0) != null)
        }
        for (effect in listOf(1e-9, -1e-9, 0.0, null)) assertNull(study.copy(effect = effect).toPlan(10.0))
        assertNull(study.copy(current = study.current.copy(spread = 0.0)).toPlan(10.0))
        val tiny = assertNotNull(study.copy(effect = 1.1e-9).toPlan(0.001))
        assertEquals("0.001", tiny.fields.spread)
        assertEquals(1.1e-12, tiny.fields.gain.toDouble())
        val scaled = assertNotNull(study.toPlan(5e-10))
        assertEquals(1e-10, scaled.fields.gain.toDouble())
        assertEquals(5e-11, scaled.fields.gainSd?.toDouble())
        assertEquals(
            "85.12%",
            StudyPlanner()
                .calculate(scaled)
                .chances
                .first()
                .second,
        )
        assertNotNull(tiny.inputs())
        assertNull(tiny.copy(fields = tiny.fields.copy(size = "5")).inputs())
    }
}
