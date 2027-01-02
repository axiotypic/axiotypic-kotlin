package com.axiotypic.studydesigner

import com.axiotypic.statistics.NormalEffects
import java.util.concurrent.CancellationException
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.round

internal data class Targets(
    val power: StudySize,
    val assurance: StudySize?,
    val precision: StudySize?,
)

internal data class SizePoint(
    val size: Int,
    val power: Double,
    val assurance: Double?,
    val narrow: Double?,
)

class StudyPlan internal constructor(
    val inputs: PlanInputs,
    internal val result: StudyResult,
    internal val assurance: Double?,
    internal val narrow: Double?,
    internal val sizes: Targets,
    internal val smallestGain: Double,
    internal val curve: List<SizePoint>,
) {
    internal val shareTooSmall =
        inputs.gainSd?.let {
            NormalEffects(inputs.gain, it).probabilityBelow(inputs.gainThatMatters)
        } ?: 0.0
    val table = sizeTable()
    val notice = sizeNotice()
    val chances =
        listOfNotNull(
            "Power" to inputs.model.displayPower(result.power),
            assurance?.let { "Assurance" to percent(it) },
            narrow?.let { "Narrow interval" to percent(it) },
            if (inputs.twoSided) "Wrong direction" to percent(result.wrongSignRate) else null,
        )
    val targets = targetRows()
    val details = detailRows()
    val charts = charts()
    private val change = inputs.words.change
    private val sides = if (inputs.twoSided) "two-sided" else "one-sided"
    val page =
        StudyPage(
            assumptions = inputs.assumptions(),
            notes =
                inputs.model.notes +
                    if (inputs.words.decrease) {
                        listOf("Positive values measure a decrease in ${inputs.words.outcome}.")
                    } else {
                        emptyList()
                    },
            notice = notice,
            chances = chances,
            targets = targets,
            details = details,
            detailsTitle = "Test details",
            charts = charts,
            table = table,
            tableTitle = "Chances by size",
            help =
                listOfNotNull(
                    "Power is the chance of a significant result in a $sides test " +
                        "if the true $change equals the expected $change.",
                    assurance?.let { inputs.assuranceHelp },
                    narrow?.let { inputs.intervalHelp },
                    if (inputs.twoSided) {
                        "Wrong direction is the share of significant results that show ${inputs.words.otherResult} " +
                            "when the true $change equals the expected $change."
                    } else {
                        null
                    },
                ),
            code = inputs.model.code(inputs),
        )
    val report get() = page.report
    val code get() = page.code
}

/** One planner per worker. Keep only the last complete search and size curve. */
class StudyPlanner {
    private var search: Pair<PlanInputs, Targets>? = null
    private var series: Pair<PlanInputs, List<SizePoint>>? = null

    fun calculate(inputs: StudyInputs): StudyPage {
        require(inputs.problems.isEmpty()) { "Complete the study before calculating a plan." }
        checkCancelled()
        return inputs.calculate(this)
    }

    fun plan(inputs: PlanInputs): StudyPlan {
        checkCancelled()
        val test = inputs.test()
        val effects = inputs.gainSd?.let { NormalEffects(inputs.gain, it) }

        fun narrow(size: Int) = if (inputs.twoSided) test.probabilityOfWidth(size, inputs.narrowWidth) else null

        val key = inputs.copy(size = 0)
        val sizes =
            search?.takeIf { it.first == key }?.second ?: run {
                val power = test.findSize(inputs.target, inputs.gain)
                checkCancelled()
                val success = effects?.let { test.findSize(inputs.target, it, inputs.gainThatMatters) }
                checkCancelled()
                val precision = if (inputs.twoSided) test.findSizeForWidth(inputs.target, inputs.narrowWidth) else null
                Targets(power, success, precision).also { search = key to it }
            }

        // Keep distant targets in the report without compressing the chart around zero.
        var largest = inputs.size
        for (size in listOfNotNull(sizes.power.size, sizes.assurance?.size)) {
            if (size <= 10 * largest) largest = maxOf(size, largest)
        }
        val curveKey = key.copy(targetPercent = 0.0)
        val curve =
            series?.takeIf { it.first == curveKey && it.second.last().size in largest..(10 * largest) }?.second ?: run {
                val end = niceLimit(maxOf(10.0, largest * 1.35)).toInt()
                val start = inputs.model.minimum
                val points =
                    (0..79).map { start + round((end - start) * (it / 79.0).pow(1.7)).toInt() }.distinct().map {
                        checkCancelled()
                        SizePoint(
                            it,
                            test.power(it, inputs.gain),
                            effects?.let { distribution ->
                                test.assurance(it, distribution, inputs.gainThatMatters)
                            },
                            narrow(it),
                        )
                    }
                checkCancelled()
                series = curveKey to points
                points
            }
        val size = inputs.size
        val result = test.result(size, inputs.gain)
        val assurance = effects?.let { test.assurance(size, it, inputs.gainThatMatters) }
        checkCancelled()
        return StudyPlan(inputs, result, assurance, narrow(size), sizes, test.findEffect(size, inputs.target), curve)
    }
}

internal fun checkCancelled() {
    if (Thread.currentThread().isInterrupted) throw CancellationException()
}

internal fun niceLimit(value: Double): Double {
    val scale = 10.0.pow(floor(log10(value)))
    val steps = doubleArrayOf(1.0, 1.2, 1.5, 2.0, 2.5, 3.0, 4.0, 5.0, 6.0, 8.0, 10.0)
    return scale * steps.first { it * scale >= value * (1 - 1e-9) || it == 10.0 }
}
