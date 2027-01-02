package com.axiotypic.studydesigner

import com.axiotypic.statistics.PlannedSizeStatus
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.abs

data class Table(
    val headings: List<String>,
    val rows: List<List<String>>,
)

data class Report(
    val markdown: String,
    val html: String,
)

fun rounded(value: Double): String = rounded(value, 3)

internal fun rounded(
    value: Double,
    digits: Int,
): String =
    if (value.isFinite()) {
        BigDecimal
            .valueOf(value)
            .round(MathContext(digits, RoundingMode.HALF_UP))
            .display()
    } else {
        "Unbounded"
    }

private fun BigDecimal.display(): String {
    val value = stripTrailingZeros()
    val exponent = value.precision() - value.scale() - 1
    if (exponent in -4..6) return value.toPlainString()
    val power = exponent.toString().map { "⁰¹²³⁴⁵⁶⁷⁸⁹⁻"["0123456789-".indexOf(it)] }.joinToString("")
    return "${value.movePointLeft(exponent).toPlainString()} × 10$power"
}

internal fun measurement(value: Double) = BigDecimal.valueOf(value).display()

/** Keep editable fields and generated programs free of display formatting. */
fun entered(value: Double): String = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()

private fun count(value: Int) = String.format(Locale.US, "%,d", value)

internal val PlanInputs.countLabel get() = "${count(size)} ${model.countLabel}"
internal val PlanInputs.levelLabel get() =
    if (sigma == null) measurement(level) else "${entered(sigma)} sigma (${rounded(level, 8)})"

internal val PlanInputs.targetLabel get() = entered(targetPercent) + "%"

internal fun percent(value: Double): String =
    when {
        value > 0.0 && value < 0.0005 -> "<0.1%"
        value < 1.0 && value >= 0.9995 -> ">99.9%"
        else -> String.format(Locale.US, "%.1f%%", 100 * value)
    }

// Only round if half a unit in the last displayed place cannot move the ceiling across the target.
internal fun PlanInputs.ceilingLabel(ceiling: Double): String {
    val gap = abs(ceiling - target)
    return when {
        gap > 0.0005 -> percent(ceiling)
        gap > 0.000005 -> String.format(Locale.US, "%.3f%%", ceiling * 100)
        ceiling < target -> "just below $targetLabel"
        ceiling > target -> "just above $targetLabel"
        else -> targetLabel
    }
}

internal val PlanInputs.minimumLabel get() =
    if (gainThatMatters == 0.0) "zero" else "${measurement(gainThatMatters)} ${words.unit}"

internal val PlanInputs.assuranceHelp get() =
    if (gainThatMatters == 0.0) {
        "Assurance is the chance of finding a real ${words.change}, averaged over the plausible ${words.change}s."
    } else {
        "Assurance counts a significant ${words.change} only if the true ${words.change} is at least $minimumLabel. " +
            "The test still compares the ${words.change} with zero."
    }

internal val PlanInputs.intervalHelp get() =
    "A narrow ${percent(1 - level)} confidence interval is at most ${measurement(narrowWidth)} ${words.unit} wide."

private fun StudySize.describe() =
    when (status) {
        PlannedSizeStatus.FOUND -> count(checkNotNull(size))
        PlannedSizeStatus.OUT_OF_REACH -> "No size"
        PlannedSizeStatus.LARGEST_SIZE_TOO_SMALL -> "Over ${count(largestSize)}"
    }

internal fun StudyPlan.sizeNotice(): String? {
    val target = inputs.targetLabel
    val success = sizes.assurance
    val limit = count(sizes.power.largestSize)
    return when {
        success?.status == PlannedSizeStatus.OUT_OF_REACH -> {
            "No size can reach $target assurance. The ceiling is ${inputs.ceilingLabel(success.ceiling)} because " +
                "${percent(shareTooSmall)} of the plausible ${inputs.words.change}s are below ${inputs.minimumLabel}."
        }

        success?.status == PlannedSizeStatus.LARGEST_SIZE_TOO_SMALL -> {
            val ceiling = inputs.ceilingLabel(success.ceiling)
            "Assurance can reach $target, but it takes more than the search limit of $limit " +
                "${inputs.model.countLabel}. The ceiling is $ceiling."
        }

        sizes.power.size == null -> {
            "No size up to $limit reaches $target power. " +
                "The expected ${inputs.words.change} is small relative to the spread."
        }

        else -> {
            null
        }
    }
}

internal fun StudyPlan.sizeTable(): Table {
    val headings = listOfNotNull(inputs.model.unit, "Power", assurance?.let { "Assurance" }, narrow?.let { "Narrow" })
    val selected = SizePoint(inputs.size, result.power, assurance, narrow)
    val sampled = curve.filterIndexed { i, _ -> i % maxOf(1, curve.size / 10) == 0 }
    val rows =
        (sampled + selected + curve.last()).distinctBy { it.size }.sortedBy { it.size }.map {
            listOfNotNull(
                count(it.size),
                inputs.model.displayPower(it.power),
                it.assurance?.let(::percent),
                it.narrow?.let(::percent),
            )
        }
    return Table(headings, rows)
}

