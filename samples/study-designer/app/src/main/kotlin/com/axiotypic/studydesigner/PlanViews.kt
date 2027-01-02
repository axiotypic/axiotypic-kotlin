package com.axiotypic.studydesigner

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

internal fun View.dp(value: Int) = (resources.displayMetrics.density * value).roundToInt()

private val navy = Color.rgb(20, 54, 73)
internal val mint = Color.rgb(159, 235, 214)
private val muted = Color.rgb(79, 99, 113)

private val Ink.color: Int get() =
    when (this) {
        Ink.POWER -> Color.rgb(0, 103, 96)
        Ink.SUCCESS -> Color.rgb(151, 68, 14)
        Ink.MUTED -> muted
    }

internal fun LinearLayout.label(
    value: String,
    size: Int = 15,
    color: Int = navy,
    bold: Boolean = false,
    top: Int = 0,
): TextView {
    val label =
        TextView(context).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(0, dp(top), 0, 0)
        }
    addView(label)
    return label
}

private fun LinearLayout.row(): LinearLayout {
    val row =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isScreenReaderFocusable = true
        }
    addView(row, LinearLayout.LayoutParams(-1, -2))
    return row
}

private fun TextView.share(
    weight: Float,
    align: Int,
) {
    layoutParams = LinearLayout.LayoutParams(0, -2, weight)
    gravity = align
}

