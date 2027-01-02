package com.axiotypic.statistics

import org.apache.commons.statistics.distribution.ChiSquaredDistribution
import org.apache.commons.statistics.distribution.NormalDistribution
import org.apache.commons.statistics.distribution.TDistribution
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.expm1
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.ln1p
import kotlin.math.max
import kotlin.math.sqrt

/**
 * The distribution of a t statistic when the true difference from the value tested is [noncentrality]
 * standard errors. Use the population standard deviation to work out that standard error.
 *
 * With zero noncentrality this is Student's t. For a positive difference, [upperProbability] at the critical
 * value gives the power of a one-sided test for an increase.
 *
 * If Z is standard normal and V is an independent chi-squared variable with [degreesOfFreedom] degrees of
 * freedom, the statistic is (Z + noncentrality) / S, where S = sqrt(V / degreesOfFreedom).
 *
 * @property degreesOfFreedom The degrees of freedom used to estimate the variance. This can be a fraction.
 * @property noncentrality The true difference divided by its standard error.
 * @throws IllegalArgumentException if [degreesOfFreedom] is outside 0.01 to 1e15 or [noncentrality] is outside
 *   -1e15 to 1e15.
 */
public class NoncentralStudentT(
    public val degreesOfFreedom: Double,
    public val noncentrality: Double,
) {
    init {
        require(degreesOfFreedom in 0.01..1e15) { "Degrees of freedom must be between 0.01 and 1e15." }
        require(noncentrality in -1e15..1e15) { "Noncentrality must be between -1e15 and 1e15." }
    }

    // The density of ln(S) at its peak, where S = 1.
    private val center = sqrt(degreesOfFreedom / PI) * exp(-stirlingError(degreesOfFreedom / 2))
    private val chiSquared = ChiSquaredDistribution.of(degreesOfFreedom)

    // Regression planning averages many central t tails. Use the direct calculation where the
    // probability cannot underflow. Keep the scaled integral for extreme tails and low degrees.
    private val central =
        if (noncentrality == 0.0 &&
            degreesOfFreedom >= 2
        ) {
            TDistribution.of(degreesOfFreedom)
        } else {
            null
        }

    /** The probability density at [x]. */
    public fun density(x: Double): Double =
        when {
            x.isNaN() -> Double.NaN
            x.isInfinite() -> 0.0
            else -> Peak(abs(x), shift(x)).density()
        }

    /** The natural logarithm of the density, even when [density] rounds to zero. */
    public fun logDensity(x: Double): Double =
        when {
            x.isNaN() -> Double.NaN
            x.isInfinite() -> Double.NEGATIVE_INFINITY
            else -> Peak(abs(x), shift(x)).logDensity()
        }

    /** The probability that the statistic is at most [x]. */
    public fun cumulativeProbability(x: Double): Double = probability(x, upper = false)

    /** The probability that the statistic exceeds [x]. Calculates small upper tails directly. */
    public fun upperProbability(x: Double): Double = probability(x, upper = true)

    /** The value with [probability] below it. Zero gives negative infinity and one gives positive infinity. */
    public fun quantile(probability: Double): Double = inverse(probability, upper = false)

    /** The value with [probability] above it. Zero gives positive infinity and one gives negative infinity. */
    public fun upperQuantile(probability: Double): Double = inverse(probability, upper = true)

    // Reflect both the argument and the shift to work on the positive half of the line.
    private fun shift(x: Double): Double = if (x < 0) -noncentrality else noncentrality

    private fun probability(
        x: Double,
        upper: Boolean,
    ): Double {
        if (x.isNaN()) return Double.NaN
        val right = if (x < 0) !upper else upper
        if (x.isInfinite()) return if (right) 0.0 else 1.0
        if (x == 0.0) return normal.survivalProbability(if (upper) -noncentrality else noncentrality)
        // Small studies can put the cutoff far beyond 37. Even at 100,000 the t tail
        // with 64 degrees of freedom exceeds 1e-265, and fewer degrees give heavier tails.
        if (central != null && (abs(x) <= 37 || (degreesOfFreedom <= 64 && abs(x) <= 100_000))) {
            return if (upper) central.survivalProbability(x) else central.cumulativeProbability(x)
        }
        return tail(abs(x), shift(x), right) / WHOLE
    }

    // Integrate the smaller tail. The first choice can be wrong, especially with few degrees of freedom.
    private fun tail(
        x: Double,
        delta: Double,
        upper: Boolean,
        peak: Peak = Peak(x, delta),
    ): Double {
        var right = x >= delta
        var value = integrateTail(x, delta, peak, right)
        if (value > 0.6 * WHOLE) {
            right = !right
            value = integrateTail(x, delta, peak, right)
        }
        return if (upper == right) value else WHOLE - value
    }

    // Condition on the narrower of S and Z + delta. Start at the higher of two candidate peaks.
    private fun integrateTail(
        x: Double,
        delta: Double,
        peak: Peak,
        upper: Boolean,
    ): Double {
        val df = degreesOfFreedom
        if (df >= 4 && x * x < 2 * df) {
            // At S = s, T > x exactly when Z > xs - delta. Integrate over ln(s).
            fun at(
                scale: Double,
                excess: Double,
                distance: Double,
            ): Double {
                val growth = expm1(distance)
                val mu = excess + (1 + excess) * growth * (2 + growth)
                if (mu <= -1) return 0.0
                val z = x * (scale * exp(distance)) - delta
                val chance = normalTail(if (upper) z else -z)
                return chance * center * exp(-0.5 * df * deviance(mu))
            }
            val shifted = at(peak.scale, peak.excess, 0.0) > at(1.0, 0.0, 0.0)
            val scale = if (shifted) peak.scale else 1.0
            val excess = if (shifted) peak.excess else 0.0
            return integrate(1 / sqrt(2 * df)) { at(scale, excess, it) }
        }

        // At Z + delta = w > 0 the upper tail needs S < w / x. Integrate over ln(w).
        fun at(
            start: Double,
            distance: Double,
        ): Double {
            // Subtract before applying the small change. At a large shift, rounding w first can lose most of z.
            val change = start * expm1(distance)
            val z = (start - delta) + change
            val w = start + change
            if (w == 0.0 || abs(z) > 50) return 0.0
            val chance =
                if (df >= 1e5) {
                    scaleProbability(df, (start - x + change) / x, upper)
                } else {
                    chiProbability(w, x, upper)
                }
            return scaledExp(-0.5 * z * z, w * chance / SQRT_TWO_PI)
        }

        val root = sqrt(delta * delta + 4)
        val mode = if (delta >= 0) (delta + root) / 2 else 2 / (root - delta)
        val start = if (at(peak.product, 0.0) > at(mode, 0.0)) peak.product else mode
        val area = integrate(1 / sqrt(1 + start * start)) { at(start, it) }
        // The lower tail includes all negative values of Z + delta.
        return if (upper) area else area + normalTail(delta)
    }

    // Probability that S is below or above w / x, times WHOLE. Commons returns an unscaled probability,
    // so in the far tail we must apply the factor before the exponential rounds to zero.
    private fun chiProbability(
        w: Double,
        x: Double,
        below: Boolean,
    ): Double {
        val df = degreesOfFreedom
        val ratio = w / x
        if (ratio > 1e140) return if (below) WHOLE else 0.0
        val argument = df * ratio * ratio
        if (argument < 1e-16) {
            // Only the leading term matters. Even the square of the ratio may be too small for a Double.
            val lower = scaledExp(df * (ln(w) - ln(x) + 0.5), WHOLE * center / df)
            return if (below) lower else WHOLE - lower
        }
        val probability =
            if (below) {
                chiSquared.cumulativeProbability(argument)
            } else {
                chiSquared.survivalProbability(argument)
            }
        if (probability > 1e-280) return probability * WHOLE

        val loss = ratio * ratio - 1 - 2 * ln(ratio)
        val front = scaledExp(-0.5 * df * loss, WHOLE * center / df)
        if (front == 0.0) return 0.0
        val shape = df / 2
        val z = argument / 2
        return front * if (below) gammaSeries(shape, z) else shape * gammaFraction(shape, z)
    }

    private fun inverse(
        p: Double,
        upper: Boolean,
    ): Double {
        if (p.isNaN()) return Double.NaN
        require(p in 0.0..1.0) { "Probability must be between zero and one." }
        val right = if (p > 0.5) !upper else upper
        val small = if (p > 0.5) 1 - p else p
        if (small == 0.0) return if (right) Double.POSITIVE_INFINITY else Double.NEGATIVE_INFINITY
        // Near the median a rounded tail can put a positive cutoff at zero. For central t the density
        // is flat there to first order. Even at 0.01 degrees of freedom, x² / df is below 5e-16 here.
        val distance = 0.5 - small
        if (noncentrality == 0.0 && distance <= 1e-10) {
            if (distance == 0.0) return 0.0
            val x = distance / density(0.0)
            return if (right) x else -x
        }
        val delta = if (right) noncentrality else -noncentrality
        val start = normal.inverseSurvivalProbability(small) + delta
        if (start == 0.0) return 0.0
        val magnitude = solve(small, if (start > 0) delta else -delta, start > 0, max(abs(start), 1e-3))
        return if (right == (start > 0)) magnitude else -magnitude
    }

    // Solve for ln(x) using Newton steps on ln(tail). In the far tails this is close to a straight line.
    // If a step leaves the bracket, bisect it on the same logarithmic scale.
    private fun solve(
        p: Double,
        delta: Double,
        upper: Boolean,
        start: Double,
    ): Double {
        val target = p * WHOLE
        var low = java.lang.Double.MIN_NORMAL
        var high = Double.MAX_VALUE
        var x = start
        var iterations = 0
        while (true) {
            val peak = Peak(x, delta)
            val value = tail(x, delta, upper, peak)
            if (value == target) return x
            if (upper == (value < target)) high = x else low = x
            val error = (value - target) / target
            val slope = peak.scaledDensity() / value
            val step = ln1p(error) / if (upper) slope else -slope
            if (max(abs(step), abs(error)) < 1e-8) return x * (1 + step)
            if (high <= low * (1 + 1e-15)) {
                return when {
                    high <= java.lang.Double.MIN_NORMAL * (1 + 1e-9) -> 0.0
                    low >= Double.MAX_VALUE * (1 - 1e-9) -> Double.POSITIVE_INFINITY
                    else -> x
                }
            }
            val next = x * exp(step)
            // Finish by bisection if Newton steps keep making little progress.
            x = if (++iterations <= 32 && next > low && next < high) next else sqrt(low) * sqrt(high)
        }
    }

    /** Mean of Z + noncentrality with values set to zero where the statistic does not exceed x. */
    internal fun partialMean(x: Double): Double {
        require(degreesOfFreedom >= 1 && x >= 0) { "A partial mean needs at least one degree of freedom and x >= 0." }
        if (x.isInfinite()) return 0.0
        val peak = Peak(x, noncentrality, 0)
        return noncentrality * upperProbability(x) + peak.density()
    }

    /** Conditional mean of Z + noncentrality for a significant result in the wrong direction. */
    internal fun meanAbove(x: Double): Double {
        require(degreesOfFreedom >= 1 && noncentrality <= 0 && x > 0 && x.isFinite()) {
            "The conditional mean needs at least one degree of freedom, a nonpositive shift and a positive finite cutoff."
        }
        // Divide both integrals by the same peak. The probability itself can round to zero.
        val peak = Peak(x, noncentrality, 0)

        fun area(mean: Boolean) =
            integrate(peak.step) { distance ->
                val product = peak.product * exp(distance)
                val z = product - noncentrality
                val tail = millsRatio(z)
                val weight = if (mean) product * tail + meanDistance(z, tail) else tail
                peak.relativeHeight(distance) * weight
            }
        return area(true) / area(false)
    }

    // Integrate s^m times the standard normal density at xs - delta over the distribution of S.
    // m = 1 gives the density of T. The first moment of the numerator uses m = 0.
    private inner class Peak(
        x: Double,
        delta: Double,
        private val m: Int = 1,
    ) {
        private val power = degreesOfFreedom + m
        private val length = hypot(x, sqrt(degreesOfFreedom))
        private val ratio = x / length
        private val a = ratio * delta
        private val discriminant = sqrt(a * a + 4 * power)

        // At the peak in ln(s), q = s * length solves q(q - a) = power.
        private val q = if (a >= 0) (a + discriminant) / 2 else 2 * power / (discriminant - a)
        val scale = q / length
        val product = ratio * q
        val step = 1 / sqrt(power + q * q)

        // Recover s² - 1 and xs - delta from the same equation to avoid subtracting nearly equal numbers.
        private val gap = (x - delta * scale) / length
        val excess = m / length / length - ratio * gap
        private val z = (m * ratio + degreesOfFreedom * gap) / q
        private val logScale =
            when {
                abs(excess) < 0.5 -> 0.5 * ln1p(excess)
                scale >= java.lang.Double.MIN_NORMAL -> ln(scale)
                else -> ln(q) - ln(length)
            }
        private val loss = if (abs(excess) < 0.5) deviance(excess) else excess - 2 * logScale
        private val exponent = -0.5 * (z * z + degreesOfFreedom * loss)

        fun relativeHeight(distance: Double): Double {
            val growth = expm1(distance)
            val loss = if (abs(growth) < 0.5) deviance(growth) else growth - distance
            return exp(-power * loss - 0.5 * q * q * growth * growth)
        }

        private fun area() = center * integrate(step, ::relativeHeight) / SQRT_TWO_PI

        fun density() = scaledExp(exponent, area() * if (m == 1) scale else 1.0)

        fun logDensity() = exponent + logScale + ln(area())

        // x times density times WHOLE, even if scale itself underflows.
        fun scaledDensity() = scaledExp(exponent, area() * WHOLE * product)
    }
}

