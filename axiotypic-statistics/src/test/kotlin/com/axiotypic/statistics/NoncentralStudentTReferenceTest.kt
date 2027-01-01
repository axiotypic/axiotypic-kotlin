package com.axiotypic.statistics

import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The same cases and error limits as NoncentralStudentTReferenceTests in axiotypic-dotnet. */
class NoncentralStudentTReferenceTest {
    private val reference = readReference("noncentral_t.json")

    @TestFactory
    fun distributions() =
        reference.objects("distributions").map { entry ->
            dynamicTest(entry.name) {
                val distribution = entry.distribution()
                var inverses = 0
                for (point in entry.objects("points")) {
                    val x = point.number("argument")
                    val density = point.number("density")
                    val lower = point.number("lower")
                    val upper = point.number("upper")
                    val smaller = min(lower, upper)

                    // Rounding the exponent costs more for a small probability. Rounding x or the shift
                    // moves the probability by roughly the rounding error times the density.
                    val size = max(abs(x), abs(distribution.noncentrality))
                    val limit = 64 + 4 * abs(ln(smaller)) + 2 * size * density / smaller
                    assertTrue(limit < if (abs(distribution.noncentrality) < 1e4) 1e6 else 1e10)
                    close("lower at $x", lower, distribution.cumulativeProbability(x), limit)
                    close("upper at $x", upper, distribution.upperProbability(x), limit)
                    close("log density at $x", point.number("logDensity"), distribution.logDensity(x), limit, 1.0)
                    if (density > 1e-307) close("density at $x", density, distribution.density(x), limit)

                    // Where the tail is nearly flat, many arguments give the same rounded probability.
                    val change = abs(x) * density / smaller
                    if (change >= 1e-3) {
                        val actual =
                            if (lower < upper) {
                                distribution.quantile(lower)
                            } else {
                                distribution.upperQuantile(upper)
                            }
                        close("quantile at $smaller", x, actual, 16 + limit / change)
                        inverses++
                    }
                }
                assertTrue(inverses >= 5)
            }
        }

    @Test
    fun `log density still works where density underflows`() {
        val far = reference.objects("far")
        assertTrue(far.size >= 10)
        for (entry in far) {
            val x = entry.number("argument")
            val expected = entry.number("logDensity")
            assertTrue(expected < -700)
            close("log density at $x", expected, entry.distribution().logDensity(x), 32.0)
        }
    }

    private fun JsonObject.distribution() = NoncentralStudentT(number("degreesOfFreedom"), number("noncentrality"))

    private fun close(
        what: String,
        expected: Double,
        actual: Double,
        steps: Double,
        scale: Double = 0.0,
    ) {
        val tolerance = steps * (abs(expected) + scale) / (1L shl 53)
        assertEquals(expected, actual, tolerance, what)
    }
}
