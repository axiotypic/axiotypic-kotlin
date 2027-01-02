package com.axiotypic.causal

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FrontDoorReferenceTest {
    private val identified = reference("identification.json")

    @Test
    fun `check every observed subset and its failure paths on the 41 reference graphs`() {
        val graphs = reference("graphs.json").objects("graphs")
        val pairs = identified.getValue("graphs").jsonObject
        assertEquals(41, graphs.size)
        var checks = 0
        var passed = 0
        val withoutAdjustment = mutableListOf<String>()
        for (entry in graphs) {
            val name = entry.text("name")
            val graph = entry.buildGraph()
            for (t in graph.variables.filterNot { it.isLatent }) {
                for (y in graph.descendants(t).filterNot { it.isLatent }) {
                    val question = graph.totalEffect(t, y)
                    val passing = mutableListOf<List<DagVariable>>()
                    val eligible = graph.variables.filter { !it.isLatent && it !== t && it !== y }
                    for (mask in 1 until (1 shl eligible.size)) {
                        val set = eligible.filterIndexed { i, _ -> mask and (1 shl i) != 0 }
                        val check = question.checkFrontDoor(set)
                        checkPaths(question, set, check)
                        checks++
                        if (check.hasFormula) passing.add(set)
                    }
                    passed += passing.size
                    val found = question.findFrontDoorSet()
                    assertEquals(passing.isNotEmpty(), found.hasFormula, "$name ${t.id} ${y.id}")
                    if (found.hasFormula) {
                        assertTrue(found.variables in passing)
                        checkIdentified(question, pairs.getValue(name))
                        if (!question.hasAdjustmentSet()) {
                            assertEquals("X", found.variables.single().id)
                            withoutAdjustment.add("$name ${t.id} ${y.id}")
                        }
                    } else {
                        assertEquals(FrontDoorCode.NO_FRONT_DOOR_SET, found.diagnostics.single().code)
                    }
                }
            }
        }
        assertEquals(695, checks)
        assertEquals(65, passed)
        assertEquals(
            listOf("controlsModel2 Z Y", "controlsModel5 Z M", "controlsModel5 Z Y"),
            withoutAdjustment.sorted(),
        )
    }

    // Enumerate simple paths independently of the search. Each diagnostic must show one of the failing paths.
    private fun checkPaths(
        question: TotalEffectQuestion,
        set: List<DagVariable>,
        check: FrontDoorCheck,
    ) {
        val graph = question.graph
        val t = question.treatment
        val y = question.outcome

        fun paths(
            a: DagVariable,
            b: DagVariable,
        ) = graph.simplePaths(a, b, Int.MAX_VALUE).toList()

        fun forward(
            a: DagVariable,
            b: DagVariable,
        ) = b in graph.children(a)

        fun backDoor(
            path: List<DagVariable>,
            given: DagVariable?,
        ): Boolean {
            if (forward(path[0], path[1])) return false
            return (1 until path.lastIndex).all { i ->
                val v = path[i]
                if (forward(path[i - 1], v) && forward(path[i + 1], v)) {
                    given != null && (given === v || graph.canReach(v, given))
                } else {
                    given !== v
                }
            }
        }

        val failures =
            mapOf(
                FrontDoorCode.UNINTERCEPTED_CAUSAL_PATH to
                    paths(t, y).filter { path -> path.none { it in set } && path.zipWithNext(::forward).all { it } },
                FrontDoorCode.TREATMENT_BACK_DOOR to set.flatMap { paths(t, it) }.filter { backDoor(it, null) },
                FrontDoorCode.OUTCOME_BACK_DOOR to
                    set.flatMap { paths(it, y) }.filter { path ->
                        path.drop(1).none { it in set } && backDoor(path, t)
                    },
            ).filterValues { it.isNotEmpty() }
        assertEquals(failures.keys.toList(), check.diagnostics.map { it.code })
        for (finding in check.diagnostics) assertTrue(finding.path in failures.getValue(finding.code))
        assertEquals(failures.isEmpty(), check.hasFormula)
    }

    @Test
    fun `search all 1024 ordered graphs with a hidden common cause of the endpoints`() {
        val ordered = identified.getValue("ordered").jsonArray
        assertEquals(1024, ordered.size)
        var pairs = 0
        var found = 0
        for ((mask, expected) in ordered.withIndex()) {
            // Bits select AB, AC, AD, AE, BC, BD, BE, CD, CE and DE as in identification.R.
            val builder = DagBuilder()
            val nodes = "ABCDE".map { builder.observed(it.toString()) }
            var bit = 1
            for ((i, a) in nodes.withIndex()) {
                for (b in nodes.drop(i + 1)) {
                    if (mask and bit != 0) builder.arrow(a, b)
                    bit = bit shl 1
                }
            }
            val base = builder.build()
            for (t in nodes) {
                for (y in base.descendants(t)) {
                    val graph = DagBuilder()
                    val observed = nodes.associateWith { graph.observed(it.id) }
                    for (a in nodes) {
                        for (b in base.children(a)) graph.arrow(observed.getValue(a), observed.getValue(b))
                    }
                    val hidden = graph.latent("U")
                    val first = observed.getValue(t)
                    val second = observed.getValue(y)
                    graph.arrow(hidden, first).arrow(hidden, second)
                    val question = graph.build().totalEffect(first, second)
                    val rest = question.graph.variables.filter { !it.isLatent && it !== first && it !== second }
                    val possible =
                        (1 until (1 shl rest.size)).any { subset ->
                            question.checkFrontDoor(rest.filterIndexed { i, _ -> subset and (1 shl i) != 0 }).hasFormula
                        }
                    val result = question.findFrontDoorSet()
                    assertEquals(possible, result.hasFormula, "graph $mask ${t.id} ${y.id}")
                    pairs++
                    if (result.hasFormula) {
                        found++
                        checkIdentified(question, expected)
                    }
                }
            }
        }
        assertEquals(6313, pairs)
        assertEquals(1027, found)
    }

    // The ID algorithm used by R can identify more effects than the front-door rule.
    private fun checkIdentified(
        question: TotalEffectQuestion,
        pairs: JsonElement,
    ) {
        val key = "${question.treatment.id} ${question.outcome.id}"
        assertTrue(pairs.jsonArray.any { it.jsonPrimitive.content == key }, key)
    }
}
