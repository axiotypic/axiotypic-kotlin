package com.axiotypic.studydesigner

import com.axiotypic.statistics.AlternativeHypothesis
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sqrt

data class Point(
    val x: Double,
    val y: Double,
)

enum class Ink { POWER, SUCCESS, MUTED }

data class Line(
    val label: String,
    val ink: Ink,
    val points: List<Point>,
    val fill: Boolean = false,
    val marker: Point? = null,
    val targetMarker: Point? = null,
)

data class Chart(
    val title: String,
    val description: String,
    val axis: String,
    val lines: List<Line>,
    val verticals: List<Double> = emptyList(),
    val target: Double? = null,
    val ceiling: Double? = null,
    val shadeTails: Boolean = false,
    val counts: Boolean = false,
) {
    val first =
        if (counts) {
            0.0
        } else {
            minOf(
                lines.minOf { it.points.first().x },
                verticals.minOrNull() ?: Double.MAX_VALUE,
            )
        }
    val last = maxOf(lines.maxOf { it.points.last().x }, verticals.maxOrNull() ?: -Double.MAX_VALUE)
    val highest = if (target == null) lines.maxOf { line -> line.points.maxOf { it.y } } else 1.0

    // Do not label fractional people or pairs. On a small range include zero when it lies near a tick.
    private val positions =
        grid(first, last, 4)
            .map {
                when {
                    counts -> kotlin.math.round(it)
                    first < 0 && last > 0 && kotlin.math.abs(it) < (last - first) / 12 -> 0.0
                    else -> it
                }
            }.distinct()

    // Narrow distributions far from zero need more digits to distinguish adjacent labels.
    val ticks = tickLabels()

    private fun tickLabels(): List<PointLabel> {
        if (counts) return positions.map { PointLabel(it, it.toInt().toString()) }
        for (digits in 3..16) {
            val ticks = positions.map { PointLabel(it, rounded(it, digits)) }
            if (ticks.distinctBy { it.text }.size == ticks.size) return ticks
        }
        return positions.map { PointLabel(it, entered(it)) }
    }
}

data class PointLabel(
    val value: Double,
    val text: String,
)

internal fun StudyPlan.charts() =
    buildList {
        add(estimates())
        add(bySize())
        if (inputs.gainSd != null && assurance != null) add(plausible(inputs.gainSd, assurance))
        if (narrow != null && sizes.precision != null) add(precision(narrow, sizes.precision))
        add(sensitivity())
    }

private fun grid(
    first: Double,
    last: Double,
    intervals: Int,
) = (0..intervals).map { if (it == intervals) last else first + (last - first) * it / intervals }

private fun StudyPlan.estimates(): Chart {
    val limit = result.criticalEstimate
    val cuts = if (inputs.twoSided) listOf(-limit, limit) else listOf(limit)

    val test = inputs.test()

    fun density(gain: Double): List<Point> {
        val error = result.standardError
        val densityAt = test.density(inputs.size, gain, result)
        // Find the mode and trim each tail where the curve falls below 0.1% of its peak.
        var low = 0.0
        var high = gain / error
        if (high != 0.0) {
            repeat(40) {
                checkCancelled()
                val third = (high - low) / 3
                if (densityAt(low + third) < densityAt(high - third)) low += third else high -= third
            }
        }
        val peak = (low + high) / 2
        val cutoff = densityAt(peak) * 0.001

        fun end(side: Int): Double {
            var near = 0.0
            var far = 1.0
            while (densityAt(peak + side * far) > cutoff) {
                checkCancelled()
                near = far
                far *= 2
            }
            repeat(20) {
                val middle = (near + far) / 2
                if (densityAt(peak + side * middle) > cutoff) near = middle else far = middle
            }
            return (peak + side * far) * error
        }
        val start = end(-1)
        val finish = end(1)
        val x = grid(start, finish, 240) + cuts.filter { it in start..finish }
        return x.sorted().map {
            checkCancelled()
            Point(it, densityAt(it / error) / error)
        }
    }
    val words = inputs.words
    val change = words.change
    val other = words.otherResult
    val opposite = other.replaceFirstChar { it.uppercase() }
    val loss = if (inputs.twoSided) " $opposite counts below -${rounded(limit)}." else ""
    val significance =
        if (inputs.sigma != null || inputs.level < 0.0005) {
            "The significance level is ${inputs.levelLabel}."
        } else {
            "With no true $change, ${percent(inputs.level)} of results are significant."
        }
    val wrong = result.power * result.wrongSignRate
    val chances =
        if (inputs.twoSided) {
            "At the expected $change, ${percent(
                result.power - wrong,
            )} of studies find a $change and ${percent(wrong)} $other."
        } else {
            "At the expected $change, ${percent(result.power)} of studies find a $change."
        }
    return Chart(
        "What one study might estimate",
        "Scaled estimates above ${rounded(limit)} ${words.unit} count as a $change.$loss $chances " +
            "$significance " +
            "Shading marks significant results after scaling estimates to the planned spread.",
        "Scaled ${if (words.decrease) "decrease" else "estimate"} (${words.unit})",
        listOf(
            Line("No $change", Ink.MUTED, density(0.0)),
            Line("${words.heading} of ${measurement(inputs.gain)}", Ink.POWER, density(inputs.gain)),
        ),
        verticals = cuts,
        shadeTails = true,
    )
}