private const val SQRT_TWO_PI = 2.5066282746310005

// Use 2^200 for probability one during integration and inversion. This keeps even Double.MIN_VALUE
// in the normal range and scaling by a power of two does not change the significant digits.
private const val WHOLE = 1.6069380442589903e60
private val normal = NormalDistribution.of(0.0, 1.0)

// Series for the lower incomplete gamma function after removing the exponential factor.
private fun gammaSeries(
    shape: Double,
    z: Double,
): Double {
    var sum = 1.0
    var term = 1.0
    var n = 1
    while (term > sum * 1e-16) {
        term *= z / (shape + n++)
        sum += term
    }
    return sum
}

// Continued fraction for the upper tail, evaluated by Lentz's method as in GammaFunctions.Fraction.
private fun gammaFraction(
    shape: Double,
    z: Double,
): Double {
    var b = z - shape + 1
    var c = Double.POSITIVE_INFINITY
    var d = 1 / b
    var result = d
    var n = 1
    while (true) {
        val numerator = n * (shape - n)
        b += 2
        d = 1 / (numerator * d + b)
        c = b + numerator / c
        val factor = c * d
        result *= factor
        if (abs(factor - 1) <= 4e-16) return result
        n++
    }
}

// For many degrees of freedom, rounding the argument of the chi-squared distribution near its mean
// can move a small tail by more than its error limit. Keep (w - x) / x and use Temme's expansion
// as in GammaFunctions.Expansion in axiotypic-dotnet. Here the shape is at least 50,000, so only
// the first three terms matter. At |eta| >= 0.2 the smaller tail is already below exp(-1000).
private fun scaleProbability(
    df: Double,
    difference: Double,
    below: Boolean,
): Double {
    if (abs(difference) > 0.2) return if (below == (difference > 0)) WHOLE else 0.0
    val loss = deviance(difference * (2 + difference))
    val eta = Math.copySign(sqrt(2 * loss), difference)
    val shape = df / 2
    val z = sqrt(df * loss)
    val series = temme0.at(eta) + (temme1.at(eta) + temme2.at(eta) / shape) / shape
    val correction = scaledExp(-0.5 * z * z, WHOLE * series / (SQRT_TWO_PI * sqrt(shape)))
    val small = normalTail(z) + if (difference > 0) correction else -correction
    return if (below == (difference > 0)) WHOLE - small else small
}

