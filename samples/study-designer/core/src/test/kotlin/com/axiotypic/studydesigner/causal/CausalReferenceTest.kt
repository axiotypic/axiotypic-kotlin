package com.axiotypic.studydesigner.causal

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CausalReferenceTest {
    private fun read(file: String) =
        Json.parseToJsonElement(File("../../../test-data/axiotypic-dotnet/$file.json").readText()).jsonObject

    private val cases = read("study-designer-graphs")
    private val tolerances = cases.getValue("tolerances").jsonObject

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

    private fun JsonObject.names(key: String) = getValue(key).jsonArray.map { it.jsonPrimitive.content }

    @TestFactory
    fun factors() =
        read("linear_algebra").getValue("cholesky").jsonArray.map { item ->
            val case = item.jsonObject
            dynamicTest(case.text("name")) {
                val n = case.getValue("n").jsonPrimitive.int
                val values = case.getValue("a").jsonArray
                val expected = case.getValue("lower").jsonArray
                val lower = cholesky(n) { i, j -> values[i * n + j].jsonPrimitive.double }
                for (i in 0 until n) {
                    for (j in 0 until n) {
                        assertEquals(expected[i * n + j].jsonPrimitive.double, lower[i][j], 1e-12, "row $i, column $j")
                    }
                }
            }
        }

    @TestFactory
    fun analyses() =
        cases.getValue("analyses").jsonArray.map { item ->
            val case = item.jsonObject
            dynamicTest(case.text("name")) {
                val study = case.getValue("study").jsonObject
                val inputs = GraphFile.read(study.toString()).inputs
                if (case.text("name") == "tutoring") {
                    val example = tutoringStudy()
                    assertTrue(inputs.hasSameResults(example))
                    assertEquals(inputs.graph.variables, example.graph.variables)
                }
                val graph = inputs.graph
                val analysis = CausalAnalyst().analyze(inputs)
                case.compare("effect", analysis.effect)
                val problem = case["impossible"]?.jsonObject
                if (problem == null) {
                    assertNull(analysis.impossible)
                } else {
                    val actual = assertNotNull(analysis.impossible)
                    assertEquals(problem.text("variable"), graph[actual.variable].name)
                    problem.compare("explained", actual.explained)
                }
                val current = case.getValue("current").jsonObject
                checkChoice(current, analysis.current, graph)
                assertEquals(
                    current["noSize"]?.jsonPrimitive?.content?.lowercase(),
                    analysis.current.noSize
                        ?.name
                        ?.key(),
                )
                assertEquals(case["obstacle"] == null, analysis.hasAnswer)
                checkFault(case["obstacle"]?.jsonObject, analysis.obstacle, graph)
                assertTrue(analysis.hasAllChoices)
                assertEquals(analysis.choiceCount, analysis.choices.size)
                case["choices"]?.jsonArray?.let { choices ->
                    assertEquals(32, choices.size)
                    assertEquals(choices.size, analysis.choices.size)
                    choices.zip(analysis.choices).forEach { (expected, actual) ->
                        checkChoice(expected.jsonObject, actual, graph)
                    }
                    assertEquals(analysis.current, analysis.best)
                }
                val predictions = case.getValue("predictions").jsonArray
                assertTrue(analysis.hasAllPredictions)
                assertEquals(predictions.size, analysis.predictions.size)
                predictions.zip(analysis.predictions).forEach { (entry, prediction) ->
                    val expected = entry.jsonObject
                    assertEquals(expected.text("first"), graph[prediction.first].name)
                    assertEquals(expected.text("second"), graph[prediction.second].name)
                    assertEquals(expected.names("alike"), prediction.given.map { graph[it].name })
                }
                val remedies = case["remedies"]?.jsonArray.orEmpty()
                assertEquals(remedies.size, analysis.remedies.size)
                remedies.zip(analysis.remedies).forEach { (entry, remedy) ->
                    val expected = entry.jsonObject
                    val changed = remedy.inputs.graph
                    assertEquals(
                        expected["measure"]?.jsonPrimitive?.contentOrNull,
                        remedy.measured?.let { graph[it].name },
                    )
                    assertEquals(expected.getValue("random").jsonPrimitive.boolean, remedy.isRandom)
                    checkChoice(expected.getValue("choice").jsonObject, remedy.choice, changed)
                    val arrows = (expected["arrows"] ?: study.getValue("arrows")).jsonArray
                    assertEquals(arrows.size, changed.arrows.size)
                    arrows.zip(changed.arrows).forEach { (arrow, actual) ->
                        assertEquals(arrow.jsonObject.text("from"), changed[actual.from].name)
                        assertEquals(arrow.jsonObject.text("to"), changed[actual.to].name)
                        arrow.jsonObject.compare("effect", actual.effect)
                    }
                    assertEquals(remedy.choice, CausalAnalyst().analyze(remedy.inputs).current)
                }
            }
        }

    private fun JsonObject.compare(
        key: String,
        actual: Double?,
    ) {
        val value = getValue(key)
        if (value == JsonNull) {
            assertNull(actual, key)
        } else {
            val tolerance = tolerances.getValue(key).jsonPrimitive.double
            assertEquals(value.jsonPrimitive.double, assertNotNull(actual), tolerance, key)
        }
    }

    private fun checkChoice(
        expected: JsonObject,
        choice: Choice,
        graph: CausalGraph,
    ) {
        assertEquals(expected.names("adjusted"), choice.adjusted.map { graph[it].name })
        assertEquals(expected.getValue("valid").jsonPrimitive.boolean, choice.isValid)
        assertEquals(expected.getValue("people").jsonPrimitive.intOrNull, choice.peopleNeeded)
        expected.compare("finds", choice.coefficient)
        expected.compare("spread", choice.spread)
        expected.compare("power", choice.power)
        val faults = expected.getValue("faults").jsonArray
        assertEquals(faults.size, choice.faults.size)
        faults.zip(choice.faults).forEach { (entry, fault) -> checkFault(entry.jsonObject, fault, graph) }
    }

    private fun String.key() = replace("_", "").lowercase()

    private fun checkFault(
        expected: JsonObject?,
        fault: ChoiceFault?,
        graph: CausalGraph,
    ) {
        if (expected == null) {
            assertNull(fault)
            return
        }
        assertNotNull(fault)
        assertEquals(expected.text("kind").lowercase(), fault.kind.name.key())
        assertEquals(expected.text("variable"), graph[fault.variable].name)
        assertEquals(expected.names("sources"), fault.sources.map { graph[it].name })
        assertEquals(expected.getValue("fix").jsonPrimitive.contentOrNull, fault.fix?.let { graph[it].name })
        assertTrue(fault.arrows.isNotEmpty() && graph.arrows.containsAll(fault.arrows))
    }
}
