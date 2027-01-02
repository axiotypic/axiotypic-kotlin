package com.axiotypic.causal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DagittyTest {
    @Test
    fun `apps can identify a bad arrow without interpreting the message`() {
        val errors =
            mapOf(
                "A ->" to DagittyProblem.SYNTAX,
                "A <-> B" to DagittyProblem.UNSUPPORTED_ARROW,
                "A -> A" to DagittyProblem.SELF_ARROW,
                "A -> B A -> B" to DagittyProblem.REPEATED_ARROW,
                "A -> B -> A" to DagittyProblem.CYCLE,
            )
        for ((text, problem) in errors) {
            val error = assertFailsWith<DagittyFormatException> { Dagitty.read("dag { $text }") }
            assertEquals(problem, error.problem)
        }
    }

    @Test
    fun `roles follow first appearance and later positions replace earlier ones`() {
        val document =
            Dagitty.read(
                "dag {\r\n bb=\"0,0,4,3\"\n Z -> {B A} B [o] A [e pos=\"1,1\"] U [latent] Z [e adjusted]\r" +
                    " U -> {A B}\n A -> B [pos=\"3,4\"] A [pos=\"-.5, 2\"] }",
            )
        val graph = document.graph
        assertEquals(listOf("Z", "B", "A", "U"), graph.variables.map { it.id })
        assertEquals(listOf(graph["Z"], graph["A"]), document.treatments)
        assertEquals(listOf(graph["B"]), document.outcomes)
        assertEquals(listOf(graph["Z"]), document.adjusted)
        assertEquals(mapOf(graph["A"] to DagittyPosition(-0.5, 2.0)), document.positions)
        assertEquals(listOf(2 to 2, 5 to 10), document.notes.map { it.line to it.column })
    }

    @Test
    fun `the location identifies the construct without quoting input`() {
        fault("dag { A -> B C -> A\n B -> C }", 2, 4)
        fault("dag { {A B} -> {X Y}\r\n\tX <- A }", 2, 4)
        fault("dag { A -> {B -> C}\n A -> C }", 2, 4)
        fault("dag { A -> { B <- A } }", 1, 16)
        fault("dag { A -> {B -> } }", 1, 18)
        fault("dag { A [exposure] -> B }", 1, 20)
        fault("dag { {A B} [latent] }", 1, 13)
        fault("dag { {} -> X [pos=\"1,2\"] }", 1, 16)
        fault("dag { X [e,,o] }", 1, 12)
        fault("dag { \"a\nb\" }", 1, 9)
        fault("dag { \"\uD83D\uDE42\" -- Y }", 1, 12)
        fault("dag { X\u00a0Y }", 1, 8)
        fault("dag { X <-@ Y }", 1, 9)
        fault("dag { X @-> Y }", 1, 9)
        fault("dag { X } dag {}", 1, 11)
        for (text in listOf("dag { confidential -> confidential }", "dag {\r confidential [private] }")) {
            val error = assertFailsWith<DagittyFormatException> { Dagitty.read(text) }
            assertFalse(error.message.orEmpty().contains("confidential"))
            assertFalse(error.message.orEmpty().contains("private"))
        }
    }

    @Test
    fun `variables need valid names and finite decimal positions`() {
        fault("dag { \"A\u001cB\" }", 1, 9)
        fault("dag { \"A\u0085B\" }", 1, 7)
        for (id in listOf("  ", "node", "graph", "__proto__", "constructor", "toString", "\uD800", "\u2028")) {
            fault("dag { \"$id\" }", 1, 7)
        }
        for (pos in listOf("1e3,2", "+1,2", "1,2,3", "NaN,2", "1,Infinity", "9".repeat(400) + ",1")) {
            fault("dag { X [pos=\"$pos\"] }", 1, 14)
        }
        fault("dag { bb=\"1,2\" }", 1, 10)
        fault("dag { label=\"title\" }", 1, 7)
    }

    @Test
    fun `a truncated document reports where reading stopped`() {
        val text = "dag {\n \"a\\\"b\" [e,pos=\"-.2,0\"]\r\n \"a\\\"b\" <- {Z [adjusted] {U [latent] V}} -> Y }"
        for (end in text.indices) {
            val error = assertFailsWith<DagittyFormatException> { Dagitty.read(text.take(end)) }
            assertTrue(error.line > 0 && error.column > 0)
        }
        assertEquals(
            5,
            Dagitty
                .read(text)
                .graph.variables.size,
        )
    }

    @Test
    fun `the length and nesting limits include their endpoints`() {
        val longest = "dag {}".padEnd(1_000_000)
        assertTrue(
            Dagitty
                .read(longest)
                .graph.variables
                .isEmpty(),
        )
        fault("$longest ", 1, 1_000_001)
        val nested = "{".repeat(64) + "X" + "}".repeat(64)
        assertEquals(
            "X",
            Dagitty
                .read("dag { $nested }")
                .graph.variables
                .single()
                .id,
        )
        fault("dag { {$nested} }", 1, 71)
    }

    @Test
    fun `limits apply to distinct variables and to arrows after expanding groups`() {
        fun names(range: IntRange) = range.joinToString(" ")
        val all = names(1..10_000)
        assertEquals(
            10_000,
            Dagitty
                .read("dag { $all 1 }")
                .graph.variables.size,
        )
        assertFailsWith<DagittyFormatException> { Dagitty.read("dag { $all X }") }
        val groups = "{${names(1..250)}} -> {${names(251..650)}}"
        val graph = Dagitty.read("dag { $groups }").graph
        assertEquals(100_000, graph.variables.sumOf { graph.children(it).size })
        assertFailsWith<DagittyFormatException> { Dagitty.read("dag { A -> B $groups }") }
        assertFailsWith<DagittyFormatException> {
            Dagitty.read("dag { {${names(1..5000)}} -> {${names(5001..10000)}} }")
        }
    }

    private fun fault(
        text: String,
        line: Int,
        column: Int,
    ) {
        val error = assertFailsWith<DagittyFormatException> { Dagitty.read(text) }
        assertEquals(line, error.line)
        assertEquals(column, error.column)
    }
}
