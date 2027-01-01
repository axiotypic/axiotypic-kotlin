package com.axiotypic.statistics

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StudyDrawsReferenceTest {
    private val seeds = readReference("study-designer-simulation.json").getValue("seeds").jsonObject
    private val tolerance = seeds.number("absoluteTolerance")

    @TestFactory
    fun observations() =
        seeds.objects("cases").map { case ->
            val seed = case.unsigned("seed")
            val size = case.getValue("size").jsonPrimitive.int
            val index = case.getValue("replicate").jsonPrimitive.int
            val design = case.getValue("design").jsonPrimitive.content
            dynamicTest("$design seed $seed size $size replicate $index") {
                val gain = case.number("gain")
                val spread = case.number("standardDeviation")
                val uncertainty =
                    case
                        .getValue(
                            "gainStandardDeviation",
                        ).takeUnless { it == JsonNull }
                        ?.jsonPrimitive
                        ?.double
                val study =
                    when (design) {
                        "oneGroup" -> StudyDraws.oneGroup(seed, size, index, gain, spread, uncertainty)
                        "twoGroups" -> StudyDraws.twoGroups(seed, size, index, gain, spread, uncertainty)
                        else -> error("Unknown study design.")
                    }
                assertEquals(case.unsigned("analysisSeed"), study.analysisSeed)
                assertEquals(case.number("trueGain"), study.trueGain, tolerance)

                fun checkGroup(
                    key: String,
                    scores: DoubleArray,
                ) {
                    assertEquals(size, scores.size)
                    val expected = case.numbers(key)
                    assertEquals(3, expected.size)
                    expected.forEachIndexed { i, value -> assertEquals(value, scores[i], tolerance, "$key index $i") }
                }
                checkGroup("firstChanged", study.changed)
                if (case.getValue("firstUsual") == JsonNull) {
                    assertNull(study.usual)
                } else {
                    checkGroup("firstUsual", assertNotNull(study.usual))
                }
            }
        }

    private fun JsonObject.unsigned(key: String): ULong {
        val field = getValue(key).jsonPrimitive
        assertTrue(field.isString, "The file must store seeds as decimal strings.")
        return field.content.toULong()
    }
}
