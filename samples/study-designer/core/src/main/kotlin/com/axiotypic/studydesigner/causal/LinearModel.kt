package com.axiotypic.studydesigner.causal

import kotlin.math.abs
import kotlin.math.round
import kotlin.math.sqrt

/** Lower triangular L for a positive definite covariance matrix A = L times its transpose. */
internal fun cholesky(
    n: Int,
    entry: (Int, Int) -> Double,
): Array<DoubleArray> {
    val lower = Array(n) { DoubleArray(n) }
    for (i in 0 until n) {
        for (j in 0..i) {
            var remainder = entry(i, j)
            for (k in 0 until j) remainder -= lower[i][k] * lower[j][k]
            if (i == j) {
                check(remainder > 0) { "The covariance matrix needs positive residual variances." }
                lower[i][j] = sqrt(remainder)
            } else {
                lower[i][j] = remainder / lower[j][j]
            }
        }
    }
    return lower
}

internal data class Regression(
    val coefficient: Double,
    val spread: Double,
)

/**
 * Each variable is a weighted sum of its parents plus independent noise. Work in order from
 * parents to children. The original variables have variance one, including unmeasured ones.
 */
internal class LinearModel(
    private val graph: CausalGraph,
) {
    private val byName = graph.variables.associate { it.name to it.id }
    private val order = graph.dag.topologicalOrder.map { byName.getValue(it.id) }
    private val index = order.withIndex().associate { (i, id) -> id to i }
    private val parents = order.map { id -> graph.arrows.filter { it.to == id } }
    private val covariance = Array(order.size) { DoubleArray(order.size) }
    private val noise = DoubleArray(order.size)
    val impossible: VarianceProblem?

    init {
        var problem: VarianceProblem? = null
        for (i in order.indices) {
            val explained = explain(covariance, i)
            if (explained > 0.999) {
                problem = VarianceProblem(order[i], explained)
                break
            }
            noise[i] = 1.0 - explained
            covariance[i][i] = 1.0
        }
        impossible = problem
    }

    // Covariance with an earlier variable comes only through the parents. Correlated
    // parents contribute cross terms, so summing the squared effects would be wrong.
    private fun explain(
        matrix: Array<DoubleArray>,
        i: Int,
    ): Double {
        for (j in 0 until i) {
            val value = parents[i].sumOf { it.effect * matrix[index.getValue(it.from)][j] }
            matrix[i][j] = value
            matrix[j][i] = value
        }
        return parents[i].sumOf { it.effect * matrix[i][index.getValue(it.from)] }
    }

    /** Propagate a unit change once per arrow to sum products along all directed paths. */
    fun effect(
        cause: Int,
        outcome: Int,
    ): Double {
        val change = DoubleArray(order.size)
        for (i in order.indices) {
            change[i] = if (order[i] == cause) 1.0 else parents[i].sumOf { it.effect * change[index.getValue(it.from)] }
        }
        return change[index.getValue(outcome)]
    }

    fun regress(
        cause: Int,
        outcome: Int,
        adjusted: List<Int>,
    ): Regression {
        val columns = (adjusted + cause + outcome).map(index::getValue)
        val lower = cholesky(columns.size) { i, j -> covariance[columns[i]][columns[j]] }
        // After removing the controls, the next column is variation in the cause.
        // The last diagonal is variation left in the outcome after fitting the cause too.
        val x = adjusted.size
        val y = x + 1
        return Regression(lower[y][x] / lower[x][x], lower[y][y] / lower[x][x])
    }

    /** Remove incoming arrows to the cause. Keep all other noise variances in their original units. */
    fun randomize(cause: Int): CausalGraph? {
        val changed = Array(order.size) { DoubleArray(order.size) }
        for (i in order.indices) {
            changed[i][i] = if (order[i] == cause) 1.0 else explain(changed, i) + noise[i]
        }

        fun sd(id: Int): Double {
            val i = index.getValue(id)
            return sqrt(changed[i][i])
        }

        // Express the remaining arrows in the new standard deviations, as in the .NET graph file.
        val arrows =
            graph.arrows.filter { it.to != cause }.map {
                val effect = round(it.effect * sd(it.from) / sd(it.to) * 1e6) / 1e6
                if (abs(effect) > 2.0) return null
                it.copy(effect = effect)
            }
        return CausalGraph(graph.variables, arrows)
    }
}