private fun StudyPlan.bySize(): Chart {
    val x = inputs.size.toDouble()
    val lines =
        buildList {
            add(
                Line(
                    "Power",
                    Ink.POWER,
                    curve.map { Point(it.size.toDouble(), it.power) },
                    marker = Point(x, result.power),
                ),
            )
            if (assurance != null) {
                add(
                    Line(
                        "Assurance",
                        Ink.SUCCESS,
                        curve.map { Point(it.size.toDouble(), checkNotNull(it.assurance)) },
                        marker = Point(x, assurance),
                    ),
                )
            }
        }
    val chance = assurance?.let { " Assurance is ${percent(it)}." } ?: ""
    val ceiling = sizes.assurance?.ceiling
    return Chart(
        if (assurance == null) "Power by size" else "Power and assurance by size",
        "At ${inputs.countLabel}, power is ${percent(result.power)}.$chance " +
            "The dashed line marks the ${inputs.targetLabel} target." +
            (ceiling?.let { " The dotted line shows the assurance ceiling of ${inputs.ceilingLabel(it)}." } ?: ""),
        inputs.model.unit,
        lines,
        verticals = listOf(x),
        target = inputs.target,
        ceiling = ceiling,
        counts = true,
    )
}

private fun StudyPlan.precision(
    chance: Double,
    needed: StudySize,
): Chart {
    val planned = Point(inputs.size.toDouble(), chance)
    val recommended = needed.size?.let { Point(it.toDouble(), needed.probability) }
    // A cached size grid need not contain either current marker. Add both, then refine
    // the steep part of the curve without making a power or assurance calculation there.
    val test = inputs.test()
    val samples = curve.associateTo(sortedMapOf()) { it.size to checkNotNull(it.narrow) }
    samples[inputs.size] = chance
    samples[needed.size ?: needed.largestSize] = needed.probability

    fun refine(
        left: Int,
        right: Int,
    ) {
        if (right - left <= 1 || kotlin.math.abs(samples.getValue(right) - samples.getValue(left)) <= 0.025) return
        checkCancelled()
        val middle = left + (right - left) / 2
        samples[middle] = test.probabilityOfWidth(middle, inputs.narrowWidth)
        refine(left, middle)
        refine(middle, right)
    }
    samples.keys
        .toList()
        .zipWithNext()
        .forEach { (left, right) -> refine(left, right) }
    val points = samples.map { (size, value) -> Point(size.toDouble(), value) }
    val message =
        needed.size?.let { "The first size to reach ${inputs.targetLabel} is $it ${inputs.model.countLabel}." }
            ?: "The target requires more than ${needed.largestSize} ${inputs.model.countLabel}."
    return Chart(
        "Precision by size",
        "${inputs.intervalHelp} At ${inputs.countLabel}, the chance is ${percent(chance)}. $message",
        inputs.model.unit,
        listOf(Line("Narrow interval", Ink.POWER, points, marker = planned, targetMarker = recommended)),
        target = inputs.target,
        counts = true,
    )
}

private fun StudyPlan.plausible(
    sd: Double,
    probability: Double,
): Chart {
    val change = inputs.words.change
    // For a two-sided claim only the upper half of the level can count as a genuine gain.
    val level = if (inputs.twoSided) inputs.level / 2 else inputs.level
    val test = inputs.test(direction = AlternativeHypothesis.GREATER, alpha = level)
    val gains = grid(inputs.gain - 3.4 * sd, inputs.gain + 3.4 * sd, 120).toMutableList()
    val minimum = inputs.gainThatMatters
    val showMinimum = minimum in gains.first()..gains.last()
    if (showMinimum && minimum !in gains) gains.add(gains.indexOfFirst { it > minimum }, minimum)
    val all =
        gains.map {
            val z = (it - inputs.gain) / sd
            Point(it, exp(-z * z / 2) / (sd * sqrt(2 * PI)))
        }
    val found =
        buildList {
            for (point in all) {
                checkCancelled()
                // At a positive threshold the shaded area begins with a vertical edge.
                if (point.x == minimum && minimum > 0) add(Point(minimum, 0.0))
                val counts = point.x > 0 && point.x >= minimum
                add(Point(point.x, if (counts) point.y * test.power(inputs.size, point.x) else 0.0))
            }
        }
    return Chart(
        "Which plausible ${change}s the study would find",
        "Assurance is ${percent(probability)}. ${inputs.assuranceHelp}",
        "True $change (${inputs.words.unit})",
        listOf(
            Line("All plausible ${change}s", Ink.MUTED, all, fill = true),
            Line("Found", Ink.SUCCESS, found, fill = true),
        ),
        verticals = if (showMinimum) listOf(minimum) else emptyList(),
    )
}

private fun StudyPlan.sensitivity(): Chart {
    val change = inputs.words.change
    val larger = inputs.test(1.2 * inputs.spread)
    val limit = niceLimit(maxOf(1.4 * inputs.gain, 1.5 * larger.findEffect(inputs.size, 0.95)))
    val gains = grid(0.0, limit, 60)

    fun line(
        sd: Double,
        ink: Ink,
    ): Line {
        val test = inputs.test(sd)
        val points =
            gains.map {
                checkCancelled()
                Point(it, test.power(inputs.size, it))
            }
        return Line("SD ${rounded(sd)}", ink, points, marker = Point(inputs.gain, test.power(inputs.size, inputs.gain)))
    }
    val noisier = line(1.2 * inputs.spread, Ink.MUTED)
    return Chart(
        "If the $change or spread changes",
        "With a 20% larger standard deviation, power at the expected $change changes from ${percent(result.power)} " +
            "to ${percent(checkNotNull(noisier.marker).y)}. The markers show the expected $change.",
        "True $change (${inputs.words.unit})",
        listOf(line(0.8 * inputs.spread, Ink.SUCCESS), line(inputs.spread, Ink.POWER), noisier),
        target = inputs.target,
    )
}
