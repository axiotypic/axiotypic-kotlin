package com.axiotypic.statistics

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlannedTTestReferenceTest {
    private val reference = readReference("study-designer-plans.json")
    private val comparison = reference.getValue("comparison").jsonObject
    private val limits = reference.getValue("limits").jsonObject

    @TestFactory
    fun plans() =
        reference.objects("cases").map { entry ->
            dynamicTest(entry.name) {
                val inputs = entry.getValue("inputs").jsonObject
                val expected = entry.getValue("expected").jsonObject
                val design =
                    when (inputs.getValue("design").jsonPrimitive.content) {
                        "oneGroup" -> TTestDesign.ONE_SAMPLE
                        "paired" -> TTestDesign.PAIRED
                        "twoGroups" -> TTestDesign.TWO_SAMPLE
                        else -> error("Unknown design")
                    }
                val alternative =
                    when (inputs.getValue("claim").jsonPrimitive.content) {
                        "gainOnly" -> AlternativeHypothesis.GREATER
                        "gainOrLoss" -> AlternativeHypothesis.TWO_SIDED
                        else -> error("Unknown claim")
                    }
                val sd = inputs.number("standardDeviation")
                val level = inputs.number("level")
                val size = inputs.getValue("size").jsonPrimitive.int
                val gain = inputs.number("gain")
                val target = inputs.number("targetPercent") / 100
                val effects = inputs.optional("gainStandardDeviation")?.let { NormalEffects(gain, it) }
                val test = PlannedTTest(design, sd, alternative, level)
                val result = test.result(size, gain)
                expected.compare("standardError", result.standardError)
                assertEquals(expected.number("degreesOfFreedom"), result.degreesOfFreedom)
                expected.compare("criticalEstimate", result.criticalEstimate)
                expected.compare("power", result.power)
                assertEquals(result.power, test.power(size, gain))
                expected.compare("wrongSignRate", result.wrongSignRate)
                expected.compare("exaggeration", result.exaggeration)
                expected.compare("smallestGain", test.findEffect(size, target))
                val noisier = PlannedTTest(design, 1.2 * sd, alternative, level)
                expected.compare("powerWithLargerSpread", noisier.power(size, gain))
                // The original shared plans count every positive gain. #2602 adds two optional goals.
                val minimum = inputs["gainThatMatters"]?.takeUnless { it == JsonNull }?.jsonPrimitive?.double ?: 0.0
                expected.compare("probabilityOfSuccess", effects?.let { test.assurance(size, it, minimum) })
                val share = if ("shareTooSmall" in expected) "shareTooSmall" else "shareBelowZero"
                expected.compare(share, effects?.probabilityBelow(minimum) ?: 0.0)
                if ("narrowWidth" in inputs) {
                    val width = inputs.optional("narrowWidth")
                    expected.compare("probabilityOfNarrowInterval", width?.let { test.probabilityOfWidth(size, it) })
                    val precision = expected.getValue("sizeForNarrowInterval")
                    if (width == null) {
                        assertEquals(JsonNull, precision)
                    } else {
                        checkSize(precision.jsonObject, test.findSizeForWidth(target, width), target) {
                            test.probabilityOfWidth(it, width)
                        }
                    }
                }
                checkSize(expected.getValue("sizeForPower").jsonObject, test.findSize(target, gain), target) {
                    test.power(it, gain)
                }
                val success = expected.getValue("sizeForSuccess")
                if (effects == null) {
                    assertEquals(JsonNull, success)
                } else {
                    checkSize(
                        success.jsonObject,
                        test.findSize(target, effects, minimum),
                        target,
                    ) { test.assurance(it, effects, minimum) }
                }
            }
        }

    private fun checkSize(
        expected: JsonObject,
        plan: PlannedSize,
        target: Double,
        probability: (Int) -> Double,
    ) {
        val status =
            when (expected.getValue("status").jsonPrimitive.content) {
                "found" -> PlannedSizeStatus.FOUND
                "outOfReach" -> PlannedSizeStatus.OUT_OF_REACH
                "largestSizeTooSmall" -> PlannedSizeStatus.LARGEST_SIZE_TOO_SMALL
                else -> error("Unknown status")
            }
        assertEquals(status, plan.status)
        val size = plan.size
        assertEquals(expected.optional("size"), size?.toDouble())
        val largest = limits.getValue("largestSize").jsonPrimitive.int
        assertEquals(largest, plan.largestSize)
        expected.compare("probability", plan.probability, "sizeFor*.")
        expected.compare("ceiling", plan.ceiling, "sizeFor*.")
        assertEquals(probability(size ?: largest), plan.probability)
        assertEquals(size != null, plan.probability >= target)
        val smaller = if (size != null && size > limits.number("smallestSize")) probability(size - 1) else null
        expected.compare("probabilityOneSmaller", smaller, "sizeFor*.")
        if (smaller != null) assertTrue(smaller < target)
    }

    private fun JsonObject.optional(field: String) =
        getValue(field).takeUnless { it == JsonNull }?.jsonPrimitive?.double

    private fun JsonObject.compare(
        field: String,
        actual: Double?,
        prefix: String = "",
    ) {
        val expected = optional(field)
        if (expected == null) {
            assertNull(actual, field)
            return
        }
        val rule = comparison.getValue(prefix + field).jsonObject
        val tolerance = if ("absolute" in rule) rule.number("absolute") else abs(expected) * rule.number("relative")
        assertEquals(expected, assertNotNull(actual, field), tolerance, field)
    }
}
