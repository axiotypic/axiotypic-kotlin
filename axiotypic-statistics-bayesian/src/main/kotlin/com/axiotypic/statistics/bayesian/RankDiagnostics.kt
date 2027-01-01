package com.axiotypic.statistics.bayesian

import com.axiotypic.statistics.standardNormalQuantile
import kotlin.math.abs

internal data class RankDiagnostics(
    val rHat: Double,
    val bulk: Double,
    val tail: Double,
)

/** Compare chains both by location and by spread, then estimate precision in the bulk and the tails. */
internal fun rankDiagnostics(chains: List<DoubleArray>): RankDiagnostics {
    val values = chains.flattenDraws()
    val draws = chains.first().size
    if (draws < 4 || values.any { !it.isFinite() }) return RankDiagnostics(Double.NaN, Double.NaN, Double.NaN)

    // Keep the time order of each chain. Use all draws for the median and the two tail cutoffs.
    val order = Array(values.size) { it }
    order.sortWith { a, b -> values[a].compareTo(values[b]) }
    val lowerMedian = values[order[order.lastIndex / 2]]
    val upperMedian = values[order[order.size / 2]]
    val transformed = DoubleArray(values.size)
    val tail =
        if (draws < 6) {
            Double.NaN
        } else {
            // Inclusive comparisons with the 5th and 95th percentiles, including all ties.
            val offset = order.lastIndex / 20
            val lower = values[order[offset]]
            val upper = values[order[order.lastIndex - offset]]
            for (i in values.indices) transformed[i] = if (values[i] <= lower) 1.0 else 0.0
            val left = splitDiagnostics(transformed, draws, Estimate.RANK).effectiveSampleSize
            for (i in values.indices) transformed[i] = if (values[i] >= upper) 1.0 else 0.0
            val right = splitDiagnostics(transformed, draws, Estimate.RANK).effectiveSampleSize
            // A constant indicator in one tail gives no estimate. Keep the other tail in that case.
            if (left.isNaN()) {
                right
            } else if (right.isNaN()) {
                left
            } else {
                minOf(left, right)
            }
        }

    // For odd lengths, omit the middle of each chain before assigning ranks.
    var retained = 0
    for (index in order) {
        if (draws % 2 == 0 || index % draws != draws / 2) order[retained++] = index
    }
    val scores = DoubleArray(retained)
    normalScores(values, order, scores, transformed)
    val location = splitDiagnostics(transformed, draws, Estimate.RANK)

    // Rank distances from the median. Using the nearer of the two central values subtracts the
    // same half-gap from every distance and preserves ties even if the midpoint rounds to one end.
    val overflow =
        !(lowerMedian - values[order[0]]).isFinite() ||
            !(values[order[retained - 1]] - upperMedian).isFinite()
    for (i in 0 until retained) {
        val index = order[i]
        val value = values[index]
        val middle = if (value <= lowerMedian) lowerMedian else upperMedian
        values[index] = abs(if (overflow) value / 2 - middle / 2 else value - middle)
    }
    order.sortWith({ a, b -> values[a].compareTo(values[b]) }, 0, retained)
    normalScores(values, order, scores, transformed)
    val spread = splitDiagnostics(transformed, draws, Estimate.R_HAT_ONLY).rHat
    val rHat = if (spread.isNaN()) location.rHat else maxOf(location.rHat, spread)
    return RankDiagnostics(rHat, if (draws < 6) Double.NaN else location.effectiveSampleSize, tail)
}

// Blom's transformation uses the average one-based rank of each tie. Reuse the untied scores
// on the second pass, since they depend only on the rank and the number of retained draws.
private fun normalScores(
    values: DoubleArray,
    order: Array<Int>,
    scores: DoubleArray,
    destination: DoubleArray,
) {
    var start = 0
    while (start < scores.size) {
        var end = start + 1
        while (end < scores.size && values[order[end]] == values[order[start]]) end++
        val single = end == start + 1
        var score = scores[start]
        if (!single || score == 0.0) {
            val rank = start + (end - start + 1.0) / 2
            score = standardNormalQuantile((rank - 0.375) / (scores.size + 0.25))
            if (single) scores[start] = score
        }
        for (i in start until end) destination[order[i]] = score
        start = end
    }
}
