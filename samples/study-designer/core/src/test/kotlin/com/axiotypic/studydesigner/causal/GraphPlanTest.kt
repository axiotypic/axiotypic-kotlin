package com.axiotypic.studydesigner.causal

import com.axiotypic.studydesigner.StudyDesign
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
                    val sd =
                        expected
                            .getValue("before")
                            .jsonObject
                            .text("standardDeviation")
                            .toDoubleOrNull()
                    val transfer = analysis.toPlan(sd)
                    if (expected["inputs"] == JsonNull) {
                        assertNull(transfer)
                        return@dynamicTest
                    }
                    val form = assertNotNull(transfer)
                    val request = assertNotNull(form.inputs(), form.problems.toString())
                    val regression = assertNotNull(request.regression)
                    assertEquals(StudyDesign.REGRESSION, request.design)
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
                        compare("gainStandardDeviation", request.gainSd)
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
                        compare("success", plan.assurance)
                        compare("standardError", plan.result.standardError)
                        compare("criticalEstimate", plan.result.criticalEstimate)
                        compare("smallestGain", plan.smallestGain)
                        val success = assertNotNull(plan.sizes.assurance)
                        getValue("sizeForSuccess").jsonObject.compare("ceiling", success.ceiling)
                        for ((key, actual) in listOf("sizeForPower" to plan.sizes.power, "sizeForSuccess" to success)) {
                            val size = getValue(key).jsonObject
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
            "85.13%",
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
        assertEquals("10", tiny.spread)
        assertNotNull(tiny.inputs())
        assertNull(tiny.copy(size = "5").inputs())
    }
}