// Coefficients of increasing powers of eta, from DistributionCoefficients.GammaExpansion.
private val temme0 =
    doubleArrayOf(
        -1.0 / 3,
        1.0 / 12,
        -0.014814814814814815,
        0.0011574074074074073,
        0.0003527336860670194,
        -0.0001787551440329218,
        3.919263178522438e-5,
        -2.185448510679992e-6,
        -1.85406221071516e-6,
        8.296711340953087e-7,
        -1.7665952736826078e-7,
        6.707853543401498e-9,
        1.0261809784240309e-8,
    )
private val temme1 =
    doubleArrayOf(
        -0.001851851851851852,
        -0.003472222222222222,
        0.0026455026455026454,
        -0.0009902263374485596,
        0.00020576131687242798,
        -4.018775720164609e-7,
        -1.8098550334489977e-5,
        7.64916091608111e-6,
        -1.6120900894563446e-6,
    )
private val temme2 =
    doubleArrayOf(
        0.004133597883597883,
        -0.0026813271604938273,
        0.0007716049382716049,
        2.0093878600823047e-6,
        -0.0001073665322636516,
    )

private fun DoubleArray.at(x: Double): Double = foldRight(0.0) { coefficient, sum -> coefficient + x * sum }

// Integrate outwards from a peak, then halve the step, reusing all previous samples.
// Require two successive agreements because the first two sums can agree by chance.
private fun integrate(
    initialStep: Double,
    value: (Double) -> Double,
): Double {
    val peak = value(0.0)
    var sum = peak

    fun extend(step: Double): Int {
        var last = peak
        var count = 0
        while (true) {
            val next = value(++count * step)
            sum += next
            if (next <= last && next <= 1e-18 * sum) return count
            last = next
        }
    }
    var step = initialStep
    var below = extend(-step)
    var above = extend(step)
    var integral = step * sum
    var change = Double.POSITIVE_INFINITY
    // At very large shifts, rounding can prevent agreement.
    repeat(10) {
        var middles = 0.0
        for (i in -below until above) middles += value((i + 0.5) * step)
        val previous = integral
        integral = 0.5 * (integral + step * middles)
        val earlier = change
        change = abs(integral - previous)
        if (change <= 1e-10 * integral && earlier <= 1e-5 * integral) return integral
        step *= 0.5
        below *= 2
        above *= 2
    }
    return integral
}

