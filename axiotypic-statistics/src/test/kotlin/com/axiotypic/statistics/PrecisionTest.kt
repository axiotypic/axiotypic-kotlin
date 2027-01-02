package com.axiotypic.statistics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PrecisionTest {
    @Test
    fun `a dip at four must not hide the first qualifying size at three`() {
        // axiotypic-dotnet #2602, review of the width search.
        val test = PlannedTTest(TTestDesign.ONE_SAMPLE, 10.0, level = 0.0001)
        val target = 0.0001061
        assertTrue(test.probabilityOfWidth(2, 11.9) < target)
        assertTrue(test.probabilityOfWidth(3, 11.9) >= target)
        assertTrue(test.probabilityOfWidth(4, 11.9) < target)
        assertEquals(3, test.findSizeForWidth(target, 11.9).size)
        assertEquals(3, test.findSizeForWidth(target, 11.9, 4).size)
    }

    @Test
    fun `a minimum gain changes assurance and its ceiling but leaves significance alone`() {
        val test = PlannedTTest(TTestDesign.TWO_SAMPLE, 10.0, AlternativeHypothesis.GREATER, 0.025)
        val effects = NormalEffects(5.0, 3.0)
        assertEquals(148, test.findSize(0.8, effects).size)
        val result = test.findSize(0.8, effects, minimumEffect = 2.0)
        assertEquals(189, result.size)
        assertEquals(0.8413447460685429, result.ceiling, 1e-12)
        assertEquals(0.6552858223607911, test.assurance(64, effects, 2.0), 1e-9)
        assertEquals(0.7999750759097105, test.assurance(188, effects, 2.0), 1e-9)
        assertEquals(PlannedSizeStatus.OUT_OF_REACH, test.findSize(0.85, effects, 2.0).status)
        val decrease = PlannedTTest(TTestDesign.TWO_SAMPLE, 10.0, AlternativeHypothesis.LESS, 0.025)
        assertEquals(result, decrease.findSize(0.8, NormalEffects(-5.0, 3.0), 2.0))
        assertEquals(0.5 * test.power(64, 5.0), test.assurance(64, NormalEffects(5.0, Double.MIN_VALUE), 5.0), 1e-12)
    }

    @Test
    fun `width uses the full interval in the same units as the measurements`() {
        for (unit in listOf(1.0, 1e-200, 1e200)) {
            val test = PlannedTTest(TTestDesign.TWO_SAMPLE, 10 * unit)
            val width = 7 * unit
            assertEquals(0.5197217523605578, test.probabilityOfWidth(64, width), 1e-9)
            assertEquals(71, test.findSizeForWidth(0.8, width).size)
            val short = test.findSizeForWidth(0.8, width, 70)
            assertEquals(PlannedSizeStatus.LARGEST_SIZE_TOO_SMALL, short.status)
            assertEquals(0.7933092862362547, short.probability, 1e-9)
        }
        val test = PlannedTTest(TTestDesign.TWO_SAMPLE, 10.0)
        assertEquals(63_709, test.findSizeForWidth(0.8, 0.22).size)
        assertEquals(2, test.findSizeForWidth(0.8, Double.MAX_VALUE).size)
    }

    @Test
    fun `the variation in the predictor changes regression interval width`() {
        val test = PlannedRegressionInterval(10.0, adjusted = 0)
        assertEquals(0.7999988747338608, test.probabilityOfWidth(64, 5.60506), 1e-9)
        assertEquals(65, test.findSizeForWidth(0.8, 5.60506).size)
        val adjusted = PlannedRegressionInterval(10.0, adjusted = 2)
        assertEquals(67, adjusted.findSizeForWidth(0.8, 5.60506).size)
        assertEquals(test.probabilityOfWidth(64, 5.60506), adjusted.probabilityOfWidth(66, 5.60506))
    }

    @Test
    fun `invalid goals fail before the search`() {
        val one = PlannedTTest(TTestDesign.ONE_SAMPLE, 1.0, AlternativeHypothesis.GREATER)
        assertFailsWith<IllegalArgumentException> { one.probabilityOfWidth(5, 7.0) }
        assertFailsWith<IllegalArgumentException> { one.findSizeForWidth(0.8, 7.0) }
        val paired = PlannedTTest(TTestDesign.PAIRED, 1.0)
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, -1.0)) {
            assertFailsWith<IllegalArgumentException> { paired.findSize(0.8, NormalEffects(5.0, 3.0), bad) }
            assertFailsWith<IllegalArgumentException> { paired.probabilityOfWidth(5, bad) }
        }
        assertFailsWith<IllegalArgumentException> { paired.findSizeForWidth(0.8, 0.0) }
        assertFailsWith<IllegalArgumentException> { paired.findSizeForWidth(1.0, 7.0) }
        assertFailsWith<IllegalArgumentException> { PlannedRegressionInterval(1.0, 2).findSizeForWidth(0.8, 7.0, 5) }
    }
}
