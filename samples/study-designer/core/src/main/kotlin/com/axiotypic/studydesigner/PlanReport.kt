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
            .stripTrailingZeros()
            .toPlainString()
    } else {
        "Unbounded"
    }

/** Keep all digits when filling numeric fields. Their keyboards cannot enter an exponent. */
fun entered(value: Double): String = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()

private fun count(value: Int) = String.format(Locale.US, "%,d", value)

internal val PlanInputs.countLabel get() = "${count(size)} ${design.unit.lowercase()}"
internal val PlanInputs.targetLabel get() = entered(targetPercent) + "%"

internal fun percent(value: Double): String =
    when {
        value > 0.0 && value < 0.0005 -> "<0.1%"
        value < 1.0 && value >= 0.9995 -> ">99.9%"
        else -> String.format(Locale.US, "%.1f%%", 100 * value)
    }

internal fun PlanInputs.displayPower(value: Double) =
    if (regression == null) percent(value) else String.format(Locale.US, "%.2f%%", 100 * value)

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
                "${percent(1 - success.ceiling)} of the plausible gains are below zero."
        }

        success?.status == PlannedSizeStatus.LARGEST_SIZE_TOO_SMALL -> {
            val ceiling = inputs.ceilingLabel(success.ceiling)
            "Assurance can reach $target, but it takes more than the search limit of $limit " +
                "${inputs.design.unit.lowercase()}. The ceiling is $ceiling."
        }

        sizes.power.size == null -> {
            "No size up to $limit reaches $target power. The expected gain is small relative to the spread."
        }

        else -> {
            null
        }
    }
}

internal fun StudyPlan.sizeTable(): Table {
    val headings = listOfNotNull(inputs.design.unit, "Power", assurance?.let { "Assurance" })
    val selected = SizePoint(inputs.size, result.power, assurance)
    val sampled = curve.filterIndexed { i, _ -> i % maxOf(1, curve.size / 10) == 0 }
    val rows =
        (sampled + selected + curve.last()).distinctBy { it.size }.sortedBy { it.size }.map {
            listOfNotNull(count(it.size), inputs.displayPower(it.power), it.assurance?.let(::percent))
        }
    return Table(headings, rows)
}

internal fun StudyPlan.targetRows(): List<Pair<String, String>> =
    buildList {
        val unit = inputs.design.unit.lowercase()
        val target = inputs.targetLabel
        add("Size for $target power ($unit)" to sizes.power.describe())
        sizes.assurance?.let { add("Size for $target assurance ($unit)" to it.describe()) }
        if (assurance == null) add("Smallest gain for $target power" to "${rounded(smallestGain)} points")
    }

internal fun StudyPlan.detailRows(): List<Pair<String, String>> =
    buildList {
        add("Gain cutoff at the planned SD (points)" to rounded(result.criticalEstimate))
        add("Standard error" to rounded(result.standardError))
        add("Degrees of freedom" to count(result.degreesOfFreedom.toInt()))
        add("Wrong sign among significant results" to percent(result.wrongSignRate))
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

internal fun StudyPlan.report(): Report =
    with(ReportWriter()) {
        heading(1, "Power and assurance")
        heading(2, "Assumptions")
        with(inputs) {
            table(
                listOf("Assumption", "Value"),
                listOf(
                    listOf("Design", design.title),
                    listOf(design.unit, count(size)),
                    listOf("Expected gain", entered(gain)),
                    listOf(design.spreadLabel, entered(spread)),
                    listOf("SD of plausible gains", gainSd?.let(::entered) ?: "Fixed gain"),
                    listOf("Claim", if (twoSided) "Gain or loss (two-sided)" else "Gain only (one-sided)"),
                    listOf("Significance level", entered(level)),
                    listOf("Target", targetLabel),
                ),
            )
        }
        inputs.regression?.let {
            paragraph(it.description)
            paragraph("Ratio of residual standard deviations (outcome to cause) ${entered(it.spread)}.")
        }
        heading(2, "Results")
        notice?.let(::paragraph)
        table(listOf("Result", "Value"), (chances + targets + details).map { it.toList() })
        for (chart in charts) {
            heading(3, chart.title)
            paragraph(chart.description)
        }
        heading(2, "Chances by size")
        table(this@report.table.headings, this@report.table.rows)
        finish()
    }

/** Mean tests use axiotypic-statistics directly. A regression also needs the sample core and escaped names. */
internal fun StudyPlan.exampleCode(): String =
    with(inputs) {
        if (regression != null) return regressionCode()
        buildString {
            appendLine("import com.axiotypic.statistics.*")
            appendLine()
            appendLine("fun main() {")
            appendLine("    val size = $size")
            appendLine("    val gain = $gain")
            appendLine("    val target = $target")
            appendLine("    val test = PlannedTTest(")
            appendLine("        TTestDesign.${design.test}, $spread,")
            appendLine("        AlternativeHypothesis.$alternative, $level,")
            appendLine("    )")
            appendLine("    println(test.result(size, gain))")
            appendLine("    println(test.findSize(target, gain))")
            if (gainSd == null) {
                appendLine("    println(test.findEffect(size, target))")
            } else {
                appendLine("    val effects = NormalEffects(gain, $gainSd)")
                appendLine("    println(test.assurance(size, effects))")
                appendLine("    println(test.findSize(target, effects))")
            }
            appendLine("}")
        }
    }
