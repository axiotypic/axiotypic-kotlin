package com.axiotypic.studydesigner.causal

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GraphFileReferenceTest {
    private val cases =
        Json
            .parseToJsonElement(
                File("../../../test-data/axiotypic-dotnet/study-designer-files.json").readText(),
            ).jsonObject
    private val tolerances = cases.getValue("tolerances").jsonObject

    @TestFactory
    fun validFiles() =
        cases.getValue("valid").jsonArray.map { entry ->
            val file = entry.jsonObject
            dynamicTest(file.text("name")) {
                val (opened, note) = GraphFile.read(file.contents().encodeToByteArray())
                val imported = file["isDagitty"]?.jsonPrimitive?.boolean == true
                assertEquals(imported, note != null)
                if (imported) assertTrue(note!!.contains("0.2"))
                // Until we can copy the merged fixture from axiotypic-dotnet #2560, the pinned file
                // describes the saved graph after the person explicitly chooses Prior grade.
                val study =
                    if (file.text("name") == "DAGitty with two exposures and a name in quotes" &&
                        file["saved"]?.jsonObject?.get("cause") == JsonPrimitive("Prior grade")
                    ) {
                        assertNull(opened.cause)
                        assertEquals(listOf("cause"), opened.problems)
                        GraphEditor(opened).apply { setCause(0) }.inputs
                    } else {
                        opened
                    }
                assertEquals(file.getValue("problems").jsonArray.map { it.jsonPrimitive.content }, study.problems)

                val expected = file["saved"] ?: Json.parseToJsonElement(file.text("text"))
                val saved = GraphFile.write(study)
                compare(expected, Json.parseToJsonElement(saved))
                if (expected.jsonObject
                        .getValue("variables")
                        .jsonArray
                        .any { "x" !in it.jsonObject }
                ) {
                    val graph = study.graph
                    for (v in graph.variables) assertTrue(v.x in 0.0..1.0 && v.y in 0.0..1.0)
                    for (a in graph.arrows) assertTrue(graph[a.from].y < graph[a.to].y)
                }

                val reopened = GraphFile.read(saved)
                assertNull(reopened.note)
                assertTrue(study.hasSameResults(reopened.inputs))
                assertEquals(study.graph.variables, reopened.inputs.graph.variables)
                assertEquals(saved, GraphFile.write(reopened.inputs))
            }
        }

    @TestFactory
    fun invalidFiles() =
        cases.getValue("invalid").jsonArray.map { entry ->
            val file = entry.jsonObject
            dynamicTest(file.text("name")) {
                // Pass the original string directly. Parsing it into a map would discard duplicate keys.
                val text = file.contents()
                val error = assertFailsWith<GraphException> { GraphFile.read(text) }
                val code = file.text("failure").replace(Regex("[A-Z]")) { "_" + it.value }.uppercase()
                assertEquals(code, error.problem.name)
                assertEquals(file["line"]?.jsonPrimitive?.int, error.line)
                assertEquals(file["column"]?.jsonPrimitive?.int, error.column)
                file["repair"]?.jsonObject?.let { repair ->
                    val parts = text.split(repair.text("replace"))
                    assertEquals(2, parts.size)
                    GraphFile.read(parts.joinToString(repair.text("with")))
                }
            }
        }

    // Object order is immaterial. Arrays keep their order. Compare numbers by value, including 1 and 1.0.
    private fun compare(
        expected: JsonElement,
        actual: JsonElement,
        field: String = "",
    ) {
        when (expected) {
            is JsonObject -> {
                val found = actual.jsonObject
                val keys = if (field == "variables") expected.keys + setOf("x", "y") else expected.keys
                assertEquals(keys, found.keys)
                for ((key, value) in expected) compare(value, found.getValue(key), key)
            }

            is JsonArray -> {
                assertEquals(expected.size, actual.jsonArray.size)
                for (i in expected.indices) compare(expected[i], actual.jsonArray[i], field)
            }

            is JsonPrimitive -> {
                val tolerance = tolerances[field]?.jsonPrimitive?.double
                if (tolerance == null) {
                    assertEquals(expected, actual)
                } else {
                    assertTrue(!actual.jsonPrimitive.isString)
                    assertEquals(expected.double, actual.jsonPrimitive.double, tolerance)
                }
            }
        }
    }

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

    private fun JsonObject.contents(): String {
        val text = text("text")
        return text.padEnd(this["paddedTo"]?.jsonPrimitive?.int ?: text.length)
    }
}
