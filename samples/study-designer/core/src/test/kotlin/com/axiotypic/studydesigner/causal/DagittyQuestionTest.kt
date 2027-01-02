package com.axiotypic.studydesigner.causal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Study Designer import and question cases from axiotypic-dotnet #2560. */
class DagittyQuestionTest {
    @Test
    fun `several alternatives leave the question open even after saving`() {
        val (study, note) =
            GraphFile.read(
                """dag { T [exposure,pos="0,0"] Y [outcome,pos="0,1"] Z [outcome,pos="1,1"] T -> Y T -> Z }""",
            )
        assertEquals(listOf("outcome"), study.problems)
        assertEquals("T", study.graph[study.cause!!].name)
        assertTrue("outcomes Y and Z" in note!!)
        assertTrue("joint effect" !in note)
        assertTrue(study.hasSameResults(GraphFile.read(GraphFile.write(study)).inputs))

        val both = GraphFile.read("dag { X [exposure] W [exposure] Y [outcome] Z [outcome] X -> Y W -> Z }")
        assertEquals(listOf("cause", "outcome"), both.inputs.problems)
        assertTrue("causes X and W" in both.note!!)
        assertTrue("It does not give their joint effect. The file has the outcomes Y and Z." in both.note)
    }

    @Test
    fun `only a unique role can resolve a shared variable`() {
        val (study, note) =
            GraphFile.read("""dag { X [exposure,outcome,pos="0,1"] W [exposure,pos="0,0"] W -> X }""")
        assertEquals(1, study.cause)
        assertEquals(0, study.outcome)
        assertTrue(note!!.endsWith("The page takes it as the outcome."))

        val other = GraphFile.read("dag { X [exposure,outcome] Y [outcome] X -> Y }")
        assertEquals(0, other.inputs.cause)
        assertEquals(1, other.inputs.outcome)
        assertTrue(other.note!!.endsWith("The page takes it as the cause."))

        val several = GraphFile.read("dag { X [exposure,outcome] W [exposure] V [exposure] W -> X V -> X }")
        assertEquals(listOf("cause"), several.inputs.problems)
        assertTrue("The page takes it as the outcome. The file has the causes W and V." in several.note!!)

        val shared = GraphFile.read("dag { X [exposure,outcome] W [exposure,outcome] X -> W }")
        assertEquals(listOf("cause", "outcome"), shared.inputs.problems)
    }

    @Test
    fun `choosing a cause removes only that variable from the adjustment set`() {
        val study = GraphFile.read("dag { X [exposure] W [exposure,adjusted] Y [outcome] W -> X -> Y W -> Y }").inputs
        val editor = GraphEditor(study)
        assertEquals(listOf("cause"), study.problems)
        editor.setCause(0)
        assertEquals(listOf(1), editor.inputs.adjusted)
        assertTrue(editor.inputs.problems.isEmpty())
        editor.undo()
        editor.setCause(1)
        assertTrue(editor.inputs.adjusted.isEmpty())
        assertTrue(editor.inputs.problems.isEmpty())
    }

    @Test
    fun `the missing role excludes the other selection but a complete question can be reversed`() {
        val study = GraphFile.read("dag { X [e] Y [o] U [latent] X -> Y }").inputs
        val measured = study.graph.variables.filter { it.isMeasured }
        val noCause = CausalInputs(study.graph, outcome = 1)
        val noOutcome = CausalInputs(study.graph, cause = 0)
        assertEquals(listOf(study.graph[0]), noCause.causeChoices)
        assertEquals(measured, noCause.outcomeChoices)
        assertEquals(listOf(study.graph[1]), noOutcome.outcomeChoices)
        assertEquals(measured, noOutcome.causeChoices)
        assertEquals(measured, study.causeChoices)
        assertEquals(measured, study.outcomeChoices)

        val editor = GraphEditor(study)
        editor.setMeasured(0, false)
        assertTrue(editor.inputs.graph[0] in editor.inputs.causeChoices)
        assertTrue(editor.inputs.graph[0] !in editor.inputs.outcomeChoices)
    }
}
