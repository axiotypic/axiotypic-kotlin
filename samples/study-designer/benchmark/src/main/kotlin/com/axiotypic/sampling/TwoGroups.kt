package com.axiotypic.sampling

import java.util.Random
import kotlin.math.exp
import kotlin.math.sqrt

internal data class Point(
    val gain: Double,
    val center: Double,
    val logNoise: Double,
) {
    operator fun plus(other: Point) = Point(gain + other.gain, center + other.center, logNoise + other.logNoise)

    operator fun minus(other: Point) = Point(gain - other.gain, center - other.center, logNoise - other.logNoise)

    operator fun times(scale: Double) = Point(gain * scale, center * scale, logNoise * scale)

    fun dot(other: Point) = gain * other.gain + center * other.center + logNoise * other.logNoise
}

internal data class Evaluation(
    val logDensity: Double,
    val gradient: Point,
)

/** Only simulated data. Each block of nine studies covers three sizes under each of three gains. */
internal class TwoGroups(
    index: Int,
) {
    private val size = 50 + 20 * (index % 3)
    private val difference: Double
    private val midpoint: Double
    private val withinGroups: Double

    init {
        val random = Random(1702L + index)
        val gain =
            when (index / 3 % 3) {
                0 -> 0.0
                1 -> 5.0
                else -> 5.0 + 3.0 * random.nextGaussian()
            }
        val usual = DoubleArray(size) { -gain / 2 + 10 * random.nextGaussian() }
        val changed = DoubleArray(size) { gain / 2 + 10 * random.nextGaussian() }
        val a = usual.average()
        val b = changed.average()
        difference = b - a
        midpoint = (a + b) / 2
        withinGroups = usual.sumOf { square(it - a) } + changed.sumOf { square(it - b) }
    }

    // A unit step in each coordinate is about one standard error when the noise is 10 points.
    private val gainScale = 10 * sqrt(2.0 / size)
    private val centerScale = gainScale / 2
    private val noiseScale = 0.5 / sqrt(size.toDouble())

    fun gain(point: Point) = difference + gainScale * point.gain

    fun at(point: Point): Evaluation {
        val gain = gain(point)
        val center = midpoint + centerScale * point.center
        val logRatio = noiseScale * point.logNoise
        val variance = 100 * exp(2 * logRatio)
        // Sum over both groups without revisiting individual scores at each step.
        val residual = withinGroups + size * (square(gain - difference) / 2 + 2 * square(center - midpoint))
        val scaledResidual = residual / variance
        val prior = square(gain) / 25 + (square(center) + variance) / 400
        // Changing variables from positive noise to log noise adds one log noise to the log density.
        val logDensity = (1 - 2 * size) * logRatio - (scaledResidual + prior) / 2
        val gradient =
            Point(
                -gainScale * (size * (gain - difference) / (2 * variance) + gain / 25),
                -centerScale * (2 * size * (center - midpoint) / variance + center / 400),
                noiseScale * (1 - 2 * size + scaledResidual - variance / 400),
            )
        return Evaluation(logDensity, gradient)
    }

    private fun square(value: Double) = value * value
}
