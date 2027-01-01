package com.axiotypic.statistics

import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.nextDown
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlannedTTestTest {
    private val gains = PlannedTTest(TTestDesign.TWO_SAMPLE, 10.0, AlternativeHypothesis.GREATER, 0.025)
    private val losses = PlannedTTest(TTestDesign.TWO_SAMPLE, 10.0, AlternativeHypothesis.LESS, 0.025)
    private val either = PlannedTTest(TTestDesign.TWO_SAMPLE, 10.0)
    private val effects = NormalEffects(5.0, 3.0)

    @Test
    fun `power counts both tails but assurance requires a real gain`() {
        val gain = gains.power(20, 2.0)
        val loss = losses.power(20, 2.0)
        assertTrue(loss > 0)
        val result = either.result(20, 2.0)
        assertEquals(gain + loss, result.power)
        assertEquals(loss / result.power, result.wrongSignRate)
        assertEquals(result.exaggeration, either.result(20, -2.0).exaggeration)
        assertEquals(gains.assurance(64, effects), either.assurance(64, effects))
    }

    @Test
    fun `reversing direction reflects the cutoff and the detectable difference`() {
        val effect = gains.findEffect(64, 0.8)
        assertEquals(-effect, losses.findEffect(64, 0.8))
        assertEquals(0.8, losses.power(64, -effect), 1e-12)
        assertEquals(-gains.result(64, 5.0).criticalEstimate, losses.result(64, -5.0).criticalEstimate)
        val reflected = NormalEffects(-5.0, 3.0)
        assertEquals(gains.assurance(64, effects), losses.assurance(64, reflected))
        assertEquals(148, losses.findSize(0.8, reflected).size)
        assertEquals(64, losses.findSize(0.8, -5.0).size)
        assertEquals(0.0009528177359733214, losses.assurance(20, NormalEffects(9.0, 4.0)), 1e-13)
    }

    @Test
    fun `the cutoff can be represented even when the standard error rounds to zero`() {
        val test = PlannedTTest(TTestDesign.ONE_SAMPLE, Double.MIN_VALUE)
        val result = test.result(4, 0.0)
        assertEquals(0.0, result.standardError)
        // The two-sided critical value for three degrees of freedom is about 3.182.
        assertEquals(2 * Double.MIN_VALUE, result.criticalEstimate)
        val decrease = PlannedTTest(TTestDesign.ONE_SAMPLE, Double.MIN_VALUE, AlternativeHypothesis.LESS, 0.025)
        assertEquals(-2 * Double.MIN_VALUE, decrease.result(4, 0.0).criticalEstimate)
    }

    @Test
    fun `a one-sided cutoff stays positive up to the largest allowed level`() {
        val level = 0.5.nextDown()
        val test = PlannedTTest(TTestDesign.ONE_SAMPLE, sqrt(2.0), AlternativeHypothesis.GREATER, level)
        val result = test.result(2, -1.0)
        // With one degree of freedom the t distribution is Cauchy. The standard error here is one.
        val expected = tan(PI * (0.5 - level))
        assertEquals(expected, result.criticalEstimate, 1e-12 * expected)
        assertTrue(result.exaggeration.isFinite())
    }

    @Test
    fun `a null effect has no sign or exaggeration`() {
        val result = either.result(30, 0.0)
        assertEquals(0.05, result.power, 1e-13)
        assertTrue(result.wrongSignRate.isNaN())
        assertTrue(result.exaggeration.isNaN())
        for (plan in listOf(either.findSize(0.8, 0.0), gains.findSize(0.8, -1.0))) {
            assertEquals(PlannedSizeStatus.OUT_OF_REACH, plan.status)
            assertNull(plan.size)
        }
    }

    @Test
    fun `wrong direction estimates still have a mean when power rounds to zero`() {
        val plan = PlannedTTest(TTestDesign.ONE_SAMPLE, sqrt(21.0), AlternativeHypothesis.GREATER, 0.025)
        val result = plan.result(21, -40.0)
        assertEquals(0.0, result.power)
        assertEquals(1.0, result.wrongSignRate)
        assertEquals(0.01230884155118814, result.exaggeration, 1e-14)
    }

    @Test
    fun `the search includes the limit but excludes the assurance ceiling`() {
        assertEquals(64, gains.findSize(0.8, 5.0, 64).size)
        assertEquals(PlannedSizeStatus.LARGEST_SIZE_TOO_SMALL, gains.findSize(0.8, 5.0, 63).status)
        val plan = gains.findSize(0.8, effects, 147)
        assertEquals(PlannedSizeStatus.LARGEST_SIZE_TOO_SMALL, plan.status)
        assertEquals(PlannedSizeStatus.OUT_OF_REACH, gains.findSize(plan.ceiling, effects, 147).status)
        assertEquals(148, gains.findSize(0.8, effects, 148).size)
    }

    @Test
    fun `doubling the size can reach the largest integer without overflow`() {
        val plan = gains.findSize(0.8, 1e-8, Int.MAX_VALUE)
        assertEquals(PlannedSizeStatus.LARGEST_SIZE_TOO_SMALL, plan.status)
        assertEquals(gains.power(Int.MAX_VALUE, 1e-8), plan.probability)
    }

    @Test
    fun `a narrow rise in power still changes the first size that works`() {
        // Independent integrals from PlannedTTestTests in .NET.
        val test = PlannedTTest(TTestDesign.ONE_SAMPLE, 1.0, AlternativeHypothesis.GREATER)
        val plausible = NormalEffects(1.285, 1.0)
        assertEquals(0.89999999978965211, test.assurance(233_673, plausible), 1e-12)
        assertEquals(233_674, test.findSize(0.9, plausible).size)
    }

    @Test
    fun `detectable effects give the requested power even for small samples and levels`() {
        for (direction in AlternativeHypothesis.entries) {
            val test = PlannedTTest(TTestDesign.TWO_SAMPLE, 10.0, direction, 1e-12)
            val effect = test.findEffect(2, 0.99)
            assertTrue(abs(effect) > 1e6)
            assertEquals(0.99, test.power(2, effect), 1e-11)
        }
    }

    @Test
    fun `units do not affect power or the size search`() {
        for (unit in listOf(Double.MIN_VALUE, 1e-310, 1e300)) {
            val test = PlannedTTest(TTestDesign.ONE_SAMPLE, unit)
            assertEquals(10, test.findSize(0.8, unit).size)
            assertEquals(1.0, test.power(9, Double.MAX_VALUE))
        }
    }

    @Test
    fun `assurance is independent of the unit used for all three scales`() {
        fun calculate(unit: Double): Double {
            val test = PlannedTTest(TTestDesign.ONE_SAMPLE, unit, AlternativeHypothesis.GREATER)
            return test.assurance(2, NormalEffects(unit, unit))
        }

        val expected = calculate(1.0)
        assertEquals(expected, calculate(Double.MAX_VALUE), 1e-12)
        assertEquals(expected, calculate(Double.MIN_VALUE), 1e-12)
    }

    @Test
    fun `a narrow spread approaches fixed power and a wide spread approaches the ceiling`() {
        assertEquals(gains.power(64, 5.0), gains.assurance(64, NormalEffects(5.0, 1e-10)), 1e-12)
        assertEquals(0.5, gains.assurance(64, NormalEffects(0.0, 1e12)), 1e-10)
        assertEquals(0.0, gains.assurance(64, NormalEffects(-1e6, 1.0)))
    }

    @Test
    fun `invalid study assumptions and questions fail`() {
        for (sd in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertFailsWith<IllegalArgumentException> { NormalEffects(1.0, sd) }
            assertFailsWith<IllegalArgumentException> { PlannedTTest(TTestDesign.ONE_SAMPLE, sd) }
        }
        for (level in listOf(1e-13, 0.5, Double.NaN)) {
            assertFailsWith<IllegalArgumentException> { PlannedTTest(TTestDesign.PAIRED, 1.0, level = level) }
        }
        assertFailsWith<IllegalArgumentException> { NormalEffects(Double.NaN, 2.0) }
        assertFailsWith<IllegalArgumentException> { gains.power(1, 5.0) }
        assertFailsWith<IllegalArgumentException> { gains.result(2, Double.POSITIVE_INFINITY) }
        assertFailsWith<IllegalArgumentException> { gains.assurance(1, effects) }
        assertFailsWith<IllegalArgumentException> { gains.findEffect(2, 0.025) }
        assertFailsWith<IllegalArgumentException> { gains.findSize(0.025, 5.0) }
        assertFailsWith<IllegalArgumentException> { gains.findSize(1.0, effects) }
        assertFailsWith<IllegalArgumentException> { gains.findSize(0.8, effects, 1) }
    }
}
