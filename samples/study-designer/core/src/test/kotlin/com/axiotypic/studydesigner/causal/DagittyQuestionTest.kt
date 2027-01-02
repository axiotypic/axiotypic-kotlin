package com.axiotypic.studydesigner.causal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Study Designer import and question cases from axiotypic-dotnet #2560. */
class DagittyQuestionTest {
    @Test
    fun `unmeasured causes do not direct the user to a different question`() {
        val (study, note) =
            GraphFile.read("dag { X [exposure,latent] W [exposure,latent] Y [outcome] Z -> Y X -> Y W -> Y }")
        assertEquals(listOf("cause"), study.problems)
        assertEquals(listOf("Z"), study.causeChoices.map { it.name })
        assertTrue("causes X and W. You cannot choose any of them because they are unmeasured." in note!!)
        assertTrue("Choose" !in note)
    }

    @Test
    fun `unmeasured outcomes are explained even when no other variable is available`() {
        val (study, note) = GraphFile.read("dag { T [e] X [outcome,latent] W [outcome,latent] T -> X T -> W }")
        assertEquals(listOf("outcome"), study.problems)
        assertTrue(study.outcomeChoices.isEmpty())
        assertTrue("outcomes X and W. You cannot choose any of them because they are unmeasured." in note!!)
        assertTrue("Choose" !in note)
    }

    @Test
    fun `the prompt offers only measured choices from the file and leaves the decision open`() {
        val (study, note) =
            GraphFile.read("dag { X [exposure,latent] W [e] Y [o] V [o] H [outcome,latent] Z -> Y W -> V }")
        assertEquals(listOf("cause", "outcome"), study.problems)
        assertTrue("X is unmeasured. Only W is available from this list." in note!!)
        assertTrue("H is unmeasured. Choose Y or V as the outcome." in note)
        assertTrue("Choose one of them" !in note)
        assertTrue("Z" !in note)
    }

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
        assertTrue("The page does not estimate their joint effect. The file has the outcomes Y and Z." in both.note)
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