// x - ln(1 + x). Near zero use ln(1 + x) = 2 atanh(x / (2 + x)) to keep the quadratic term.
private fun deviance(x: Double): Double {
    if (abs(x) > 0.25) return x - ln1p(x)
    val s = x / (2 + x)
    val square = s * s
    var sum = 0.0
    for (odd in 19 downTo 3 step 2) sum = 1.0 / odd + square * sum
    return s * (x - 2 * square * sum)
}

// Remainder in Stirling's formula for ln Gamma. Shift small arguments by the gamma recurrence.
private fun stirlingError(shape: Double): Double {
    var z = shape
    var error = 0.0
    while (z < 12) {
        error += (z + 0.5) * ln1p(1 / z) - 1
        z++
    }
    val square = 1 / (z * z)
    var series = 691.0 / 360360 - square / 156
    series = 1.0 / 1188 - square * series
    series = 1.0 / 1680 - square * series
    series = 1.0 / 1260 - square * series
    series = 1.0 / 360 - square * series
    return error + (1.0 / 12 - square * series) / z
}

private fun scaledExp(
    exponent: Double,
    weight: Double,
): Double {
    if (exponent > -600) return exp(exponent) * weight
    val root = exp(0.5 * exponent)
    return root * weight * root
}

private fun normalTail(z: Double): Double =
    when {
        z > 50 -> 0.0
        z > 8 -> scaledExp(-0.5 * z * z, WHOLE * millsRatio(z) / SQRT_TWO_PI)
        else -> WHOLE * normal.survivalProbability(z)
    }

// The upper normal probability divided by the density. Use its continued fraction in the far tail.
private fun millsRatio(z: Double): Double {
    if (z < 8) return normal.survivalProbability(z) / normal.density(z)
    var fraction = 0.0
    for (i in 20 downTo 1) fraction = i / (z + fraction)
    return 1 / (z + fraction)
}

// The first moment beyond z, measured from z and divided by the density there.
private fun meanDistance(
    z: Double,
    tail: Double,
): Double {
    if (z < 30) return 1 - z * tail
    // The subtraction above loses digits. Expand in inverse powers of z instead.
    val inverse = 1 / (z * z)
    var sum = 1.0
    for (odd in 21 downTo 3 step 2) sum = 1 - odd * inverse * sum
    return inverse * sum
}
