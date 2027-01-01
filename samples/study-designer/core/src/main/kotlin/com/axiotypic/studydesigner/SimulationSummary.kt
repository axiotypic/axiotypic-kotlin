package com.axiotypic.studydesigner

import com.axiotypic.statistics.wilsonInterval
import java.text.NumberFormat
import java.util.Locale

/** Counts from independent studies with the same chance of finding a gain. */
class SimulationSummary(
    val successes: Int,
    val studies: Int,
) {
    private val interval = wilsonInterval(successes, studies)
    val rate = successes.toDouble() / studies
    val lower = interval.lower
    val upper = interval.upper

    fun report(): SimulationReport {
        val percent = NumberFormat.getPercentInstance(Locale.US).apply { maximumFractionDigits = 1 }
        return SimulationReport(
            count = "$successes of $studies",
            rate = percent.format(rate),
            interval = "${percent.format(lower)} to ${percent.format(upper)}",
        )
    }
}

data class SimulationReport(
    val count: String,
    val rate: String,
    val interval: String,
)
