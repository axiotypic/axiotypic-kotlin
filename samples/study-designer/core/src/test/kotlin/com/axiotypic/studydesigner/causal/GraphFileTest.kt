package com.axiotypic.studydesigner.causal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GraphFileTest {
    private val sample =
        """
        {"format":"study-designer-causal-graph","version":1,
         "variables":[{"name":"Private","isMeasured":true,"x":0,"y":1},
                      {"name":"Y","isMeasured":true,"x":1,"y":0}],
         "arrows":[{"from":"Private","to":"Y","effect":0.2}],
         "adjusted":[],"cause":"Private","outcome":"Y"}
        """.trimIndent()

    @Test
    fun `only extra lines survive a trip through a version one file`() {
        fun save(lines: String): String {
            val text = sample.replaceFirst("{", """{"lines":$lines,""")
            return GraphFile.write(GraphFile.read(text).inputs)
        }
        for (lines in listOf("null", "-5", "5")) assertFalse("\"lines\"" in save(lines))
        assertTrue("\"lines\": 6" in save("6"))
        assertTrue("\"lines\": 15" in save("2000000000"))
        for (lines in listOf("1.2", "1e1", "\"6\"", "true", "2147483648", "6, \"lines\":7")) {
            assertEquals(GraphProblem.NOT_A_GRAPH, assertFailsWith<GraphException> { save(lines) }.problem)
        }
    }

    @Test
    fun `a second key is rejected even if it is escaped and would hide the first value`() {
        for ((field, extra) in listOf(
            "\"version\":" to "\"ver\\u0073ion\":99,",
            "\"name\":" to "\"\\u006eame\":\"Private\",",
            "\"effect\":" to "\"ef\\u0066ect\":7,",
            "\"isMeasured\":" to "\"other\":null,",
            "\"from\":" to "\"extra\":false,",
        )) {
            val error = assertFailsWith<GraphException> { GraphFile.read(sample.replaceFirst(field, extra + field)) }
            assertEquals(GraphProblem.NOT_A_GRAPH, error.problem)
        }
    }

    @Test
    fun `every truncated file fails without disclosing the input`() {
        for (i in sample.indices) {
            val error = assertFailsWith<GraphException> { GraphFile.read(sample.take(i)) }
            assertFalse(error.message!!.contains("Private"))
            assertNull(error.cause)
        }
    }

    @Test
    fun `strings can contain braces quotes colons and escaped backslashes`() {
        val editor = GraphEditor(GraphFile.read(sample).inputs)
        val name = """a {"name": "b"} \"""
        editor.rename(0, name)
        val saved = GraphFile.write(editor.inputs)
        assertEquals(
            name,
            GraphFile
                .read(saved)
                .inputs.graph[0]
                .name,
        )
    }

    @Test
    fun `DAGitty positions keep their spacing when the span exceeds the largest double`() {
        val end = "1" + "0".repeat(308)
        val middle = "5" + "0".repeat(307)
        val text = """dag { A [pos="-$end,1"] B [pos="$middle,1"] C [pos="$end,1"] }"""
        val graph = GraphFile.read(text).inputs.graph
        assertEquals(listOf(0.0, 0.75, 1.0), graph.variables.map { it.x })
        assertEquals(listOf(0.5, 0.5, 0.5), graph.variables.map { it.y })
    }

    @Test
    fun `size counts UTF8 bytes including padding before a parser can discard it`() {
        val graph = "dag { \"é\" }"
        val fits = graph + " ".repeat(GraphFile.MAX_BYTES - graph.encodeToByteArray().size)
        assertEquals(
            "é",
            GraphFile
                .read(fits)
                .inputs.graph[0]
                .name,
        )
        val long = fits + " "
        assertEquals(GraphFile.MAX_BYTES, long.length)
        assertEquals(GraphProblem.TOO_LARGE, assertFailsWith<GraphException> { GraphFile.read(long) }.problem)
        assertEquals(
            GraphProblem.TOO_LARGE,
            assertFailsWith<GraphException> { GraphFile.read(long.encodeToByteArray()) }.problem,
        )
        assertFailsWith<GraphException> { GraphFile.read(byteArrayOf(0xc3.toByte(), 0x28)) }
    }

    @Test
    fun `data from malformed files never appears in the error or its cause`() {
        for ((index, text) in listOf(
            sample.replace("0.2", "01"),
            sample.replace("0.2", "1e400"),
            sample.replace("0.2", "NaN"),
            sample.replace("true", "\"true\""),
            sample.replace("true", "TRUE"),
            sample.replace("Private", "\\uD800"),
            sample.replace("Private", "Private\\q"),
            sample.replace("0.2", "Private"),
            sample.replace("0.2", "[".repeat(10_000)),
            sample.replace("Private", "Private\\tname"),
            sample.replace("\"outcome\":\"Y\"", "\"outcome\":\"Private\""),
            "dag { Private -> }",
        ).withIndex()) {
            val error = assertFailsWith<GraphException>("case $index") { GraphFile.read(text) }
            assertFalse(error.message!!.contains("Private"))
            assertNull(error.cause)
        }
    }

    @Test
    fun `an incomplete layout discards all supplied places including those of a wide row`() {
        val names = List(14) { "Socioeconomic status $it" }
        val group = names.joinToString(" ") { "\"$it\"" }
        val text = "dag { Y [pos=\"-8,-2\"] { $group } -> Y }"
        val (study, note) = GraphFile.read(text)
        val graph = study.graph
        assertEquals(1.0, graph[0].y)
        val rows = graph.variables.drop(1).groupBy { it.y }
        assertEquals(5, rows.size)
        for (row in rows.values) {
            assertTrue(row.size <= 3)
            assertEquals(row.size, row.map { it.x }.distinct().size)
        }
        assertTrue(graph.variables.drop(1).all { it.y < graph[0].y })
        assertTrue(graph.arrows.all { it.effect == 0.2 })
        assertTrue(note!!.contains("0.2"))
        assertTrue(study.hasSameResults(study.withGraph(graph.arrange())))
    }

    @Test
    fun `the limits on an analysis do not prevent saving a draft`() {
        val study = GraphFile.read("dag { A [e] B [o] A -> B }").inputs
        val editor = GraphEditor(study)
        for (people in listOf(null, 0.0, 19.0, 42.5, 100_001.0)) {
            editor.setPlan(people, 2.5)
            val opened = GraphFile.read(GraphFile.write(editor.inputs)).inputs
            assertEquals(people, opened.people)
            assertEquals(listOf("people", "targetPercent"), opened.problems)
        }
        editor.setPlan(20.0, 99.9)
        assertTrue(editor.inputs.problems.isEmpty())
        editor.setPlan(100_000.0, 2.51)
        assertTrue(editor.inputs.problems.isEmpty())
    }
}
