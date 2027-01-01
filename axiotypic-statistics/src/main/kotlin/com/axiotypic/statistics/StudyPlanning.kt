package com.axiotypic.statistics

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Find the first size that works. On failure report the probability at the search limit. */
internal fun searchSize(
    target: Double,
    ceiling: Double,
    largestSize: Int,
    probability: (Int) -> Double,
): PlannedSize {
    require(largestSize >= 2) { "The largest size must be at least two." }
    if (target >= ceiling) {
        return PlannedSize(PlannedSizeStatus.OUT_OF_REACH, null, probability(largestSize), ceiling, largestSize)
    }

    // First double the size to bracket the target. Use a Long so that doubling cannot overflow.
    var low = 1
    var high = 2
    var chance = probability(high)
    while (chance < target && high < largestSize) {
        low = high
        high = minOf(2L * high, largestSize.toLong()).toInt()
        chance = probability(high)
    }
    if (chance < target) {
        return PlannedSize(PlannedSizeStatus.LARGEST_SIZE_TOO_SMALL, null, chance, ceiling, largestSize)
    }

    while (high - low > 1) {
        val middle = low + (high - low) / 2
        val atMiddle = probability(middle)
        if (atMiddle >= target) {
            high = middle
            chance = atMiddle
        } else {
            low = middle
        }
    }
    return PlannedSize(PlannedSizeStatus.FOUND, high, chance, ceiling, largestSize)
}

private class Sample(
    val x: Double,
    val error: Double,
)

// Brent's method for the positive shift whose power reaches the target. The endpoints have opposite
// signs and b has the smaller error. Fall back to bisection if interpolation makes too little progress.
internal fun brent(
    upper: Double,
    error: (Double) -> Double,
): Double {
    var a = Sample(0.0, error(0.0))
    var b = Sample(upper, error(upper))
    check(a.error <= 0 && b.error >= 0) { "The range of effects must bracket the requested power." }
    var previous = if (abs(a.error) < abs(b.error)) b else a
    var previousDistance = upper
    var bisected = true
    while (true) {
        if (abs(a.error) < abs(b.error)) {
            val swap = a
            a = b
            b = swap
        }
        val width = abs(a.x - b.x)
        val tolerance = 1e-13 * max(1.0, b.x)
        if (b.error == 0.0 || width <= tolerance) return b.x

        val distance = abs(b.x - previous.x)
        val limit = if (bisected) distance else previousDistance
        val step = interpolate(a, b, previous)
        val trial = b.x + step
        val inside = trial > min(a.x, b.x) && trial < max(a.x, b.x)
        bisected = !inside || abs(step) >= min(0.75 * width, limit / 2)
        val x = if (bisected) (a.x + b.x) / 2 else trial
        val next = Sample(x, error(x))
        previousDistance = distance
        previous = b
        if ((next.error < 0) == (a.error < 0)) a = next else b = next
    }
}

// Interpolate the shift as a function of the power error at zero, relative to b.
private fun interpolate(
    a: Sample,
    b: Sample,
    c: Sample,
): Double {
    val secant = (b.x - a.x) * b.error / (a.error - b.error)
    if (a.error == c.error || b.error == c.error) return secant
    return secant * c.error / (c.error - a.error) +
        (c.x - b.x) * b.error / (b.error - c.error) * a.error / (a.error - c.error)
}

// The 15-point rule from Integrate.GaussKronrod in .NET. The seven Gauss points are a subset.
private val nodes =
    doubleArrayOf(
        0.0,
        0.20778495500789847,
        0.40584515137739717,
        0.5860872354676911,
        0.7415311855993944,
        0.8648644233597691,
        0.9491079123427585,
        0.9914553711208126,
    )
private val kronrodWeights =
    doubleArrayOf(
        0.20948214108472783,
        0.2044329400752989,
        0.1903505780647854,
        0.1690047266392679,
        0.14065325971552592,
        0.10479001032225018,
        0.06309209262997855,
        0.022935322010529225,
    )
private val gaussWeights =
    doubleArrayOf(0.4179591836734694, 0.3818300505051189, 0.27970539148927667, 0.1294849661688697)

/**
 * Integrate power over shares of the plausible effects, with 0 <= lower < upper <= 1.
 * Compare two estimates from the same 15 evaluations. Split the range if they disagree.
 */
internal fun gaussKronrod(
    lower: Double,
    upper: Double,
    power: (Double) -> Double,
): Double {
    val half = (upper - lower) / 2
    val middle = lower + half
    val center = power(middle)
    var fine = center * kronrodWeights[0]
    var coarse = center * gaussWeights[0]
    for (i in 1..nodes.lastIndex) {
        val step = nodes[i] * half
        val pair = power(middle - step) + power(middle + step)
        fine += pair * kronrodWeights[i]
        if (i % 2 == 0) coarse += pair * gaussWeights[i / 2]
    }
    // The integral over a segment is at most its length, even at a steep endpoint.
    if (abs(fine - coarse) * half <= 1e-14 || upper - lower <= 1e-14) return fine * half
    return gaussKronrod(lower, middle, power) + gaussKronrod(middle, upper, power)
}
