package com.axiotypic.studydesigner.causal

import com.axiotypic.studydesigner.RegressionInputs
import com.axiotypic.studydesigner.TestFields
import com.axiotypic.studydesigner.entered
import com.axiotypic.studydesigner.relativeRange
import com.axiotypic.studydesigner.usableSpread
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs

/** The gain in the planner is always positive, including when a lower score is the improvement. */
data class RegressionDesign(
    val cause: String,
    val outcome: String,
    val adjusted: List<String>,
    val spread: Double,
    val lowersOutcome: Boolean,
) {
    val description: String get() {
        val direction = if (lowersOutcome) "a decrease" else "an increase"
        val controls = if (adjusted.isEmpty()) "No adjustment." else "Adjust for ${adjusted.joinToString()}."
        return "One standard deviation more of $cause predicts $direction in $outcome. $controls"
    }
}

fun CausalAnalysis.toPlan(
    scoreSd: Double?,
    gainIsUncertain: Boolean = true,
): RegressionInputs? {
    val change = effect ?: return null
    val spread = current.spread ?: return null
    if (!current.isValid || !spread.isFinite() || spread <= 0 || !change.isFinite() || abs(change) <= SMALLEST_EFFECT) {
        return null
    }
    if (abs(change) !in relativeRange) return null
    val points =
        scoreSd?.takeIf { usableSpread(it) && usableSpread(it * spread) && usableSpread(it * abs(change) / 2) }
            ?: 10.0

    // Keep six decimals or six significant digits, whichever retains more precision.
    fun amount(value: Double): Double {
        val decimal = BigDecimal.valueOf(value)
        val places = maxOf(6, decimal.scale() - decimal.precision() + 6)
        return decimal.setScale(places, RoundingMode.HALF_EVEN).toDouble()
    }
    val gain = amount(points * abs(change))
    val graph = inputs.graph
    return RegressionInputs(
        fields =
            TestFields(
                gain = entered(gain),
                gainIsUncertain = gainIsUncertain,
                spread = entered(points),
                gainSd = entered(amount(gain / 2)),
                size = entered(checkNotNull(inputs.people)),
                target = entered(checkNotNull(inputs.targetPercent)),
                level = "0.025",
                twoSided = false,
            ),
        regression =
            RegressionDesign(
                graph[checkNotNull(inputs.cause)].name,
                graph[checkNotNull(inputs.outcome)].name,
                current.adjusted.map { graph[it].name },
                spread,
                change < 0,
            ),
    )
}
