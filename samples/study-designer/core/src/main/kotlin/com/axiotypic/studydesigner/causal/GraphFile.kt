package com.axiotypic.studydesigner.causal

import com.axiotypic.causal.Dagitty
import com.axiotypic.causal.DagittyFormatException
import com.axiotypic.causal.DagittyProblem
import java.nio.charset.CharacterCodingException

data class OpenedGraph(
    val inputs: CausalInputs,
    val note: String? = null,
)

/** Version 1 of the Study Designer graph file. DAGitty is an import format only. */
object GraphFile {
    const val MAX_BYTES = 1_000_000

    fun write(inputs: CausalInputs): String = GraphJson.write(inputs)

    fun read(bytes: ByteArray): OpenedGraph {
        if (bytes.size > MAX_BYTES) reject(GraphProblem.TOO_LARGE)
        val text =
            try {
                bytes.decodeToString(throwOnInvalidSequence = true)
            } catch (_: CharacterCodingException) {
                reject(GraphProblem.NOT_A_GRAPH)
            }
        return parse(text)
    }

    fun read(text: String): OpenedGraph {
        if (text.length > MAX_BYTES || text.encodeToByteArray().size > MAX_BYTES) reject(GraphProblem.TOO_LARGE)
        return parse(text)
    }

    private fun parse(text: String): OpenedGraph {
        val content = text.removePrefix("\uFEFF")
        return if (content.trimStart().startsWith('{')) {
            OpenedGraph(GraphJson.read(content))
        } else {
            importDagitty(content)
        }
    }

    private fun importDagitty(text: String): OpenedGraph {
        val document =
            try {
                Dagitty.read(text)
            } catch (e: DagittyFormatException) {
                val problem =
                    when (e.problem) {
                        DagittyProblem.SYNTAX -> GraphProblem.DAGITTY_SYNTAX
                        DagittyProblem.UNSUPPORTED_ARROW -> GraphProblem.TWO_HEADED_ARROW
                        DagittyProblem.SELF_ARROW -> GraphProblem.SELF_ARROW
                        DagittyProblem.REPEATED_ARROW -> GraphProblem.REPEATED_ARROW
                        DagittyProblem.CYCLE -> GraphProblem.LOOP
                    }
                throw GraphException(problem, e.line, e.column)
            }
        val variables = document.graph.variables
        if (variables.isEmpty()) reject(GraphProblem.NO_VARIABLES)
        if (variables.size > CausalGraph.MAX_VARIABLES) reject(GraphProblem.TOO_MANY_VARIABLES)
        val ids = variables.withIndex().associate { (id, v) -> v to id }
        val positions = document.positions
        val placed = positions.size == variables.size
        val xs = positions.values.map { it.x }
        val ys = positions.values.map { it.y }
        val nodes =
            variables.mapIndexed { id, v ->
                val variable = GraphVariable(id, v.id, !v.isLatent)
                if (!placed) {
                    variable
                } else {
                    val point = positions.getValue(v)
                    variable.copy(
                        x = fit(point.x, xs),
                        y = fit(point.y, ys),
                    )
                }
            }
        val arrows =
            variables.flatMap { from ->
                document.graph.children(from).map { to -> GraphArrow(ids.getValue(from), ids.getValue(to)) }
            }
        val graph = CausalGraph(nodes, arrows)
        val study =
            CausalInputs(
                graph = if (placed) graph else graph.arrange(),
                cause = document.treatments.firstOrNull()?.let(ids::getValue),
                outcome = document.outcomes.firstOrNull()?.let(ids::getValue),
                adjusted = document.adjusted.map(ids::getValue),
            )
        return OpenedGraph(
            study,
            "DAGitty does not store effects. Each arrow has an effect of ${GraphArrow.DEFAULT_EFFECT} until you change it.",
        )
    }

    private fun fit(
        value: Double,
        all: List<Double>,
    ): Double {
        val first = all.min()
        val last = all.max()
        if (first == last) return 0.5
        val span = last - first
        if (span.isFinite()) return (value - first) / span
        // The endpoints have opposite signs. Halving them first keeps both differences finite.
        return (value / 2 - first / 2) / (last / 2 - first / 2)
    }
}
