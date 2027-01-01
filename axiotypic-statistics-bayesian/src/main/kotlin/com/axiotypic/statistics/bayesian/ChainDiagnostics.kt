package com.axiotypic.statistics.bayesian

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

internal data class SplitDiagnostics(
    val rHat: Double,
    val effectiveSampleSize: Double,
)

internal enum class Estimate { ORIGINAL, RANK, R_HAT_ONLY }

/** Compare the halves on the original scale. Each row is one chain in time order. */
internal fun splitDiagnostics(chains: List<DoubleArray>): SplitDiagnostics =
    splitDiagnostics(chains.flattenDraws(), chains.first().size, Estimate.ORIGINAL)

internal fun List<DoubleArray>.flattenDraws(): DoubleArray {
    require(isNotEmpty()) { "Supply at least one chain." }
    val draws = first().size
    require(all { it.size == draws }) { "All chains must have the same number of draws." }
    val values = DoubleArray(Math.multiplyExact(size, draws))
    forEachIndexed { i, chain -> chain.copyInto(values, i * draws) }
    return values
}

internal fun splitDiagnostics(
    values: DoubleArray,
    draws: Int,
    estimate: Estimate,
): SplitDiagnostics {
    val n = draws / 2
    if (n < 2 || values.any { !it.isFinite() }) return SplitDiagnostics(Double.NaN, Double.NaN)
    val count = values.size / draws
    val halves = 2 * count

    // An odd chain leaves out its middle draw. Do not use that draw to set the scale either.
    fun start(half: Int) = (half % count) * draws + if (half < count) 0 else draws - n
    var maximum = 0.0
    for (h in 0 until halves) {
        val offset = start(h)
        for (i in 0 until n) maximum = maxOf(maximum, abs(values[offset + i]))
    }
    val scale = scaleForSquares(maximum)
    val origin = values[0] * scale
    val centered = DoubleArray(n * halves)
    val means = DoubleArray(halves)
    var squares = 0.0
    for (h in means.indices) {
        val offset = start(h)
        val first = values[offset] * scale
        // Work relative to the first draw to preserve small differences far from zero.
        val base = h * n
        for (i in 0 until n) centered[base + i] = values[offset + i] * scale - first
        val mean = compensatedSum(n) { centered[base + it] } / n
        means[h] = first - origin + mean
        for (i in base until base + n) centered[i] -= mean
        squares += compensatedSum(n) { centered[base + it] * centered[base + it] }
    }
    val within = squares / halves / (n - 1)
    val mean = means.average()
    val between = means.sumOf { (it - mean) * (it - mean) } / (halves - 1)
    val variance = squares / centered.size + between
    val size =
        if (estimate == Estimate.R_HAT_ONLY || variance == 0.0) {
            Double.NaN
        } else {
            effectiveSize(centered, n, within, variance, estimate)
        }
    return SplitDiagnostics(sqrt(variance / within), size)
}

// Multiplication by a power of two preserves ratios without overflowing when we square a difference.
// For subnormal values getExponent gives -1023, so the multiplier is still finite.
private fun scaleForSquares(maximum: Double) = Math.scalb(1.0, -Math.getExponent(maximum))

// Kahan summation preserves small contributions to the variance after a rare, large deviation.
private inline fun compensatedSum(
    count: Int,
    term: (Int) -> Double,
): Double {
    var sum = 0.0
    var error = 0.0
    for (i in 0 until count) {
        val value = term(i) - error
        val next = sum + value
        error = (next - sum) - value
        sum = next
    }
    return sum
}

private fun effectiveSize(
    centered: DoubleArray,
    n: Int,
    within: Double,
    variance: Double,
    estimate: Estimate,
): Double {
    // Correlation of draws a given number of steps apart. Never pair draws across a half-chain boundary.
    fun correlation(lag: Int): Double {
        // If each half is constant but the halves disagree, every centered product is zero.
        if (lag == 0 || within == 0.0) return 1.0
        var products = 0.0
        for (start in centered.indices step n) {
            var sum = 0.0
            for (i in start until start + n - lag) sum += centered[i] * centered[i + lag]
            products += sum
        }
        return 1.0 - (within - products / centered.size) / variance
    }

    // Geyer's initial monotone sequence. Sum pairs until the first nonpositive pair, limiting each
    // pair to the preceding one. The rank estimates use the last-pair rule of R's posterior package.
    var time = -1.0
    var bound = Double.POSITIVE_INFINITY
    for (lag in 0 until n - 1 step 2) {
        val even = correlation(lag)
        val pair = even + correlation(lag + 1)
        if (estimate == Estimate.RANK && (lag >= n - 5 || pair <= 0.0)) {
            time = if (lag == 0) 2.0 else time + if (pair >= 0.0) even else maxOf(0.0, even)
            break
        }
        if (pair <= 0.0) {
            time += maxOf(0.0, even)
            break
        }
        bound = minOf(bound, pair)
        time += 2 * bound
    }
    // Negative correlations can make the effective size larger than the number of retained draws.
    return centered.size / maxOf(time, 1.0 / log10(centered.size.toDouble()))
}

/** Mean squared change in energy divided by its sample variance. The two denominators cancel. */
internal fun energyFraction(energies: DoubleArray): Double {
    if (energies.size < 2 || energies.any { !it.isFinite() }) return Double.NaN
    val scale = scaleForSquares(energies.maxOf { abs(it) })
    val first = energies.first() * scale
    var previous = 0.0
    var changes = 0.0
    var sum = 0.0
    for (energy in energies) {
        val current = energy * scale - first
        val change = current - previous
        changes += change * change
        sum += current
        previous = current
    }
    val mean = sum / energies.size
    val spread =
        energies.sumOf {
            val distance = it * scale - first - mean
            distance * distance
        }
    return changes / spread
}
