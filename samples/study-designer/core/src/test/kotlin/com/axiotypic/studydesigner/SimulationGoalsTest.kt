package com.axiotypic.studydesigner

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class SimulationGoalsTest {
    private val reference =
        Json
            .parseToJsonElement(
                File("../../../test-data/axiotypic-dotnet/study-designer-simulation.json").readText(),
            ).jsonObject
            .getValue("outcomes")
            .jsonObject

    private fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.double

    private fun JsonObject.count(key: String) = getValue(key).jsonPrimitive.int

    private fun JsonObject.outcome(fault: Throwable): StudyOutcome {
        val fit =
            when (getValue("status").jsonPrimitive.content) {
                "answered" -> StudyFit.Answer(number("probabilityOfGain"), number("intervalWidth"))
                "unsoundFit" -> StudyFit.Unsound
                "programError" -> StudyFit.ProgramError(fault)
                else -> error("Unknown study status.")
            }
        return StudyOutcome(number("trueGain"), fit)
    }

    @TestFactory
    fun sharedOutcomes() =
        reference.getValue("cases").jsonArray.map { entry ->
            val case = entry.jsonObject
            dynamicTest(case.getValue("name").jsonPrimitive.content) {
                val fault = IllegalStateException("Test fault")
                val outcomes = case.getValue("outcomes").jsonArray.map { it.jsonObject.outcome(fault) }

                fun count() = countGoals(outcomes, case.number("claimAbove"), case.number("narrowWidth"))

                val expected = case.getValue("expected")
                if (expected == JsonNull) {
                    val error = assertFailsWith<IllegalStateException> { count() }
                    assertSame(fault, error.cause)
                    return@dynamicTest
                }

                val shares = count()
                assertEquals(expected.jsonObject.count("withoutAnswer"), shares.withoutAnswer)
                val goals = expected.jsonObject.getValue("goals").jsonObject

                fun check(
                    name: String,
                    share: SimulatedShare,
                ) {
                    val goal = goals.getValue(name).jsonObject
                    val tolerance = reference.number("absoluteTolerance")
                    assertEquals(outcomes.size, share.studies, name)
                    assertEquals(goal.count("lowestCount"), share.lowestCount, name)
                    assertEquals(goal.count("highestCount"), share.highestCount, name)
                    assertEquals(goal.number("lowestRate"), share.lowestRate, name)
                    assertEquals(goal.number("highestRate"), share.highestRate, name)
                    assertEquals(goal.number("wilsonLower"), share.wilsonLower, tolerance, name)
                    assertEquals(goal.number("wilsonUpper"), share.wilsonUpper, tolerance, name)
                }

                check("claims", shares.claims)
                check("narrow", shares.narrow)
                check("narrowClaims", shares.narrowClaims)
                check("success", shares.success)
            }
        }

    @Test
    fun `a missing fit in one analysis leaves the other analysis intact`() {
        val gains = listOf(0.0, 5.0)
        val answered = gains.map { StudyOutcome(it, StudyFit.Answer(0.99, 7.0)) }
        val incomplete = listOf(answered.first(), StudyOutcome(gains.last(), StudyFit.Unsound))
        val partial = countGoals(incomplete, 0.975, 7.0)
        val complete = countGoals(answered, 0.975, 7.0)
        assertEquals(1, partial.withoutAnswer)
        assertEquals(0.0, partial.success.lowestRate)
        assertEquals(0.5, partial.success.highestRate)
        assertEquals(0, complete.withoutAnswer)
        assertEquals(0.5, complete.success.lowestRate)
        assertEquals(0.5, complete.success.highestRate)
        val summary = SimulationSummary(1, 2)
        assertEquals(summary.lower, complete.success.wilsonLower)
        assertEquals(summary.upper, complete.success.wilsonUpper)
    }

    @Test
    fun `bad inputs cannot turn into missing answers`() {
        val studies = listOf(StudyOutcome(0.0, StudyFit.Unsound))
        assertFailsWith<IllegalArgumentException> { countGoals(emptyList(), 0.975, 7.0) }
        assertFailsWith<IllegalArgumentException> { countGoals(studies, 0.4, 7.0) }
        assertFailsWith<IllegalArgumentException> { countGoals(studies, 0.975, 0.0) }
        assertFailsWith<IllegalArgumentException> { StudyOutcome(Double.NaN, StudyFit.Unsound) }
        assertFailsWith<IllegalArgumentException> { StudyFit.Answer(1.1, 1.0) }
        assertFailsWith<IllegalArgumentException> { StudyFit.Answer(Double.NaN, 1.0) }
        assertFailsWith<IllegalArgumentException> { StudyFit.Answer(0.8, -1.0) }
        assertFailsWith<IllegalArgumentException> { StudyFit.Answer(0.8, Double.POSITIVE_INFINITY) }
    }
}
