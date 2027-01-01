package com.axiotypic.studydesigner

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SimulationSummaryTest {
    @Test
    fun `the example reports the success rate and its uncertainty`() {
        val summary = SimulationSummary(successes = 160, studies = 200)
        assertEquals(0.8, summary.rate)
        assertEquals(0.7391448134346212, summary.lower, 1e-12)
        assertEquals(0.8495479907390189, summary.upper, 1e-12)
        assertEquals(SimulationReport("160 of 200", "80%", "73.9% to 85%"), summary.report())
    }

    @Test
    fun `more studies narrow the interval at the same rate`() {
        val few = SimulationSummary(16, 20)
        val many = SimulationSummary(160, 200)
        assertEquals(few.rate, many.rate)
        assertTrue(many.lower > few.lower)
        assertTrue(many.upper < few.upper)
    }

    @Test
    fun `the ends of the slider include all and no successes`() {
        assertEquals(0.0, SimulationSummary(0, 200).lower)
        assertEquals(1.0, SimulationSummary(200, 200).upper)
    }

    @Test
    fun `the counts must describe a possible set of studies`() {
        assertFailsWith<IllegalArgumentException> { SimulationSummary(0, 0) }
        assertFailsWith<IllegalArgumentException> { SimulationSummary(-1, 200) }
        assertFailsWith<IllegalArgumentException> { SimulationSummary(201, 200) }
    }
}