internal fun StudyPlan.targetRows(): List<Pair<String, String>> =
    buildList {
        val unit = inputs.model.countLabel
        val target = inputs.targetLabel
        add("Size for $target power ($unit)" to sizes.power.describe())
        sizes.assurance?.let { add("Size for $target assurance ($unit)" to it.describe()) }
        sizes.precision?.let { add("Size for $target narrow intervals ($unit)" to it.describe()) }
        if (assurance == null) {
            add("Smallest ${inputs.words.change} for $target power" to "${rounded(smallestGain)} ${inputs.words.unit}")
        }
    }

internal fun StudyPlan.detailRows(): List<Pair<String, String>> =
    buildList {
        val words = inputs.words
        add("${words.heading} cutoff at the planned SD (${words.unit})" to rounded(result.criticalEstimate))
        add("Standard error" to rounded(result.standardError))
        add("Degrees of freedom" to count(result.degreesOfFreedom.toInt()))
        val factor = result.exaggeration
        val text = if (factor.isFinite()) String.format(Locale.US, "%.2f×", factor) else "Unbounded"
        add("Average exaggeration of significant estimates" to text)
    }

internal class ReportWriter {
    private val markdown = StringBuilder()
    private val html = StringBuilder()

    private fun String.markdownText() =
        buildString {
            for (c in this@markdownText) {
                if (c in "\\`*_{}[]<>|~") append('\\')
                append(c)
            }
        }

    private fun String.escape() = replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    fun heading(
        level: Int,
        title: String,
    ) {
        markdown.appendLine("#".repeat(level) + " " + title).appendLine()
        html.appendLine("<h$level>${title.escape()}</h$level>")
    }

    fun paragraph(text: String) {
        markdown.appendLine(text.markdownText()).appendLine()
        html.appendLine("<p>${text.escape()}</p>")
    }

    fun table(
        labels: List<String>,
        rows: List<List<String>>,
    ) {
        fun row(
            cells: List<String>,
            tag: String,
        ) {
            markdown.appendLine(cells.joinToString(" | ", "| ", " |") { it.markdownText() })
            html.appendLine(cells.joinToString("", "<tr>", "</tr>") { "<$tag>${it.escape()}</$tag>" })
        }
        html.appendLine("<table><thead>")
        row(labels, "th")
        markdown.appendLine(labels.joinToString(" | ", "| ", " |") { "---" })
        html.appendLine("</thead><tbody>")
        rows.forEach { row(it, "td") }
        html.appendLine("</tbody></table>")
        markdown.appendLine()
    }

    fun finish() = Report(markdown.toString(), html.toString())
}

internal fun PlanInputs.assumptions() =
    listOfNotNull(
        "Design" to model.kind.title,
        model.unit to count(size),
        words.amount("Expected ${words.change}") to measurement(gain),
        model.spreadLabel to measurement(spread),
        "SD of plausible ${words.change}s" to (gainSd?.let(::measurement) ?: "Fixed ${words.change}"),
        gainSd?.let { "Smallest ${words.change} that matters (${words.unit})" to measurement(gainThatMatters) },
        if (twoSided) "Maximum interval width (${words.unit})" to measurement(narrowWidth) else null,
        "Claim" to
            if (twoSided) {
                "${words.heading} or ${words.opposite} (two-sided)"
            } else {
                "${words.heading} only (one-sided)"
            },
        "Significance level" to levelLabel,
        "Target" to targetLabel,
    )

/** A complete page, independent of how the study produced its results. */
class StudyPage(
    val assumptions: List<Pair<String, String>>,
    val chances: List<Pair<String, String>>,
    val code: String,
    val notes: List<String> = emptyList(),
    val notice: String? = null,
    val targets: List<Pair<String, String>> = emptyList(),
    val details: List<Pair<String, String>> = emptyList(),
    val detailsTitle: String = "",
    val charts: List<Chart> = emptyList(),
    val table: Table? = null,
    val tableTitle: String = "",
    val help: List<String> = emptyList(),
) {
    val report: Report =
        with(ReportWriter()) {
            heading(1, "Power and assurance")
            heading(2, "Assumptions")
            table(listOf("Assumption", "Value"), assumptions.map { it.toList() })
            notes.forEach(::paragraph)
            heading(2, "Results")
            notice?.let(::paragraph)
            table(listOf("Result", "Value"), (chances + targets + details).map { it.toList() })
            for (chart in charts) {
                heading(3, chart.title)
                paragraph(chart.description)
            }
            table?.let {
                heading(2, tableTitle)
                table(it.headings, it.rows)
            }
            finish()
        }
}
