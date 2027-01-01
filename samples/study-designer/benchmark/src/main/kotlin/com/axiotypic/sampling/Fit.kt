package com.axiotypic.sampling

import java.util.Random
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

private const val CHAINS = 4
private const val WARMUP = 500
private const val DRAWS = 1000
private const val MAX_DEPTH = 10

/** Diagnostics count transitions after warm-up. */
data class Fit(
    val probability: Double,
    val width: Double,
    val divergences: Int,
    val depthHits: Int,
)

/** Fit just the simulated two-group model. The callback lets the phone request a stop during a chain. */
fun fit(
    index: Int,
    onFirstDraw: () -> Unit = {},
): Fit {
    val model = TwoGroups(index)
    val seeds = Random(10_000L + index)
    val gains = DoubleArray(CHAINS * DRAWS)
    var divergences = 0
    var depthHits = 0
    repeat(CHAINS) { chain ->
        val random = Random(seeds.nextLong())
        val steps = StepSize()
        var point = random.point()
        for (iteration in 1..WARMUP + DRAWS) {
            val move = Transition(model, random, point)
            point = move.sample(steps.size)
            if (iteration <= WARMUP) {
                steps.adapt(iteration, move.acceptance)
            } else {
                val draw = chain * DRAWS + iteration - WARMUP - 1
                gains[draw] = model.gain(point)
                if (draw == 0) onFirstDraw()
                if (move.divergent) divergences++
                if (move.reachedLimit) depthHits++
            }
        }
    }
    gains.sort()

    fun quantile(p: Double): Double {
        val position = gains.lastIndex * p
        val lower = position.toInt()
        return gains[lower] + (position - lower) * (gains[lower + 1] - gains[lower])
    }

    val probability = gains.count { it > 0 }.toDouble() / gains.size
    return Fit(probability, quantile(0.975) - quantile(0.025), divergences, depthHits)
}

private fun Random.point() = Point(nextGaussian(), nextGaussian(), nextGaussian())

// Dual averaging targets 90% acceptance during warm-up. Freeze the smoothed step size for retained draws.
private class StepSize {
    var size = 0.5
        private set
    private val targetLogSize = ln(10 * size)
    private var error = 0.0
    private var smoothed = 0.0

    fun adapt(
        iteration: Int,
        acceptance: Double,
    ) {
        val t = iteration.toDouble()
        error += (0.9 - acceptance - error) / (t + 10)
        val logSize = targetLogSize - sqrt(t) * error / 0.05
        smoothed += (logSize - smoothed) * t.pow(-0.75)
        size = exp(if (iteration == WARMUP) smoothed else logSize)
    }
}

private class State(
    val point: Point,
    val momentum: Point,
    val evaluation: Evaluation,
) {
    val joint = evaluation.logDensity - momentum.dot(momentum) / 2
}

private fun turned(
    left: State,
    right: State,
): Boolean {
    val distance = right.point - left.point
    return distance.dot(left.momentum) < 0 || distance.dot(right.momentum) < 0
}

// The ends are in integration order, which can run backward in time.
private class Branch(
    val first: State,
    val last: State,
    val candidate: Point,
    val count: Int,
    val stopped: Boolean,
)

/** Adapted from Hoffman and Gelman, algorithm 6. Average acceptance over all steps in the transition. */
private class Transition(
    private val model: TwoGroups,
    private val random: Random,
    point: Point,
) {
    private val start = State(point, random.point(), model.at(point))
    private val slice = start.joint + ln(1 - random.nextDouble())
    private var steps = 0
    private var totalAcceptance = 0.0
    val acceptance get() = totalAcceptance / steps
    var divergent = false
        private set
    var reachedLimit = false
        private set

    fun sample(size: Double): Point {
        var left = start
        var right = start
        var candidate = start.point
        var count = 1
        repeat(MAX_DEPTH) { depth ->
            val forward = random.nextBoolean()
            val branch = if (forward) grow(right, depth, size) else grow(left, depth, -size)
            if (branch.stopped) return candidate
            if (forward) right = branch.last else left = branch.last
            // At the top level, accept with probability min(1, new count / previous count).
            if (random.nextDouble() * count < branch.count) candidate = branch.candidate
            count += branch.count
            if (turned(left, right)) return candidate
        }
        reachedLimit = true
        return candidate
    }

    private fun grow(
        from: State,
        depth: Int,
        step: Double,
    ): Branch {
        if (depth == 0) return leapfrog(from, step)
        val a = grow(from, depth - 1, step)
        if (a.stopped) return a
        val b = grow(a.last, depth - 1, step)
        if (b.stopped) return b

        // Pick uniformly among the points above the slice in these two halves.
        val count = a.count + b.count
        val candidate = if (random.nextDouble() * count < b.count) b.candidate else a.candidate
        val stop = if (step > 0) turned(a.first, b.last) else turned(b.last, a.first)
        return Branch(a.first, b.last, candidate, count, stop)
    }

    private fun leapfrog(
        from: State,
        step: Double,
    ): Branch {
        if (Thread.interrupted()) throw InterruptedException()
        val half = from.momentum + from.evaluation.gradient * (step / 2)
        val point = from.point + half * step
        val evaluation = model.at(point)
        val next = State(point, half + evaluation.gradient * (step / 2), evaluation)
        val change = next.joint - start.joint
        steps++
        divergent = !change.isFinite() || change < -1000
        if (!divergent) totalAcceptance += exp(minOf(0.0, change))
        val count = if (next.joint >= slice) 1 else 0
        return Branch(next, next, point, count, divergent)
    }
}
