package com.axiotypic.studydesigner.causal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GraphDrawingTest {
    private fun chain(n: Int) =
        CausalGraph(
            List(n) { GraphVariable(it, "V$it") },
            List(n - 1) { GraphArrow(it, it + 1) },
        ).arrange()

    private fun checkLabels(drawing: GraphDrawing) {
        for (a in drawing.arrows) {
            val label = a.label
            assertTrue(label.x in label.halfWidth..(drawing.width - label.halfWidth))
            assertTrue(label.y in label.halfHeight..(drawing.height - label.halfHeight))
            assertTrue(drawing.boxes.values.none { label.overlap(it) > 0 })
            assertEquals(a.selection, drawing.pick(label.x, label.y))
        }
    }

    @Test
    fun `long chains keep their arrows through deletion save and undo`() {
        for (n in 6..15) {
            val study = CausalInputs(chain(n))
            val before = GraphDrawing(study.graph, 288f)
            assertEquals(n, study.graph.lines)
            assertEquals(n - 1, before.arrows.size)
            checkLabels(before)
            for (part in listOf(GraphSelection.Variable(n / 2), GraphSelection.Arrow(n / 2, n / 2 + 1))) {
                val editor = GraphEditor(study)
                editor.select(part)
                editor.deleteSelection()
                val saved = GraphFile.write(editor.inputs)
                val opened = GraphFile.read(saved).inputs
                val after = GraphDrawing(opened.graph, 288f)
                assertEquals(before.height, after.height)
                val removed = if (part is GraphSelection.Variable) 2 else 1
                assertEquals(n - 1 - removed, after.arrows.size)
                checkLabels(after)
                assertEquals(saved, GraphFile.write(opened))
                editor.arrange()
                assertTrue(editor.inputs.graph.lines < n)
                assertFalse("\"lines\"" in GraphFile.write(editor.inputs))
                editor.undo()
                assertEquals(saved, GraphFile.write(editor.inputs))
                editor.undo()
                assertEquals(n, editor.inputs.graph.variables.size)
                editor.redo()
                assertEquals(saved, GraphFile.write(editor.inputs))
            }
        }
    }

    @Test
    fun `removing an unrelated eighth variable keeps close boxes apart`() {
        val variables =
            List(8) { id ->
                val x = if (id < 2) 0.0 else 1.0
                GraphVariable(id, "V$id", x = x, y = if (id == 1) 0.2 else 0.0)
            }
        val editor = GraphEditor(CausalInputs(CausalGraph(variables, listOf(GraphArrow(0, 1)))))
        val before = GraphDrawing(editor.inputs.graph, 288f)
        assertEquals(6, editor.inputs.graph.lines)
        editor.select(GraphSelection.Variable(7))
        editor.deleteSelection()
        assertEquals(before.arrows.single(), GraphDrawing(editor.inputs.graph, 288f).arrows.single())
        assertTrue("\"lines\": 6" in GraphFile.write(editor.inputs))
        editor.setEffect(0, 1, 0.3)
        editor.rename(1, "New name")
        editor.move(0, 0.0, 0.01)
        assertEquals(6, editor.inputs.graph.lines)
        editor.arrange()
        assertEquals(5, editor.inputs.graph.lines)
    }

    @Test
    fun `remedies use the current drawing height even when the analysis is reused`() {
        val editor = GraphEditor(tutoringStudy())
        editor.setMeasured(0, false)
        val original = editor.inputs
        val graph = original.graph
        val taller = original.withGraph(CausalGraph(graph.variables, graph.arrows, 12))
        val analyst = CausalAnalyst()
        for (study in listOf(taller, original, taller)) {
            val remedies = analyst.analyze(study).remedies
            assertEquals(2, remedies.size)
            for (remedy in remedies) assertEquals(study.graph.lines, remedy.inputs.graph.lines)
        }
    }

    @Test
    fun `a change in height alone belongs in history and does not affect analysis`() {
        val single = CausalGraph(listOf(GraphVariable(0, "A")), lines = 15)
        val editor = GraphEditor(CausalInputs(single))
        val original = editor.inputs
        editor.arrange()
        assertTrue(original.hasSameResults(editor.inputs))
        assertEquals(5, editor.inputs.graph.lines)
        editor.undo()
        assertEquals(15, editor.inputs.graph.lines)
        val pair = GraphEditor(CausalInputs(chain(2)))
        pair.select(GraphSelection.Arrow(0, 1))
        pair.deleteSelection()
        assertFalse("\"lines\"" in GraphFile.write(pair.inputs))
    }

    private fun closeBoxes(
        y: Double,
        thirdX: Double,
        thirdY: Double,
        gap: Double,
        reverse: Boolean,
    ): GraphDrawing {
        // The minimum horizontal separation in the .NET drawing is 144 / 312 of the usable width.
        val variables =
            listOf(
                GraphVariable(0, "A", x = 0.0, y = y),
                GraphVariable(1, "B", x = gap * 144 / 312, y = y),
                GraphVariable(2, "C", x = thirdX, y = thirdY),
            )
        val edge = if (reverse) GraphArrow(1, 0, 0.3) else GraphArrow(0, 1, 0.3)
        return GraphDrawing(CausalGraph(variables, listOf(edge)), 288f)
    }

    @Test
    fun `the nearer end of a short arrow wins and the effect clears a third box`() {
        for (y in listOf(0.0, 1.0)) {
            for (distance in listOf(0.2, 0.23)) {
                for (reverse in listOf(false, true)) {
                    val drawing = closeBoxes(y, 0.45, kotlin.math.abs(y - distance), 1.0, reverse)
                    val a = drawing.arrows.single()
                    assertTrue(a.length < 12 && a.headLength < a.length)
                    assertEquals(a.edge.from, a.endAt(a.startX, a.startY))
                    assertEquals(a.edge.to, a.endAt(a.tipX, a.tipY))
                    assertEquals(a.edge.to, a.endAt((a.startX + a.tipX) / 2, a.tipY))
                    assertEquals("0.30", a.text)
                    checkLabels(drawing)
                }
            }
        }
    }

    @Test
    fun `the effect stays selectable as a third box moves past the gap`() {
        for (gap in listOf(1.0, 1.05, 1.15)) {
            for (y in listOf(0.0, 1.0)) {
                for (row in 9..20) {
                    for (column in 0..20) {
                        val drawing = closeBoxes(y, column / 20.0, kotlin.math.abs(y - row / 50.0), gap, false)
                        val a = drawing.arrows.single()
                        assertEquals(a.selection, drawing.pick(a.label.x, a.label.y), "gap $gap at $y, $row, $column")
                    }
                }
            }
        }
    }
}
