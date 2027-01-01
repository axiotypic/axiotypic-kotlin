package com.axiotypic.causal

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Check every subset on the small graphs from DAGitty, including sets that should fail. */
class AdjustmentReferenceTest {
    private val graphs = reference("graphs.json").objects("graphs")

    @TestFactory
    fun adjustment() =
        graphs.map { entry ->
            dynamicTest(entry.text("name")) {
                val graph = entry.buildGraph()
                for (row in entry.objects("adjustment")) {
                    val first = graph[row.text("treatment")]
                    val second = graph[row.text("outcome")]
                    val question = graph.totalEffect(first, second)
                    val message = "${first.id} to ${second.id}"
                    val valid =
                        graph
                            .subsets(first, second, observedOnly = true)
                            .filter { question.checkAdjustment(it).isValid }
                            .map { it.ids().toSet() }
                    assertEquals(row.sets("valid").map { it.toSet() }.toSet(), valid.toSet(), message)

                    val expected = row.sets("minimal").map { it.toSet() }.toSet()
                    val report = question.minimalAdjustmentSets(expected.size)
                    assertTrue(report.isComplete, message)
                    assertEquals(expected.size, report.sets.size, message)
                    assertEquals(expected, report.sets.map { it.ids().toSet() }.toSet(), message)
                    assertEquals(expected.isNotEmpty(), report.hasAdjustmentSet, message)
                    assertEquals(report.hasAdjustmentSet, question.hasAdjustmentSet(), message)
                    assertEquals(report.sets.firstOrNull(), question.findAdjustmentSet(), message)
                    question.optimalAdjustmentSet()?.let { assertTrue(it.ids().toSet() in valid, message) }
                }
            }
        }

    @TestFactory
    fun separation() =
        graphs.map { entry ->
            dynamicTest(entry.text("name")) {
                val graph = entry.buildGraph()
                if (entry.getValue("separation") != JsonNull) {
                    for (row in entry.objects("separation")) {
                        val actual = graph.separators(row, observedOnly = false)
                        assertEquals(row.sets("separatedBy").map { it.toSet() }.toSet(), actual.toSet(), row.toString())
                    }
                }
                val expected =
                    entry.objects("minimalSeparators").mapNotNull { row ->
                        val all = graph.separators(row, observedOnly = true)
                        val minimal = all.filter { set -> all.none { it != set && set.containsAll(it) } }
                        val sets = row.sets("sets")
                        assertEquals(sets.map { it.toSet() }.toSet(), minimal.toSet(), row.toString())
                        // The file orders ties by declaration.
                        sets.minByOrNull { it.size }?.let { Triple(row.text("first"), row.text("second"), it) }
                    }
                val report = graph.impliedIndependencies(expected.size)
                assertTrue(report.isComplete)
                assertEquals(expected, report.statements.map { Triple(it.first.id, it.second.id, it.given.ids()) })
            }
        }

    private fun Dag.separators(
        row: JsonObject,
        observedOnly: Boolean,
    ): List<Set<String>> {
        val a = get(row.text("first"))
        val b = get(row.text("second"))
        return subsets(a, b, observedOnly).filter { isDSeparated(a, b, it) }.map { it.ids().toSet() }
    }

    private fun Dag.subsets(
        first: DagVariable,
        second: DagVariable,
        observedOnly: Boolean,
    ): List<List<DagVariable>> {
        val rest = variables.filter { it !== first && it !== second && !(observedOnly && it.isLatent) }
        return (0 until (1 shl rest.size)).map { mask ->
            rest.filterIndexed { i, _ -> mask and (1 shl i) != 0 }
        }
    }

    private fun JsonObject.sets(name: String) =
        getValue(name).jsonArray.map { set -> set.jsonArray.map { it.jsonPrimitive.content } }
}
