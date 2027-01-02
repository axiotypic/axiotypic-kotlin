package com.axiotypic.studydesigner.causal

sealed interface GraphSelection {
    data object None : GraphSelection

    data class Variable(
        val id: Int,
    ) : GraphSelection

    data class Arrow(
        val from: Int,
        val to: Int,
    ) : GraphSelection
}

/**
 * Edits a study without a screen. A drag previews positions in page coordinates from zero to one.
 * Only a completed change enters history. Each snapshot includes the selection.
 */
class GraphEditor(
    initial: CausalInputs = CausalInputs(),
) {
    private data class Snapshot(
        val inputs: CausalInputs,
        val selection: GraphSelection,
    )

    private val before = ArrayDeque<Snapshot>()
    private val after = ArrayDeque<Snapshot>()
    private var current = Snapshot(initial, GraphSelection.None)
    private var preview: Snapshot? = null

    val inputs get() = (preview ?: current).inputs
    val selection get() = (preview ?: current).selection
    val canUndo get() = before.isNotEmpty()
    val canRedo get() = after.isNotEmpty()
    val isDragging get() = preview != null
    private val study get() = current.inputs
    private val graph get() = study.graph

    fun select(selection: GraphSelection) {
        when (selection) {
            GraphSelection.None -> Unit
            is GraphSelection.Variable -> graph[selection.id]
            is GraphSelection.Arrow -> graph.arrow(selection.from, selection.to)
        }
        cancel()
        current = current.copy(selection = selection)
    }

    /** Keep applying a remedy, opening a file or choosing a whole set in one undo step. */
    fun replaceStudy(inputs: CausalInputs) = commit(inputs, GraphSelection.None)

    fun adjustFor(ids: List<Int>) =
        commit(CausalInputs(graph, study.cause, study.outcome, ids, study.people, study.targetPercent))

    fun addVariable(): Int {
        val variable = graph.newVariable()
        change(graph.edited(variables = graph.variables + variable), GraphSelection.Variable(variable.id))
        return variable.id
    }

    fun rename(
        id: Int,
        name: String,
    ) = change(graph.replace(graph[id].copy(name = name)))

    fun setMeasured(
        id: Int,
        measured: Boolean,
    ) = change(graph.replace(graph[id].copy(isMeasured = measured)))

    fun move(
        id: Int,
        x: Double,
        y: Double,
    ) = change(graph.move(id, x, y))

    fun arrange() = change(graph.arrange())

    fun addArrow(
        from: Int,
        to: Int,
        effect: Double = GraphArrow.DEFAULT_EFFECT,
    ) = change(
        graph.edited(arrows = graph.arrows + GraphArrow(from, to, effect)),
        GraphSelection.Arrow(from, to),
    )

    fun setEffect(
        from: Int,
        to: Int,
        effect: Double,
    ) = replaceArrow(from, to, GraphArrow(from, to, effect))

    /** Change either end or both in one edit. The effect and the arrow's place in the file stay the same. */
    fun reconnect(
        from: Int,
        to: Int,
        newFrom: Int = from,
        newTo: Int = to,
    ) = replaceArrow(from, to, graph.arrow(from, to).copy(from = newFrom, to = newTo))

    fun reverse(
        from: Int,
        to: Int,
    ) = reconnect(from, to, to, from)

    private fun replaceArrow(
        from: Int,
        to: Int,
        replacement: GraphArrow,
    ) {
        val old = graph.arrow(from, to)
        val arrows = graph.arrows.map { if (it == old) replacement else it }
        change(graph.edited(arrows = arrows), GraphSelection.Arrow(replacement.from, replacement.to))
    }

    fun deleteSelection() {
        // Keep the selected variable for undo, but drop any uncommitted position.
        if (isDragging) select(selection)
        val next =
            when (val part = current.selection) {
                GraphSelection.None -> {
                    return
                }

                is GraphSelection.Arrow -> {
                    graph.edited(arrows = graph.arrows - graph.arrow(part.from, part.to))
                }

                is GraphSelection.Variable -> {
                    graph.edited(
                        graph.variables.filterNot { it.id == part.id },
                        graph.arrows.filterNot { it.from == part.id || it.to == part.id },
                    )
                }
            }
        change(next, GraphSelection.None)
    }

    /** Choosing the other endpoint swaps the roles. An endpoint cannot also be an adjustment. */
    fun setCause(id: Int?) = setQuestion(id, if (id != null && id == study.outcome) study.cause else study.outcome)

    fun setOutcome(id: Int?) = setQuestion(if (id != null && id == study.cause) study.outcome else study.cause, id)

    fun setQuestion(
        cause: Int?,
        outcome: Int?,
    ) {
        val adjusted = study.adjusted.filterNot { it == cause || it == outcome }
        commit(CausalInputs(graph, cause, outcome, adjusted, study.people, study.targetPercent))
    }

    fun setAdjusted(
        id: Int,
        adjusted: Boolean,
    ) {
        graph[id]
        val ids = if (adjusted) study.adjusted + id else study.adjusted - id
        commit(CausalInputs(graph, study.cause, study.outcome, ids, study.people, study.targetPercent))
    }

    fun setPlan(
        people: Double?,
        targetPercent: Double?,
    ) = commit(CausalInputs(graph, study.cause, study.outcome, study.adjusted, people, targetPercent))

    fun beginDrag(id: Int) {
        graph[id]
        preview = current.copy(selection = GraphSelection.Variable(id))
    }

    fun dragTo(
        x: Double,
        y: Double,
    ) {
        val drag = preview ?: return
        val id = (drag.selection as GraphSelection.Variable).id
        preview = drag.copy(inputs = study.withGraph(graph.move(id, x, y)))
    }

    fun finishDrag() {
        val drag = preview ?: return
        commit(drag.inputs, drag.selection)
    }

    fun cancel() {
        preview = null
    }

    fun undo() {
        cancel()
        if (!canUndo) return
        after.addLast(current)
        current = before.removeLast()
    }

    fun redo() {
        cancel()
        if (!canRedo) return
        before.addLast(current)
        current = after.removeLast()
    }

    private fun change(
        next: CausalGraph,
        selection: GraphSelection = current.selection,
    ) = commit(study.withGraph(next), selection)

    private fun commit(
        next: CausalInputs,
        selection: GraphSelection = current.selection,
    ) {
        cancel()
        if (next.hasSameResults(study) && next.graph.variables == graph.variables && next.graph.lines == graph.lines) {
            select(selection)
            return
        }
        before.addLast(current)
        after.clear()
        current = Snapshot(next, selection)
    }
}
