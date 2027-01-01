package com.axiotypic.studydesigner

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.axiotypic.studydesigner.causal.CausalAnalysis
import com.axiotypic.studydesigner.causal.GraphArrow
import com.axiotypic.studydesigner.causal.GraphEditor
import com.axiotypic.studydesigner.causal.GraphSelection
import com.axiotypic.studydesigner.causal.GraphVariable
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/** The Variables and Arrows lists provide the same edits without pointing or dragging. */
class GraphView(
    context: Context,
    attrs: AttributeSet?,
) : View(context, attrs) {
    internal lateinit var editor: GraphEditor
    internal lateinit var changed: () -> Unit
    internal lateinit var edit: (GraphSelection) -> Unit
    internal var analysis: CausalAnalysis? = null
        set(value) {
            field = value
            invalidate()
        }
    private val ink = Color.rgb(20, 54, 73)
    private val teal = Color.rgb(0, 106, 96)
    private val orange = Color.rgb(166, 63, 8)
    private val gray = Color.rgb(99, 119, 134)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val tip = Path()
    private val dashed = DashPathEffect(floatArrayOf(dp(6).toFloat(), dp(3).toFloat()), 0f)
    private val dotted = DashPathEffect(floatArrayOf(dp(2).toFloat(), dp(3).toFloat()), 0f)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val graph get() = editor.inputs.graph
    private val halfW get() = min(dp(47).toFloat(), width / 7.2f)
    private val halfH get() = dp(21).toFloat()
    private val marginX get() = halfW + dp(8)
    private val marginY get() = halfH + dp(10)

    private fun x(v: GraphVariable) = marginX + (width - 2 * marginX) * v.x.toFloat()

    private fun y(v: GraphVariable) = marginY + (height - 2 * marginY) * v.y.toFloat()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (a in graph.arrows) arrow(canvas, a)
        for (v in graph.variables) node(canvas, v)
        if (graph.variables.isEmpty()) {
            paint.color = gray
            paint.textSize = dp(14).toFloat()
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText(context.getString(R.string.empty_graph), width / 2f, height / 2f, paint)
        }
    }

    private fun arrow(
        canvas: Canvas,
        a: GraphArrow,
    ) {
        val from = graph[a.from]
        val to = graph[a.to]
        val dx = x(to) - x(from)
        val dy = y(to) - y(from)
        val distance = hypot(dx, dy)
        if (distance < 1f) return
        val ux = dx / distance
        val uy = dy / distance
        val cut = min(halfW / abs(ux), halfH / abs(uy)) + dp(2)
        if (distance <= cut * 2) return
        val endX = x(to) - cut * ux
        val endY = y(to) - cut * uy
        val bias = analysis?.mainFault?.arrows?.contains(a) == true
        val effect = analysis?.effectArrows?.contains(a) == true
        paint.color =
            when {
                bias -> orange
                effect -> teal
                else -> gray
            }
        paint.strokeWidth = if (effect || bias) dp(3).toFloat() else dp(1).toFloat()
        paint.style = Paint.Style.STROKE
        paint.pathEffect = if (bias) dashed else null
        canvas.drawLine(x(from), y(from), endX, endY, paint)
        paint.pathEffect = null
        paint.style = Paint.Style.FILL
        val length = dp(9)
        val wing = dp(4)
        tip.rewind()
        tip.moveTo(endX, endY)
        tip.lineTo(endX - length * ux - wing * uy, endY - length * uy + wing * ux)
        tip.lineTo(endX - length * ux + wing * uy, endY - length * uy - wing * ux)
        tip.close()
        canvas.drawPath(tip, paint)
    }

    private fun node(
        canvas: Canvas,
        v: GraphVariable,
    ) {
        val cx = x(v)
        val cy = y(v)
        val input = editor.inputs
        val fill =
            when (v.id) {
                input.cause -> teal
                input.outcome -> ink
                in input.adjusted -> Color.rgb(218, 246, 237)
                else -> Color.WHITE
            }
        val radius = dp(9).toFloat()
        box.set(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
        paint.style = Paint.Style.FILL
        paint.color = fill
        canvas.drawRoundRect(box, radius, radius, paint)
        paint.style = Paint.Style.STROKE
        paint.pathEffect = if (v.isMeasured) null else dotted
        paint.color = if (v.id in input.adjusted) teal else gray
        paint.strokeWidth = dp(1).toFloat()
        canvas.drawRoundRect(box, radius, radius, paint)
        paint.pathEffect = null
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.color = if (fill == ink || fill == teal) Color.WHITE else ink
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textSize = dp(12).toFloat()
        val available = 2 * (halfW - dp(4))
        val name = v.name
        val baseline = cy - (paint.ascent() + paint.descent()) / 2
        if (paint.measureText(name) <= available) {
            canvas.drawText(name, cx, baseline, paint)
        } else {
            val fits = paint.breakText(name, true, available, null)
            val split = name.lastIndexOf(' ', fits).takeIf { it > 0 } ?: fits
            val rest = name.substring(split).trimStart()
            val last =
                if (paint.measureText(rest) <= available) {
                    rest
                } else {
                    rest.take(paint.breakText(rest, true, available - paint.measureText("…"), null)) + "…"
                }
            canvas.drawText(name, 0, split, cx, baseline - dp(7), paint)
            canvas.drawText(last, cx, baseline + dp(7), paint)
        }
    }

    private var downX = 0f
    private var downY = 0f
    private var hit: GraphSelection = GraphSelection.None
    private var moved = false

    private fun pick(
        px: Float,
        py: Float,
    ): GraphSelection {
        val v = graph.variables.lastOrNull { abs(px - x(it)) <= halfW && abs(py - y(it)) <= halfH }
        if (v != null) return GraphSelection.Variable(v.id)
        var best: GraphSelection = GraphSelection.None
        var near = dp(14).toFloat()
        for (a in graph.arrows) {
            val start = graph[a.from]
            val end = graph[a.to]
            val dx = x(end) - x(start)
            val dy = y(end) - y(start)
            val t = ((px - x(start)) * dx + (py - y(start)) * dy) / (dx * dx + dy * dy)
            if (t !in 0f..1f) continue
            val distance = hypot(px - x(start) - t * dx, py - y(start) - t * dy)
            if (distance < near) {
                best = GraphSelection.Arrow(a.from, a.to)
                near = distance
            }
        }
        return best
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                moved = false
                hit = pick(downX, downY)
                if (hit is GraphSelection.Variable) parent.requestDisallowInterceptTouchEvent(true)
            }

            MotionEvent.ACTION_MOVE -> {
                if (hypot(event.x - downX, event.y - downY) > slop) moved = true
                val variable = hit as? GraphSelection.Variable
                if (moved && variable != null) {
                    if (!editor.isDragging) editor.beginDrag(variable.id)
                    editor.dragTo(
                        ((event.x - marginX) / (width - 2 * marginX)).toDouble(),
                        ((event.y - marginY) / (height - 2 * marginY)).toDouble(),
                    )
                    invalidate()
                }
            }

            MotionEvent.ACTION_UP -> {
                parent.requestDisallowInterceptTouchEvent(false)
                if (editor.isDragging) {
                    editor.finishDrag()
                    changed()
                } else if (!moved) {
                    performClick()
                }
                hit = GraphSelection.None
            }

            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                cancelDrag()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        if (hit != GraphSelection.None) edit(hit)
        return true
    }

    internal fun cancelDrag() {
        parent.requestDisallowInterceptTouchEvent(false)
        moved = true
        hit = GraphSelection.None
        editor.cancel()
        invalidate()
    }
}
