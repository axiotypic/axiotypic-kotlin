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
import com.axiotypic.studydesigner.causal.GraphDrawing
import com.axiotypic.studydesigner.causal.GraphEditor
import com.axiotypic.studydesigner.causal.GraphSelection
import com.axiotypic.studydesigner.causal.GraphVariable
import kotlin.math.hypot
import kotlin.math.roundToInt

/** The Variables and Arrows lists provide the same edits without pointing or dragging. */
class GraphView(
    context: Context,
    attrs: AttributeSet?,
) : View(context, attrs) {
    internal lateinit var editor: GraphEditor
    internal lateinit var changed: () -> Unit
    internal lateinit var reconnect: (GraphSelection.Arrow, Int, Int) -> Unit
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
    private val dashed = DashPathEffect(floatArrayOf(6f, 3f), 0f)
    private val dotted = DashPathEffect(floatArrayOf(2f, 3f), 0f)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val scale get() = resources.displayMetrics.density
    private val graph get() = editor.inputs.graph
    private var cached: GraphDrawing? = null
    internal val drawing: GraphDrawing
        get() {
            val span = width / scale
            cached?.takeIf { it.graph === graph && it.width == span }?.let { return it }
            return GraphDrawing(graph, span).also { cached = it }
        }

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) {
        val height = (GraphDrawing.height(graph) * scale).roundToInt()
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), resolveSize(height, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.save()
        canvas.scale(scale, scale)
        val layout = drawing
        for (a in layout.arrows) arrow(canvas, a)
        for (a in layout.arrows) label(canvas, a)
        for (v in graph.variables) node(canvas, v, layout.boxes.getValue(v.id))
        if (graph.variables.isEmpty()) {
            paint.color = gray
            paint.textSize = 14f
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText(context.getString(R.string.empty_graph), layout.width / 2, layout.height / 2, paint)
        }
        canvas.restore()
    }

    private fun color(a: GraphDrawing.Arrow) =
        when {
            analysis?.mainFault?.arrows?.contains(a.edge) == true -> orange
            analysis?.effectArrows?.contains(a.edge) == true -> teal
            else -> gray
        }

    private fun arrow(
        canvas: Canvas,
        a: GraphDrawing.Arrow,
    ) {
        paint.color = color(a)
        paint.strokeWidth = if (paint.color == gray) 1.5f else 3f
        paint.style = Paint.Style.STROKE
        paint.pathEffect = if (paint.color == orange) dashed else null
        val x = a.tipX - a.headLength * a.ux
        val y = a.tipY - a.headLength * a.uy
        canvas.drawLine(a.startX, a.startY, x + a.ux, y + a.uy, paint)
        paint.pathEffect = null
        paint.style = Paint.Style.FILL
        val wing = a.headLength * 0.48f
        tip.rewind()
        tip.moveTo(a.tipX, a.tipY)
        tip.lineTo(x - wing * a.uy, y + wing * a.ux)
        tip.lineTo(x + wing * a.uy, y - wing * a.ux)
        tip.close()
        canvas.drawPath(tip, paint)
        if (editor.selection == a.selection) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.5f
            canvas.drawCircle(a.startX, a.startY, 4f, paint)
            canvas.drawCircle(a.tipX, a.tipY, 4f, paint)
            if (moved && hit == a.selection && end != null) {
                val atTail = end == a.edge.from
                val startX = if (atTail) a.tipX else a.startX
                val startY = if (atTail) a.tipY else a.startY
                canvas.drawLine(startX, startY, dragX, dragY, paint)
            }
        }
    }

    private fun label(
        canvas: Canvas,
        a: GraphDrawing.Arrow,
    ) {
        val (x, y, w, h) = a.label
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        canvas.drawRoundRect(x - w, y - h, x + w, y + h, 4f, 4f, paint)
        val color = color(a)
        paint.color = if (color == gray) ink else color
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textSize = 11f
        canvas.drawText(a.text, x, y - (paint.ascent() + paint.descent()) / 2, paint)
    }

    private fun node(
        canvas: Canvas,
        v: GraphVariable,
        bounds: GraphDrawing.Box,
    ) {
        val (cx, cy, halfW, halfH) = bounds
        val input = editor.inputs
        val fill =
            when (v.id) {
                input.cause -> teal
                input.outcome -> ink
                in input.adjusted -> Color.rgb(218, 246, 237)
                else -> Color.WHITE
            }
        val radius = 9f
        box.set(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
        paint.style = Paint.Style.FILL
        paint.color = fill
        canvas.drawRoundRect(box, radius, radius, paint)
        paint.style = Paint.Style.STROKE
        paint.pathEffect = if (v.isMeasured) null else dotted
        paint.color = if (v.id in input.adjusted) teal else gray
        paint.strokeWidth = 1f
        canvas.drawRoundRect(box, radius, radius, paint)
        paint.pathEffect = null
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.color = if (fill == ink || fill == teal) Color.WHITE else ink
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textSize = 12f
        val available = maxOf(0f, 2 * (halfW - 4f))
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
            canvas.drawText(name, 0, split, cx, baseline - 7f, paint)
            canvas.drawText(last, cx, baseline + 7f, paint)
        }
    }

    private var downX = 0f
    private var downY = 0f
    private var hit: GraphSelection = GraphSelection.None
    private var moved = false

    private var end: Int? = null
    private var dragX = 0f
    private var dragY = 0f

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x / scale
        val y = event.y / scale
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                moved = false
                val layout = drawing
                val selected = layout.arrows.find { it.selection == editor.selection }
                end = selected?.endAt(x, y)
                hit = if (selected != null && end != null) selected.selection else layout.pick(x, y)
                if (hit is GraphSelection.Variable || end != null) parent.requestDisallowInterceptTouchEvent(true)
            }

            MotionEvent.ACTION_MOVE -> {
                if (hypot(event.x - downX, event.y - downY) > slop) moved = true
                val variable = hit as? GraphSelection.Variable
                if (moved && variable != null) {
                    if (!editor.isDragging) editor.beginDrag(variable.id)
                    editor.dragTo(drawing.graphX(x), drawing.graphY(y))
                    invalidate()
                } else if (moved && end != null) {
                    dragX = x
                    dragY = y
                    invalidate()
                }
            }

            MotionEvent.ACTION_UP -> {
                parent.requestDisallowInterceptTouchEvent(false)
                val arrow = hit as? GraphSelection.Arrow
                val endpoint = end
                if (editor.isDragging) {
                    editor.finishDrag()
                    changed()
                } else if (!moved) {
                    performClick()
                } else if (arrow != null && endpoint != null) {
                    drawing.variableAt(x, y)?.let { reconnect(arrow, endpoint, it) }
                }
                hit = GraphSelection.None
                end = null
                invalidate()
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
        end = null
        editor.cancel()
        invalidate()
    }
}
