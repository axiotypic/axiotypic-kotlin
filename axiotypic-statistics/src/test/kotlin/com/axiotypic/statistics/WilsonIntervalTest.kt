package com.axiotypic.statistics

import kotlin.math.nextDown
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class WilsonIntervalTest {
    @Test
    fun `gets the interval of a rate`() {
        val (lower, upper) = wilsonInterval(successes = 3, trials = 10)

        assertEquals(0.108, lower, 0.0005)
        assertEquals(0.603, upper, 0.0005)
    }

    @Test
    fun `no success or no failure puts one limit at the end`() {
        val none = wilsonInterval(0, 10)
        val all = wilsonInterval(10, 10)

        assertEquals(0.0, none.lower)
        assertEquals(1.0, all.upper)
        // From the tests of axiotypic-dotnet, with their limit.
        assertEquals(0.2775327998628892, none.upper, 1e-12)
        assertEquals(1 - none.upper, all.lower, 1e-12)
    }

    @Test
    fun `the limits are the furthest rates that the score test accepts`() {
        // The method and its limit of 1e-14 are from the tests of axiotypic-dotnet.
        val cases = listOf(0 to 10, 1 to 10, 3 to 10, 10 to 10, 9 to 1000, 1 to Int.MAX_VALUE)
        for ((successes, trials) in cases) {
            val rate = successes.toDouble() / trials

            fun boundary(end: Double): Double {
                var inside = rate
                var outside = end
                repeat(100) {
                    val middle = (inside + outside) / 2
                    val score = successes - trials * middle
                    val isAccepted = score * score <= CRITICAL * CRITICAL * trials * middle * (1 - middle)
                    if (isAccepted) inside = middle else outside = middle
                }
                return inside
            }

            val interval = wilsonInterval(successes, trials)
            assertEquals(boundary(0.0), interval.lower, 1e-14)
            assertEquals(boundary(1.0), interval.upper, 1e-14)
        }
    }

    @Test
    fun `a higher level gives a wider interval`() {
        assertTrue(wilsonInterval(3, 10, 0.9).lower > wilsonInterval(3, 10).lower)
        val widest = wilsonInterval(1, Int.MAX_VALUE, 1.0.nextDown())
        assertTrue(widest.lower > 0 && widest.upper < 1)
    }

    @Test
    fun `invalid arguments are refused`() {
        for ((successes, trials) in listOf(0 to 0, -1 to 2, 3 to 2, 0 to -1)) {
            assertFailsWith<IllegalArgumentException> { wilsonInterval(successes, trials) }
        }
        for (level in listOf(0.0, 1.0, -0.5, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertFailsWith<IllegalArgumentException> { wilsonInterval(1, 2, level) }
        }
    }

    private companion object {
        /** The 97.5th percentile of the standard normal distribution. */
        const val CRITICAL = 1.959963984540054
    }
}
