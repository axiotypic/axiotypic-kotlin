package com.axiotypic.studydesigner.causal

import com.axiotypic.causal.Dag
import com.axiotypic.causal.DagBuilder
import java.util.Collections
import kotlin.math.hypot

/** An ID stays with a variable through a rename or move. A file refers to the variable by name. */
data class GraphVariable(
    val id: Int,
    val name: String,
    val isMeasured: Boolean = true,
    val x: Double = 0.5,
    val y: Double = 0.5,
)

data class GraphArrow(
    val from: Int,
    val to: Int,
    val effect: Double = DEFAULT_EFFECT,
) {
    companion object {
        const val DEFAULT_EFFECT = 0.2
    }
}

/** An immutable picture and its underlying graph. Each edit validates a complete replacement before use. */
class CausalGraph {
    companion object {
        const val MAX_VARIABLES = 15
        const val MAX_NAME_LENGTH = 40
    }

    val variables: List<GraphVariable>
    val arrows: List<GraphArrow>
    internal val dag: Dag
    val hasSpace get() = variables.size < MAX_VARIABLES

    constructor(variables: List<GraphVariable> = emptyList(), arrows: List<GraphArrow> = emptyList()) {
        if (variables.size > MAX_VARIABLES) reject(GraphProblem.TOO_MANY_VARIABLES)
        val names = mutableSetOf<String>()
        val builder = DagBuilder()
        val checked = mutableListOf<GraphVariable>()
        val declared =
            variables.associate { v ->
                val name = v.name.trim { it == '\u0085' || (it.isWhitespace() && it !in '\u001c'..'\u001f') }
                when {
                    name.isEmpty() -> reject(GraphProblem.EMPTY_NAME)
                    name.length > MAX_NAME_LENGTH -> reject(GraphProblem.LONG_NAME)
                    name.any(Char::isISOControl) -> reject(GraphProblem.CONTROL_CHARACTER)
                    !names.add(nameKey(name)) -> reject(GraphProblem.DUPLICATE_NAME)
                }
                require(checked.none { it.id == v.id }) { "Variable IDs must be unique." }
                checked.add(v.copy(name = name, x = inside(v.x), y = inside(v.y)))
                v.id to if (v.isMeasured) builder.observed(name) else builder.latent(name)
            }
        this.variables = Collections.unmodifiableList(checked)
        val seen = mutableSetOf<Pair<Int, Int>>()
        val edges = mutableListOf<GraphArrow>()
        for (arrow in arrows) {
            val from = declared[arrow.from] ?: reject(GraphProblem.UNKNOWN_VARIABLE)
            val to = declared[arrow.to] ?: reject(GraphProblem.UNKNOWN_VARIABLE)
            if (from == to) reject(GraphProblem.SELF_ARROW)
            if (!seen.add(arrow.from to arrow.to)) reject(GraphProblem.REPEATED_ARROW)
            if (arrow.effect !in -2.0..2.0) reject(GraphProblem.EFFECT_OUT_OF_RANGE)
            builder.arrow(from, to)
            edges.add(arrow)
        }
        this.arrows = Collections.unmodifiableList(edges)
        dag =
            try {
                builder.build()
            } catch (_: IllegalArgumentException) {
                // The declarations and individual arrows passed. The builder checks cycles last.
                reject(GraphProblem.LOOP)
            }
    }

    // A move cannot change the graph used by an analysis. Keep its variable identities during a drag.
    private constructor(graph: CausalGraph, placed: List<GraphVariable>) {
        variables = Collections.unmodifiableList(placed)
        arrows = graph.arrows
        dag = graph.dag
    }

    operator fun get(id: Int): GraphVariable =
        variables.firstOrNull { it.id == id } ?: reject(GraphProblem.UNKNOWN_VARIABLE)

    fun arrow(
        from: Int,
        to: Int,
    ): GraphArrow = arrows.find { it.from == from && it.to == to } ?: reject(GraphProblem.UNKNOWN_ARROW)

    internal fun replace(variable: GraphVariable) =
        CausalGraph(variables.map { if (it.id == variable.id) variable else it }, arrows)

    internal fun move(
        id: Int,
        x: Double,
        y: Double,
    ): CausalGraph {
        val moved = get(id).copy(x = inside(x), y = inside(y))
        return CausalGraph(this, variables.map { if (it.id == id) moved else it })
    }

    // The page is wider than it is high. Prefer the grid point farthest from its nearest neighbor.
    internal fun newVariable(): GraphVariable {
        if (!hasSpace) reject(GraphProblem.TOO_MANY_VARIABLES)
        val last = variables.maxOfOrNull { it.id } ?: -1
        val id =
            if (last < Int.MAX_VALUE) {
                last + 1
            } else {
                // A caller can supply any IDs. Among n + 1 candidates at least one must be free.
                (0..variables.size).first { candidate -> variables.none { it.id == candidate } }
            }
        val names = variables.mapTo(mutableSetOf()) { nameKey(it.name) }
        val name =
            (1..MAX_VARIABLES)
                .asSequence()
                .map { if (it == 1) "New variable" else "New variable $it" }
                .first { nameKey(it) !in names }
        if (variables.isEmpty()) return GraphVariable(id, name)
        val (x, y) =
            (0..8)
                .flatMap { x -> (0..8).map { y -> x / 8.0 to y / 8.0 } }
                .maxBy { (x, y) -> variables.minOf { hypot(1.6 * (x - it.x), y - it.y) } }
        return GraphVariable(id, name, x = x, y = y)
    }

    /** Place each variable one row below its deepest parent. Keep declaration order within a row. */
    fun arrange(): CausalGraph {
        if (variables.size < 2) return this
        val depth = mutableMapOf<String, Int>()
        for (v in dag.topologicalOrder) {
            depth[v.id] = dag.parents(v).maxOfOrNull { depth.getValue(it.id) + 1 } ?: 0
        }
        val rows = variables.groupBy { depth.getValue(it.name) }
        val last = rows.keys.max()

        fun share(
            index: Int,
            end: Int,
        ) = if (end == 0) 0.5 else index.toDouble() / end
        val placed =
            variables.map { v ->
                val level = depth.getValue(v.name)
                val row = rows.getValue(level)
                v.copy(x = share(row.indexOf(v), row.lastIndex), y = share(level, last))
            }
        return CausalGraph(this, placed)
    }

    private fun inside(value: Double) = if (value.isNaN()) 0.5 else value.coerceIn(0.0, 1.0)

    // .NET's OrdinalIgnoreCase compares one uppercase code point at a time. It keeps dotless i
    // and long s distinct from ASCII I and S. Do not normalize accents or expand a letter into two.
    private fun nameKey(name: String) =
        buildString {
            var index = 0
            while (index < name.length) {
                val code = name.codePointAt(index)
                if (code in 0xd800..0xdfff) reject(GraphProblem.NOT_A_GRAPH)
                val upper = Character.toUpperCase(code)
                appendCodePoint(if (code >= 128 && upper < 128) code else upper)
                index += Character.charCount(code)
            }
        }
}
