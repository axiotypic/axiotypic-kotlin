package com.axiotypic.studydesigner.causal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class GraphEditorTest {
    @Test
    fun `adding a variable works even when the largest and smallest IDs are taken`() {
        val first = GraphVariable(Int.MAX_VALUE, "First")
        val second = GraphVariable(Int.MIN_VALUE, "Second")
        val initial = CausalInputs(CausalGraph(listOf(first, second)), cause = first.id, outcome = second.id)
        val editor = GraphEditor(initial)
        val added = editor.addVariable()
        assertEquals("New variable", editor.inputs.graph[added].name)
        assertEquals(first, editor.inputs.graph[first.id])
        assertEquals(second, editor.inputs.graph[second.id])
        editor.undo()
        assertSame(initial, editor.inputs)
    }

    @Test
    fun `a file keeps adjustments in declaration order even with custom variable IDs`() {
        val graph = CausalGraph(listOf(GraphVariable(7, "A"), GraphVariable(3, "B")))
        val study = CausalInputs(graph, adjusted = listOf(3, 7, 3))
        val saved = GraphFile.write(study)
        assertEquals(saved, GraphFile.write(GraphFile.read(saved).inputs))
    }

    @Test
    fun `delete during a drag removes the visible selection and drops its preview`() {
        val editor = GraphEditor(GraphFile.read("dag { A -> B C }").inputs)
        val initial = editor.inputs
        editor.select(GraphSelection.Arrow(0, 1))
        editor.beginDrag(2)
        editor.dragTo(0.1, 0.1)
        editor.deleteSelection()
        editor.finishDrag()
        assertEquals(
            listOf("A", "B"),
            editor.inputs.graph.variables
                .map { it.name },
        )
        assertEquals(initial.graph.arrows, editor.inputs.graph.arrows)
        editor.undo()
        assertSame(initial, editor.inputs)
        assertEquals(GraphSelection.Variable(2), editor.selection)
    }

    @Test
    fun `unique names use the case rules of the dotnet reader`() {
        val editor = GraphEditor()
        val names = listOf("I", "\u0131", "\u0130", "S", "\u017f", "K", "\u212a", "\u00df", "\u1e9e")
        for (name in names) editor.rename(editor.addVariable(), name)
        val saved = GraphFile.write(editor.inputs)
        assertEquals(
            names,
            GraphFile
                .read(saved)
                .inputs.graph.variables
                .map { it.name },
        )

        val id = editor.addVariable()
        val other = editor.addVariable()
        for ((first, second) in listOf("Score" to "score", "\u03c2" to "\u03c3", "\ud801\udc00" to "\ud801\udc28")) {
            editor.rename(id, first)
            assertEquals(
                GraphProblem.DUPLICATE_NAME,
                assertFailsWith<GraphException> { editor.rename(other, second) }.problem,
            )
        }
    }

    @Test
    fun `drag previews preserve results and cancel restores the study`() {
        val editor = GraphEditor(GraphFile.read("dag { X [e] Y [o] X -> Y }").inputs)
        val before = editor.inputs
        editor.beginDrag(0)
        editor.dragTo(0.2, 0.3)
        assertEquals(0.2, editor.inputs.graph[0].x)
        assertTrue(before.hasSameResults(editor.inputs))
        assertSame(before.graph.dag, editor.inputs.graph.dag)
        editor.cancel()
        assertSame(before, editor.inputs)
        assertEquals(GraphSelection.None, editor.selection)
        assertFalse(editor.canUndo)
    }

    @Test
    fun `finishing a drag saves one edit and a late release after undo changes nothing`() {
        val editor = GraphEditor()
        val id = editor.addVariable()
        val first = editor.inputs
        editor.beginDrag(id)
        editor.dragTo(0.3, 0.7)
        editor.dragTo(-0.1, 1.2)
        editor.finishDrag()
        val moved = editor.inputs
        assertEquals(0.0, moved.graph[id].x)
        assertEquals(1.0, moved.graph[id].y)
        assertTrue(first.hasSameResults(moved))
        editor.undo()
        assertSame(first, editor.inputs)
        editor.redo()
        assertSame(moved, editor.inputs)

        editor.beginDrag(id)
        editor.dragTo(0.2, 0.1)
        editor.undo()
        editor.undo()
        assertFalse(editor.isDragging)
        editor.dragTo(0.8, 0.4)
        editor.finishDrag()
        assertTrue(
            editor.inputs.graph.variables
                .isEmpty(),
        )
        assertEquals(GraphSelection.None, editor.selection)
        editor.redo()
        assertSame(first, editor.inputs)
        editor.rename(id, "New variable")
        assertTrue(editor.canRedo)
        editor.rename(id, "Changed")
        assertFalse(editor.canRedo)
    }

    @Test
    fun `a rejected edit leaves the selection and both sides of history alone`() {
        val editor = GraphEditor(GraphFile.read("dag { A -> B -> C A -> C }").inputs)
        editor.select(GraphSelection.Arrow(0, 2))
        editor.setEffect(0, 2, -2.0)
        val before = editor.inputs
        editor.setEffect(0, 2, 1.0)
        editor.undo()

        fun refused(
            problem: GraphProblem,
            edit: () -> Unit,
        ) {
            assertEquals(problem, assertFailsWith<GraphException> { edit() }.problem)
            assertSame(before, editor.inputs)
            assertEquals(GraphSelection.Arrow(0, 2), editor.selection)
        }
        refused(GraphProblem.LOOP) { editor.reverse(0, 2) }
        refused(GraphProblem.LOOP) { editor.addArrow(2, 0) }
        refused(GraphProblem.REPEATED_ARROW) { editor.reconnect(0, 2, newTo = 1) }
        refused(GraphProblem.SELF_ARROW) { editor.reconnect(0, 2, newFrom = 2) }
        refused(GraphProblem.UNKNOWN_VARIABLE) { editor.addArrow(0, 100) }
        refused(GraphProblem.UNKNOWN_ARROW) { editor.reverse(2, 0) }
        refused(GraphProblem.DUPLICATE_NAME) { editor.rename(0, " b ") }
        refused(GraphProblem.CONTROL_CHARACTER) { editor.rename(0, "a\nb") }
        refused(GraphProblem.CAUSE_IS_OUTCOME) { editor.setQuestion(1, 1) }
        for (value in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            refused(GraphProblem.NONFINITE_PEOPLE) { editor.setPlan(value, 80.0) }
            refused(GraphProblem.NONFINITE_TARGET) { editor.setPlan(150.0, value) }
        }
        for (effect in listOf(Double.NaN, Double.POSITIVE_INFINITY, -2.01, 2.01)) {
            refused(GraphProblem.EFFECT_OUT_OF_RANGE) { editor.setEffect(0, 2, effect) }
        }
        editor.redo()
        assertEquals(
            1.0,
            editor.inputs.graph
                .arrow(0, 2)
                .effect,
        )
        editor.undo()
        assertSame(before, editor.inputs)
        editor.undo()
        assertEquals(
            0.2,
            editor.inputs.graph
                .arrow(0, 2)
                .effect,
        )
    }

    @Test
    fun `reconnecting either end and reversing preserve the effect and order`() {
        val editor = GraphEditor(GraphFile.read("dag { A B C D }").inputs)
        editor.addArrow(0, 1, -0.75)
        editor.addArrow(0, 3)
        editor.reconnect(0, 1, newFrom = 2)
        editor.reconnect(2, 1, newTo = 3)
        assertEquals(GraphSelection.Arrow(2, 3), editor.selection)
        editor.reverse(2, 3)
        val arrows = listOf(GraphArrow(3, 2, -0.75), GraphArrow(0, 3))
        assertEquals(arrows, editor.inputs.graph.arrows)
        editor.deleteSelection()
        assertEquals(arrows.drop(1), editor.inputs.graph.arrows)
        editor.undo()
        assertEquals(arrows, editor.inputs.graph.arrows)
        assertEquals(GraphSelection.Arrow(3, 2), editor.selection)
    }

    @Test
    fun `deleting a selected variable and undoing restores its arrows and role`() {
        val initial = GraphFile.read("dag { A [e] C [o] B [adjusted] A -> B -> C }").inputs
        val editor = GraphEditor(initial)
        editor.select(GraphSelection.Variable(2))
        editor.deleteSelection()
        assertEquals(GraphSelection.None, editor.selection)
        assertTrue(editor.inputs.adjusted.isEmpty())
        assertTrue(
            editor.inputs.graph.arrows
                .isEmpty(),
        )
        editor.undo()
        assertSame(initial, editor.inputs)
        assertEquals(GraphSelection.Variable(2), editor.selection)
        editor.redo()
        editor.select(GraphSelection.Variable(0))
        editor.deleteSelection()
        assertNull(editor.inputs.cause)
        assertEquals(1, editor.inputs.outcome)
        editor.undo()
        assertEquals(0, editor.inputs.cause)
        assertEquals(GraphSelection.Variable(0), editor.selection)
    }

    @Test
    fun `question changes swap roles and keep only measured adjustments`() {
        val initial = GraphFile.read("dag { T [e] Y [o] A [adjusted] B T -> Y }").inputs
        val editor = GraphEditor(initial)
        editor.setCause(1)
        assertEquals(1, editor.inputs.cause)
        assertEquals(0, editor.inputs.outcome)
        editor.setOutcome(1)
        assertTrue(initial.hasSameResults(editor.inputs))
        editor.setCause(2)
        assertTrue(editor.inputs.adjusted.isEmpty())
        assertFailsWith<GraphException> { editor.setAdjusted(2, true) }
        editor.setAdjusted(0, true)
        editor.setMeasured(0, false)
        assertTrue(editor.inputs.adjusted.isEmpty())
        assertFailsWith<GraphException> { editor.setAdjusted(0, true) }
        editor.setMeasured(2, false)
        assertEquals(listOf("cause"), editor.inputs.problems)
        editor.setOutcome(null)
        editor.setPlan(100_000.5, null)
        assertEquals(listOf("outcome", "cause", "people", "targetPercent"), editor.inputs.problems)
        val reopened = GraphFile.read(GraphFile.write(editor.inputs)).inputs
        assertTrue(reopened.hasSameResults(editor.inputs))
        assertFalse(reopened.hasSameResults(initial))
    }

    @Test
    fun `names positions and stable ids survive edits to a full page`() {
        val editor = GraphEditor()
        repeat(CausalGraph.MAX_VARIABLES) {
            val id = editor.addVariable()
            assertEquals(GraphSelection.Variable(id), editor.selection)
            assertEquals(if (it == 0) "New variable" else "New variable ${it + 1}", editor.inputs.graph[id].name)
        }
        val full = editor.inputs
        assertFalse(full.graph.hasSpace)
        assertEquals(
            15,
            full.graph.variables
                .map { it.x to it.y }
                .distinct()
                .size,
        )
        assertFailsWith<GraphException> { editor.addVariable() }
        assertSame(full, editor.inputs)
        editor.select(GraphSelection.Variable(3))
        editor.deleteSelection()
        val new = editor.addVariable()
        assertEquals(15, new)
        editor.rename(new, "  Score  ")
        assertEquals("Score", editor.inputs.graph[new].name)
        editor.addArrow(10, new)
        editor.setQuestion(10, new)
        editor.setAdjusted(8, true)
        editor.arrange()
        val arranged = editor.inputs
        assertTrue(arranged.graph[10].y < arranged.graph[new].y)
        val saved = GraphFile.write(arranged)
        assertEquals(saved, GraphFile.write(GraphFile.read(saved).inputs))
    }

    @Test
    fun `a move keeps the analysis but changes to any study input invalidate it`() {
        val start = GraphFile.read("dag { A [e] B [o] A -> B C }").inputs
        val editor = GraphEditor(start)
        editor.move(0, Double.NaN, 0.7)
        assertEquals(0.5, editor.inputs.graph[0].x)
        assertTrue(start.hasSameResults(editor.inputs))
        for (edit in listOf<() -> Unit>(
            { editor.rename(2, "Grade") },
            { editor.setAdjusted(2, true) },
            { editor.setMeasured(2, false) },
            { editor.setCause(null) },
            { editor.setEffect(0, 1, -0.5) },
            { editor.setPlan(151.0, 80.0) },
            { editor.setPlan(150.0, 81.0) },
        )) {
            edit()
            assertFalse(start.hasSameResults(editor.inputs))
            editor.undo()
            assertTrue(start.hasSameResults(editor.inputs))
        }
    }
}
