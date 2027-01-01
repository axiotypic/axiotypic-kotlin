package com.axiotypic.causal

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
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
import kotlin.test.assertTrue

class DagReferenceTest {
    @TestFactory
    fun graphs() =
        reference("graphs.json").objects("graphs").map { entry ->
            dynamicTest(entry.text("name")) {
                val declarations = entry.objects("variables")
                val arrows = entry.arrows()
                val graph = entry.buildGraph()

                assertEquals(declarations.map { it.text("name") }, graph.variables.ids())
                assertEquals(declarations.map { it.latent }, graph.variables.map { it.isLatent })
                assertEquals(declarations.size, graph.topologicalOrder.size)
                assertEquals(graph.variables.toSet(), graph.topologicalOrder.toSet())
                for ((from, to) in arrows) {
                    assertTrue(graph.topologicalOrder.indexOf(graph[from]) < graph.topologicalOrder.indexOf(graph[to]))
                }

                for (relative in entry.objects("relatives")) {
                    val id = relative.text("variable")
                    val v = graph[id]
                    // The reference lists sets. The declarations also tell us the order of the direct links.
                    assertEquals(relative.names("parents"), graph.parents(v).ids().toSet(), id)
                    assertEquals(relative.names("children"), graph.children(v).ids().toSet(), id)
                    assertEquals(arrows.filter { it.second == id }.map { it.first }, graph.parents(v).ids(), id)
                    assertEquals(arrows.filter { it.first == id }.map { it.second }, graph.children(v).ids(), id)
                    assertEquals(relative.names("ancestors"), graph.ancestors(v).ids().toSet(), id)
                    val descendants = relative.names("descendants")
                    assertEquals(descendants, graph.descendants(v).ids().toSet(), id)
                    for (other in graph.variables) {
                        if (other === v) continue
                        val pair = "$id to ${other.id}"
                        assertEquals(other.id in descendants, graph.canReach(v, other), pair)
                        val expected = allPaths(arrows, id, other.id)
                        val actual = graph.simplePaths(v, other, expected.size + 1).map { it.ids() }.toList()
                        assertEquals(expected.size, actual.size, pair)
                        assertEquals(expected, actual.toSet(), pair)
                    }
                }
            }
        }

    @TestFactory
    fun dagitty() =
        reference("dagitty.json").objects("cases").mapIndexed { index, entry ->
            dynamicTest("case ${index + 1}") {
                val text = entry.text("text")
                val line = entry.number("line")
                if (line != 0) {
                    val error = assertFailsWith<DagittyFormatException> { Dagitty.read(text) }
                    assertEquals(line, error.line)
                    assertEquals(entry.number("column"), error.column)
                } else {
                    val document = Dagitty.read(text)
                    val graph = document.graph
                    // DAGitty sorts names in this file. The Kotlin and .NET readers keep first appearance.
                    assertEquals(entry.names("variables"), graph.variables.ids().toSet())
                    assertEquals(
                        entry.names("latent"),
                        graph.variables
                            .filter { it.isLatent }
                            .ids()
                            .toSet(),
                    )
                    assertEquals(entry.names("treatments"), document.treatments.ids().toSet())
                    assertEquals(entry.names("outcomes"), document.outcomes.ids().toSet())
                    assertEquals(entry.names("adjusted"), document.adjusted.ids().toSet())
                    val positions =
                        entry.objects("positions").associate { point ->
                            graph[point.text("id")] to
                                DagittyPosition(
                                    point.getValue("x").jsonPrimitive.double,
                                    point.getValue("y").jsonPrimitive.double,
                                )
                        }
                    assertEquals(positions, document.positions)
                    val arrows = graph.variables.flatMap { v -> graph.children(v).map { v.id to it.id } }
                    assertTrue(entry.objects("arrows").all { it.text("mark") == "->" })
                    assertEquals(entry.arrows().toSet(), arrows.toSet())
                }
            }
        }

    // These graphs have at most eight variables. Try every continuation directly from the file's arrows.
    private fun allPaths(
        arrows: List<Pair<String, String>>,
        from: String,
        to: String,
    ): Set<List<String>> {
        val paths = mutableSetOf<List<String>>()

        fun visit(path: List<String>) {
            val current = path.last()
            if (current == to) {
                paths.add(path)
                return
            }
            for ((a, b) in arrows) {
                if (a == current && b !in path) visit(path + b)
                if (b == current && a !in path) visit(path + a)
            }
        }
        visit(listOf(from))
        return paths
    }
}

internal fun JsonObject.buildGraph(): Dag {
    val builder = DagBuilder()
    val variables =
        objects("variables").associate { v ->
            val id = v.text("name")
            id to if (v.latent) builder.latent(id) else builder.observed(id)
        }
    for ((from, to) in arrows()) builder.arrow(variables.getValue(from), variables.getValue(to))
    return builder.build()
}

internal fun reference(name: String) =
    Json.parseToJsonElement(File("../test-data/axiotypic-dotnet/$name").readText()).jsonObject

internal fun List<DagVariable>.ids() = map { it.id }

internal fun JsonObject.objects(key: String) = getValue(key).jsonArray.map { it.jsonObject }

internal fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

private fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.int

private val JsonObject.latent get() = getValue("latent").jsonPrimitive.boolean

private fun JsonObject.names(key: String) = getValue(key).jsonArray.map { it.jsonPrimitive.content }.toSet()

private fun JsonObject.arrows() = objects("arrows").map { it.text("from") to it.text("to") }
