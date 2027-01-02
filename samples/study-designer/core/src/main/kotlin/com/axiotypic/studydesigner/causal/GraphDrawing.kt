package com.axiotypic.studydesigner.causal

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/** Positions and touch targets in Android density-independent pixels. */
class GraphDrawing(
    val graph: CausalGraph,
    val width: Float,
) {
    data class Box(
        val x: Float,
        val y: Float,
        val halfWidth: Float,
        val halfHeight: Float,
    ) {
        fun contains(
            px: Float,
            py: Float,
        ) = abs(x - px) <= halfWidth && abs(y - py) <= halfHeight

        internal fun overlap(other: Box): Float {
            val dx = halfWidth + other.halfWidth + 2 - abs(x - other.x)
            val dy = halfHeight + other.halfHeight + 2 - abs(y - other.y)
            return maxOf(0f, dx) * maxOf(0f, dy)
        }
    }

    data class Arrow(
        val edge: GraphArrow,
        val startX: Float,
        val startY: Float,
        val tipX: Float,
        val tipY: Float,
        val text: String,
        val label: Box,
    ) {
        val selection = GraphSelection.Arrow(edge.from, edge.to)
        val length = hypot(tipX - startX, tipY - startY)
        val headLength = min(9f, 0.75f * length)
        val ux = (tipX - startX) / length
        val uy = (tipY - startY) / length

        internal fun distance(
            x: Float,
            y: Float,
        ): Float {
            val along = ((x - startX) * ux + (y - startY) * uy).coerceIn(0f, length)
            return hypot(x - startX - along * ux, y - startY - along * uy)
        }

        /** When both ends are in reach, the nearer one wins. Break a tie at the head. */
        fun endAt(
            x: Float,
            y: Float,
        ): Int? {
            val from = hypot(x - startX, y - startY)
            val to = hypot(x - tipX, y - tipY)
            if (min(from, to) > 12f) return null
            // Project from the midpoint so a rounded midpoint still counts as an exact tie.
            val along = (x - (startX + tipX) / 2) * ux + (y - (startY + tipY) / 2) * uy
            return if (along >= 0f) edge.to else edge.from
        }
    }

    companion object {
        private const val HALF_HEIGHT = 21f
        private const val MARGIN_Y = HALF_HEIGHT + 10f
        private const val LABEL_HALF_HEIGHT = 9f
        private val shares = floatArrayOf(0.5f, 0.42f, 0.58f, 0.34f, 0.66f, 0.26f, 0.74f)

        fun height(graph: CausalGraph) = 2 * MARGIN_Y + (graph.lines - 1) * 72
    }

    val height = height(graph)
    private val halfWidth = min(47f, width / 7.6f)
    private val marginX = halfWidth + 8f
    private val across = width - 2 * marginX
    private val down = height - 2 * MARGIN_Y
    val boxes =
        graph.variables.associate { v ->
            v.id to Box(marginX + across * v.x.toFloat(), MARGIN_Y + down * v.y.toFloat(), halfWidth, HALF_HEIGHT)
        }
    val arrows =
        buildList<Arrow> {
            for (edge in graph.arrows) {
                val from = boxes.getValue(edge.from)
                val to = boxes.getValue(edge.to)
                val dx = to.x - from.x
                val dy = to.y - from.y
                // Leave two dp of space at each box. Overlapping boxes have no visible segment.
                val cut = min((halfWidth + 2) / abs(dx), (HALF_HEIGHT + 2) / abs(dy))
                if (cut >= 0.5f || hypot(dx, dy) * (1 - 2 * cut) < 3f) continue
                val text = BigDecimal.valueOf(edge.effect).setScale(2, RoundingMode.HALF_UP).toPlainString()
                val startX = from.x + dx * cut
                val startY = from.y + dy * cut
                val tipX = to.x - dx * cut
                val tipY = to.y - dy * cut
                val label = placeLabel(startX, startY, tipX - startX, tipY - startY, text.length, this)
                add(Arrow(edge, startX, startY, tipX, tipY, text, label))
            }
        }

    fun graphX(x: Float) = ((x - marginX) / across).toDouble()

    fun graphY(y: Float) = ((y - MARGIN_Y) / down).toDouble()

    fun variableAt(
        x: Float,
        y: Float,
    ) = graph.variables.lastOrNull { boxes.getValue(it.id).contains(x, y) }?.id

    fun pick(
        x: Float,
        y: Float,
    ): GraphSelection {
        variableAt(x, y)?.let { return GraphSelection.Variable(it) }
        arrows.lastOrNull { it.label.contains(x, y) }?.let { return it.selection }
        val nearest = arrows.minByOrNull { it.distance(x, y) }
        return if (nearest != null && nearest.distance(x, y) <= 14f) nearest.selection else GraphSelection.None
    }

    // Try the middle of the whole arrow first, then either side. On a narrow screen a short
    // horizontal arrow can need a label above or below both boxes, offset to avoid a third.
    private fun placeLabel(
        x: Float,
        y: Float,
        dx: Float,
        dy: Float,
        characters: Int,
        placed: List<Arrow>,
    ): Box {
        val w = 4f + 3.5f * characters
        val h = LABEL_HALF_HEIGHT
        val length = hypot(dx, dy)
        val nx = -dy / length
        val ny = dx / length
        var best: Box? = null
        var least = Float.POSITIVE_INFINITY

        fun consider(
            cx: Float,
            cy: Float,
        ): Boolean {
            // Android clips at the canvas edge. Keep every candidate inside the view.
            val label = Box(cx.coerceIn(w, maxOf(w, width - w)), cy.coerceIn(h, height - h), w, h)
            var cost = 0f
            for (box in boxes.values) cost += 2 * label.overlap(box)
            for (arrow in placed) cost += label.overlap(arrow.label)
            if (cost < least) {
                best = label
                least = cost
            }
            return cost == 0f
        }

        val beside = abs(nx) * w + abs(ny) * h + 4
        val hidden = min(2 * w / abs(dx), 2 * h / abs(dy))
        for (offset in floatArrayOf(0f, beside, -beside)) {
            if (offset == 0f && hidden > 0.6f) continue
            for (share in shares) {
                if (consider(x + share * dx + offset * nx, y + share * dy + offset * ny)) return checkNotNull(best)
            }
        }
        if (length < 2 * w && abs(dx) > abs(dy)) {
            val outside = HALF_HEIGHT + h + 3 + abs(dy) / 2
            for (shift in floatArrayOf(0f, -w, w, -2 * w, 2 * w)) {
                val cx = x + dx / 2 + shift
                val cy = y + dy / 2
                if (consider(cx, cy - outside) || consider(cx, cy + outside)) break
            }
        }
        return checkNotNull(best)
    }
}