internal fun LinearLayout.showSummary(plan: StudyPage) {
    removeAllViews()
    for (pair in plan.chances.chunked(2)) {
        val main = row()
        main.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        for ((name, value) in pair) {
            val tile = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            tile.label(name, 15, Color.WHITE)
            tile.label(value, 29, mint, bold = true)
            main.addView(tile, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }
    for ((name, value) in plan.targets) {
        row().apply {
            label(name, 15, Color.WHITE, top = 12).share(1.6f, Gravity.START)
            label(value, 17, mint, bold = true, top = 12).share(1f, Gravity.END)
        }
    }
}

internal fun LinearLayout.showDetails(plan: StudyPage) {
    removeAllViews()
    plan.help.forEachIndexed { index, text -> label(text, color = muted, top = if (index == 0) 0 else 6) }
    val tableAfter = plan.charts.indexOfFirst { it.counts }
    for ((chartIndex, chart) in plan.charts.withIndex()) {
        label(chart.title, 20, bold = true, top = 24).isAccessibilityHeading = true
        val card =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background =
                    GradientDrawable().apply {
                        setColor(Color.WHITE)
                        cornerRadius = dp(14).toFloat()
                    }
            }
        addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        chart.lines.forEachIndexed { i, line ->
            val key = listOf("━━", "┅┅", "····")[i]
            card.label("$key  ${line.label}", 14, line.ink.color, bold = true).contentDescription = line.label
        }
        card.addView(PlanChartView(context, chart), LinearLayout.LayoutParams(-1, dp(190)))
        card.label(chart.axis, 13, muted).gravity = Gravity.CENTER
        card.label(chart.description, 15, navy, top = 10)
        if (chartIndex == tableAfter) plan.table?.let { showTable(plan.tableTitle, it) }
    }
    if (tableAfter == -1) plan.table?.let { showTable(plan.tableTitle, it) }
    if (plan.details.isEmpty()) return
    label(plan.detailsTitle, 20, bold = true, top = 24).isAccessibilityHeading = true
    for ((name, value) in plan.details) {
        row().apply {
            label(name, top = 10).share(2f, Gravity.START)
            label(value, bold = true, top = 10).share(1f, Gravity.END)
        }
    }
}

private fun LinearLayout.showTable(
    title: String,
    table: Table,
) {
    label(title, 20, bold = true, top = 22).isAccessibilityHeading = true

    fun cells(
        values: List<String>,
        header: Boolean,
    ) {
        val row = row()
        if (header) row.isAccessibilityHeading = true
        row.setPadding(dp(6), dp(8), dp(6), dp(8))
        if (header) row.setBackgroundColor(navy)
        for ((index, value) in values.withIndex()) {
            val cell = row.label(value, 14, if (header) Color.WHITE else navy, bold = header)
            cell.share(if (index == 1) 0.8f else 1.1f, if (index == 0) Gravity.START else Gravity.END)
        }
        if (!header) {
            row.contentDescription = table.headings.zip(values).joinToString(", ") { (name, value) -> "$name $value" }
        }
    }
    cells(table.headings, true)
    table.rows.forEachIndexed { index, values ->
        cells(values, false)
        if (index % 2 == 0) getChildAt(childCount - 1).setBackgroundColor(Color.WHITE)
    }
}

/** Text and the table next to each chart give its findings without requiring color or sight. */
@SuppressLint("ViewConstructor") // Only showDetails can supply the computed chart.
internal class PlanChartView(
    context: Context,
    private val chart: Chart,
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val area = Path()
    private val dash = DashPathEffect(floatArrayOf(dp(7).toFloat(), dp(4).toFloat()), 0f)
    private val dot = DashPathEffect(floatArrayOf(dp(2).toFloat(), dp(3).toFloat()), 0f)

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        paint.reset()
        paint.isAntiAlias = true
        paint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, resources.displayMetrics)
        val step = paint.fontSpacing
        val top = step
        val bottom = height - 1.6f * step
        val left = if (chart.target != null) paint.measureText("100%") + dp(6) else dp(4).toFloat()
        val right = width - dp(5).toFloat()
        if (right <= left || bottom <= top) return
        val first = chart.first
        val last = chart.last

        fun x(value: Double) = left + ((value - first) / (last - first)).toFloat() * (right - left)

        fun y(value: Double) = bottom - (value / chart.highest).toFloat() * (bottom - top)
        paint.strokeWidth = dp(1).toFloat()
        for (i in 0..4) {
            val y = y(chart.highest * i / 4)
            paint.color = Color.rgb(219, 228, 230)
            canvas.drawLine(left, y, right, y, paint)
            if (chart.target != null && i % 2 == 0) {
                paint.color = muted
                paint.textAlign = Paint.Align.RIGHT
                canvas.drawText("${25 * i}%", left - dp(5), y - (paint.ascent() + paint.descent()) / 2, paint)
            }
        }
        paint.color = navy
        paint.pathEffect = dash
        chart.target?.let { canvas.drawLine(left, y(it), right, y(it), paint) }
        paint.pathEffect = dot
        chart.ceiling?.let { canvas.drawLine(left, y(it), right, y(it), paint) }
        chart.verticals.forEach { canvas.drawLine(x(it), top, x(it), bottom, paint) }
        chart.lines.forEachIndexed { i, line ->
            path.rewind()
            val start = line.points.first()
            path.moveTo(x(start.x), y(start.y))
            for (point in line.points) path.lineTo(x(point.x), y(point.y))
            paint.pathEffect = null
            paint.color = line.ink.color
            paint.style = Paint.Style.FILL
            if (line.fill || chart.shadeTails) {
                area.set(path)
                area.lineTo(x(line.points.last().x), bottom)
                area.lineTo(x(start.x), bottom)
                area.close()
                paint.alpha = 64
                if (line.fill) {
                    canvas.drawPath(area, paint)
                } else {
                    for (cut in chart.verticals) {
                        canvas.save()
                        if (cut > 0) {
                            canvas.clipRect(x(cut), top, right, bottom)
                        } else {
                            canvas.clipRect(left, top, x(cut), bottom)
                        }
                        canvas.drawPath(area, paint)
                        canvas.restore()
                    }
                }
                paint.alpha = 255
            }
            paint.pathEffect =
                when (i) {
                    0 -> null
                    1 -> dash
                    else -> dot
                }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(2).toFloat()
            canvas.drawPath(path, paint)
            line.targetMarker?.let {
                paint.style = Paint.Style.STROKE
                paint.pathEffect = null
                canvas.drawCircle(x(it.x), y(it.y), dp(6).toFloat(), paint)
            }
            line.marker?.let {
                paint.style = Paint.Style.FILL
                paint.pathEffect = null
                canvas.drawCircle(x(it.x), y(it.y), dp(4).toFloat(), paint)
            }
        }
        // Measure and center the endpoint labels first. Drop intermediate labels that would overlap.
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.LEFT
        paint.pathEffect = null
        paint.color = muted
        val endLabel = chart.ticks.last().text
        val endX = width - paint.measureText(endLabel)
        var next = 0f
        val baseline = bottom + step
        for (i in 0 until chart.ticks.lastIndex) {
            val (value, text) = chart.ticks[i]
            val length = paint.measureText(text)
            val at = maxOf(0f, x(value) - length / 2)
            if (at >= next && at + length + dp(6) < endX) {
                canvas.drawText(text, at, baseline, paint)
                next = at + length + dp(6)
            }
        }
        canvas.drawText(endLabel, endX, baseline, paint)
    }
}
