package com.axiotypic.studydesigner

import com.axiotypic.statistics.NoncentralStudentT
import com.axiotypic.statistics.NormalEffects
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.ln1p
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Test a regression coefficient in the direction of the expected gain. The remaining variation in
 * the cause differs from study to study. Average over it as in Study Designer's CoefficientStatistic.
 *
 * Let X and Y be the square roots of the independent residual sums of squares of the cause and
 * outcome, each in its own standard deviations. Their squares have m and m - 1 degrees of freedom.
 * The angle of (X, Y) is independent of its length. At a fixed angle the statistic is a shifted,
 * scaled central t, with both sums contributing to the degrees of freedom.
 */
internal class RegressionTest(
    val size: Int,
    adjusted: Int,
    private val spread: Double,
    private val twoSided: Boolean,
    level: Double,
) {
    init {
        require(size >= adjusted + 4) { "The study needs at least four more people than adjustment variables." }
    }

    private val m = size - adjusted - 1.0
    private val df = m - 1
    private val combined = m + df
    private val t = NoncentralStudentT(combined, 0.0)
    private val peakDensity = t.density(0.0)
    private val limit = NoncentralStudentT(df, 0.0).upperQuantile(if (twoSided) level / 2 else level)

    // The mean of 1/X² is 1/(m - 2). Use this summary for display, not as a fixed error in the test.
    private val error = spread / sqrt(m - 2)

    // Subtract the peak log density so the weights remain representable even for a million people.
    private val peak = atan(sqrt((df - 1) / (m - 1)))
    private val reach = 3.5 / sqrt(m)
    private val low = maxOf(peak - reach, 0.0)
    private val high = minOf(peak + reach, PI / 2)
    private val highest = logDensity(peak)
    private val angles = rule.map { angle(low, high, it) }
    private val total = angles.sumOf { it.weight }

    private fun logDensity(angle: Double) = (m - 1) * ln(cos(angle)) + (df - 1) * ln(sin(angle))

    private data class Angle(
        val weight: Double,
        val stretch: Double,
        val move: Double,
    )

    private fun angle(
        start: Double,
        end: Double,
        point: PointWeight,
    ): Angle {
        val half = (end - start) / 2
        val angle = start + half * (1 + point.node)
        val weight = half * point.weight * exp(logDensity(angle) - highest)
        return Angle(weight, sin(angle) * sqrt(combined / df), cos(angle) * sqrt(combined))
    }

    private fun average(
        statistic: Double,
        shift: Double,
        value: (Angle, Double) -> Double,
    ): Double {
        fun term(angle: Angle) = angle.weight * value(angle, angle.stretch * statistic - angle.move * shift)

        // The amplitude of this sinusoid bounds its slope. For a span of 12 the 48 cached
        // angles are at most 0.4 t units apart. Also reuse them far from the transition at zero.
        val stretch = statistic * sqrt(combined / df)
        val move = shift * sqrt(combined)
        val rate = hypot(stretch, move)

        fun argument(x: Double) = stretch * sin(x) - move * cos(x)

        val whole = angles.sumOf(::term) / total
        val span = rate * (high - low)
        if (span <= 12 || abs(argument((low + high) / 2)) > span || !span.isFinite()) return whole

        fun integrate(
            start: Double,
            end: Double,
        ) = subrule.sumOf { term(angle(start, end, it)) } / total

        fun refine(
            start: Double,
            end: Double,
            previous: Double,
        ): Double {
            checkCancelled()
            val middle = (start + end) / 2
            if (middle == start || middle == end) return previous
            val left = integrate(start, middle)
            val right = integrate(middle, end)
            val sum = left + right
            // Two rules can miss the same narrow peak. Within eight t units of zero, require
            // each half to span at most 16 units for its 16 points before accepting agreement.
            val change = rate * (end - start)
            val narrow = change > 32 && abs(argument(middle)) <= change / 2 + 8
            if (!narrow && abs(sum - previous) <= 1e-11 * maxOf(1.0, abs(sum))) return sum
            return refine(start, middle, left) + refine(middle, end, right)
        }
        return refine(low, high, whole)
    }

    // The central t density relative to its peak needs no further integration.
    private fun centralDensity(u: Double) = peakDensity * exp(-0.5 * (combined + 1) * ln1p(u * u / combined))

    private fun above(shift: Double) = average(limit, shift) { _, u -> t.upperProbability(u) }.coerceAtMost(1.0)

    fun power(gain: Double): Double {
        val shift = gain / spread
        return if (twoSided) minOf(1.0, above(shift) + above(-shift)) else above(shift)
    }

    fun density(
        statistic: Double,
        gain: Double,
    ): Double {
        val shift = gain / spread
        return average(statistic, shift) { angle, u -> angle.stretch * centralDensity(u) }
    }

    // The integral of x times the central t density from u to infinity is
    // (combined + u²) / (combined - 1) times the density at u.
    private fun meanAbove(shift: Double) =
        average(limit, shift) { angle, u ->
            val moment = (combined + u * u) / (combined - 1) * centralDensity(u)
            shift * t.upperProbability(u) + moment / angle.move
        }

    fun result(gain: Double): StudyResult {
        val shift = gain / spread
        val wrong = if (twoSided) above(-shift) else 0.0
        val power = minOf(1.0, above(shift) + wrong)
        val mean = meanAbove(shift) + if (twoSided) meanAbove(-shift) else 0.0
        return StudyResult(error, df, limit * error, power, wrong / power, mean / power / shift)
    }

    fun findEffect(target: Double): Double {
        var low = 0.0
        var high = error
        while (power(high) < target) high *= 2
        repeat(52) {
            val middle = (low + high) / 2
            if (power(middle) < target) low = middle else high = middle
        }
        return high
    }

    // Integrate over qualifying gains in standard normal units. Beyond nine SDs the omitted mass
    // is below 3e-19. Split around the cutoff so a narrow rise in power cannot fall between nodes.
    fun assurance(
        effects: NormalEffects,
        minimumEffect: Double = 0.0,
    ): Double {
        val sd = effects.standardDeviation
        val mean = effects.mean
        var start = maxOf(-9.0, (minimumEffect - mean) / sd)
        var area = 0.0

        fun integrateTo(end: Double) {
            if (end <= start) return
            val half = (end - start) / 2
            for ((node, weight) in rule) {
                checkCancelled()
                val z = start + (1 + node) * half
                area += half * weight * exp(-z * z / 2) * above((mean + sd * z) / spread)
            }
            start = end
        }
        for (distance in doubleArrayOf(-8.0, 8.0)) {
            integrateTo(minOf(9.0, ((limit + distance) * error - mean) / sd))
        }
        integrateTo(9.0)
        return minOf(effects.probabilityAbove(minimumEffect), area / sqrt(2 * PI))
    }
}

private data class PointWeight(
    val node: Double,
    val weight: Double,
)

private val rule = gaussLegendre(48)
private val subrule = gaussLegendre(16)

// The Gauss-Legendre rule on [-1, 1]. Refine each root of P_n with Newton's method.
// The recurrence gives P_n and P_(n-1), from which we also get the slope and the weight.
private fun gaussLegendre(n: Int) =
    List(n) { index ->
        var x = cos(PI * (index + 0.75) / (n + 0.5))
        var slope: Double
        do {
            var previous = 0.0
            var current = 1.0
            for (k in 1..n) {
                val next = ((2 * k - 1) * x * current - (k - 1) * previous) / k
                previous = current
                current = next
            }
            slope = n * (previous - x * current) / (1 - x * x)
            val step = current / slope
            x -= step
        } while (abs(step) > 1e-15)
        PointWeight(x, 2 / ((1 - x * x) * slope * slope))
    }
