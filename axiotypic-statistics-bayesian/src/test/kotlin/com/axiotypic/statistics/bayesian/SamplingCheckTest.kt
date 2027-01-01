package com.axiotypic.statistics.bayesian

import com.axiotypic.statistics.bayesian.SamplingDiagnostic.BULK_EFFECTIVE_SAMPLE_SIZE
import com.axiotypic.statistics.bayesian.SamplingDiagnostic.DIVERGENCES
import com.axiotypic.statistics.bayesian.SamplingDiagnostic.EBFMI
import com.axiotypic.statistics.bayesian.SamplingDiagnostic.MAXIMUM_DEPTH_HITS
import com.axiotypic.statistics.bayesian.SamplingDiagnostic.RANK_NORMALIZED_R_HAT
import com.axiotypic.statistics.bayesian.SamplingDiagnostic.TAIL_EFFECTIVE_SAMPLE_SIZE
import kotlin.math.nextDown
import kotlin.math.nextUp
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SamplingCheckTest {
    private val atLimit = RankDiagnostics(1.01, 400.0, 400.0)

    private fun evaluate(
        ranks: RankDiagnostics = atLimit,
        energy: Double = 0.3,
        divergences: Int = 0,
        hits: Int = 0,
    ): SamplingCheck {
        val check = SamplingCheck(4, 1000)
        check.parameter("gain", ranks)
        for (i in 0..2) check.chain(i, 0, 0, 0.3)
        check.chain(3, divergences, hits, energy)
        return check
    }

    @Test
    fun `each limit is inclusive and the next value outside fails on its own`() {
        assertTrue(evaluate().passed)

        fun failure(
            result: SamplingCheck,
            diagnostic: SamplingDiagnostic,
            limit: Double,
        ) {
            assertFalse(result.passed)
            assertTrue(result.unavailable.isEmpty())
            val finding = result.findings.single()
            assertEquals(diagnostic, finding.diagnostic)
            assertEquals(limit, finding.limit)
        }
        failure(evaluate(atLimit.copy(rHat = 1.01.nextUp())), RANK_NORMALIZED_R_HAT, 1.01)
        failure(evaluate(atLimit.copy(bulk = 400.0.nextDown())), BULK_EFFECTIVE_SAMPLE_SIZE, 400.0)
        failure(evaluate(atLimit.copy(tail = 400.0.nextDown())), TAIL_EFFECTIVE_SAMPLE_SIZE, 400.0)
        failure(evaluate(energy = 0.3.nextDown()), EBFMI, 0.3)
        failure(evaluate(divergences = 1), DIVERGENCES, 0.0)
        failure(evaluate(hits = 1), MAXIMUM_DEPTH_HITS, 0.0)
    }

    private fun draws(
        count: Int = 1000,
        seed: Int = 37,
    ): List<DoubleArray> {
        val random = Random(seed)
        return List(4) { DoubleArray(count) { random.nextDouble() } }
    }

    private fun records(count: Int = 1000) = draws(count, seed = 82).map { SamplingChain(it, 0, 0) }

    @Test
    fun `compare the computed energy fraction before rounding it for display`() {
        // In exact arithmetic the ratio is 16 / (160/3). Kotlin and .NET both get the Double below 0.3.
        val steps = doubleArrayOf(0.0, 1.0, 2.0, 4.0, 7.0, 8.0)
        val energy = energyFraction(steps)
        assertEquals(0.3.nextDown(), energy)
        assertFalse(evaluate(energy = energy).passed)
    }

    @Test
    fun `four well mixed chains pass all checks for every parameter`() {
        val gain = draws()
        val before = gain.map { it.copyOf() }
        val check = checkSampling(mapOf("gain" to gain, "noise" to draws(seed = 123)), records())
        assertTrue(check.passed)
        assertTrue(check.findings.isEmpty())
        assertTrue(check.unavailable.isEmpty())
        for (i in gain.indices) assertTrue(gain[i].contentEquals(before[i]))
    }

    @Test
    fun `one bad parameter and several bad chains keep all their reasons`() {
        val chains = records().toMutableList()
        chains[0] = SamplingChain(chains[0].energies, 1, 2)
        chains[2] = SamplingChain(DoubleArray(1000) { it.toDouble() }, 0, 0)
        val constant = List(4) { DoubleArray(1000) { 7.0 } }
        val check = checkSampling(mapOf("gain" to draws(), "noise" to constant), chains)
        assertFalse(check.passed)
        assertTrue(check.unavailable.isEmpty())
        assertEquals(6, check.findings.size)
        val findings = check.findings.associateBy { it.diagnostic }
        assertEquals(0, findings.getValue(DIVERGENCES).chain)
        assertEquals(1.0, findings.getValue(DIVERGENCES).value)
        assertEquals(0, findings.getValue(MAXIMUM_DEPTH_HITS).chain)
        assertEquals(2.0, findings.getValue(MAXIMUM_DEPTH_HITS).value)
        assertEquals(2, findings.getValue(EBFMI).chain)
        assertTrue(findings.getValue(EBFMI).value < 0.3)
        for (diagnostic in listOf(RANK_NORMALIZED_R_HAT, BULK_EFFECTIVE_SAMPLE_SIZE, TAIL_EFFECTIVE_SAMPLE_SIZE)) {
            val finding = findings.getValue(diagnostic)
            assertTrue(finding.value.isNaN())
            assertEquals("noise", finding.parameter)
            assertNull(finding.chain)
        }
    }

    @Test
    fun `missing records cannot pass even when the draws look good`() {
        val chains = records().toMutableList()
        chains[2] = SamplingChain(null, null, null)
        val result = checkSampling(mapOf("gain" to draws()), chains)
        assertFalse(result.passed)
        assertTrue(result.findings.isEmpty())
        assertEquals(setOf(EBFMI, DIVERGENCES, MAXIMUM_DEPTH_HITS), result.unavailable.map { it.diagnostic }.toSet())
        assertTrue(result.unavailable.all { it.chain == 2 && it.reason.isNotBlank() })
    }

    @Test
    fun `missing draws and energies still allow checking recorded counts`() {
        val chains = List(4) { SamplingChain(null, if (it == 1) 1 else 0, 0) }
        val check = checkSampling(mapOf("gain" to null), chains)
        assertFalse(check.passed)
        assertEquals(DIVERGENCES, check.findings.single().diagnostic)
        assertEquals(1, check.findings.single().chain)
        assertEquals(4, check.unavailable.count { it.diagnostic == EBFMI })
        assertEquals(3, check.unavailable.count { it.parameter == "gain" })
    }

    @Test
    fun `omitted parameters do not hide failures in the remaining draws`() {
        val gain = draws()
        gain[2].fill(5.0)
        val check = checkSampling(mapOf("gain" to gain, "noise" to null), records())
        assertFalse(check.passed)
        assertEquals(3, check.unavailable.size)
        assertTrue(check.unavailable.all { it.parameter == "noise" })
        assertTrue(check.findings.any { it.parameter == "gain" && it.diagnostic == RANK_NORMALIZED_R_HAT })
    }

    @Test
    fun `one chain cannot show agreement across starting points`() {
        val check = checkSampling(mapOf("gain" to draws().take(1)), records().take(1))
        assertFalse(check.passed)
        assertEquals(RANK_NORMALIZED_R_HAT, check.unavailable.single().diagnostic)
    }

    @Test
    fun `short runs list the checks that lack draws and keep any failures`() {
        for ((n, missing) in listOf(1 to 4, 3 to 3, 4 to 2, 5 to 2, 6 to 0)) {
            val chains = records(n).toMutableList()
            chains[0] = SamplingChain(chains[0].energies, 1, 0)
            val check = checkSampling(mapOf("gain" to draws(n), "noise" to draws(n, 53)), chains)
            assertFalse(check.passed)
            assertEquals(missing, check.unavailable.size)
            assertEquals(n < 2, check.unavailable.any { it.diagnostic == EBFMI })
            assertEquals(n < 4, check.unavailable.any { it.diagnostic == RANK_NORMALIZED_R_HAT })
            assertEquals(n < 6, check.unavailable.any { it.diagnostic == BULK_EFFECTIVE_SAMPLE_SIZE })
            assertEquals(n < 6, check.unavailable.any { it.diagnostic == TAIL_EFFECTIVE_SAMPLE_SIZE })
            assertTrue(check.findings.any { it.diagnostic == DIVERGENCES })
        }
    }

    @Test
    fun `undefined energies and nonfinite draws fail including an odd middle draw`() {
        val chains = records(999).toMutableList()
        chains[1] = SamplingChain(DoubleArray(999) { 10.0 }, 0, 0)
        val gain = draws(999)
        gain[0][499] = Double.POSITIVE_INFINITY
        val check = checkSampling(mapOf("gain" to gain), chains)
        assertFalse(check.passed)
        assertEquals(4, check.findings.size)
        assertTrue(check.findings.all { it.value.isNaN() })
    }

    @Test
    fun `inconsistent records are input errors`() {
        val gain = draws(10)
        val chains = records(10)
        assertFailsWith<IllegalArgumentException> { checkSampling(emptyMap(), chains) }
        assertFailsWith<IllegalArgumentException> { checkSampling(mapOf("gain" to gain), emptyList()) }
        assertFailsWith<IllegalArgumentException> { checkSampling(mapOf("gain" to gain.take(3)), chains) }
        assertFailsWith<IllegalArgumentException> { checkSampling(mapOf("gain" to gain), records(9)) }
        assertFailsWith<IllegalArgumentException> {
            checkSampling(mapOf("gain" to gain, "noise" to draws(9)), chains)
        }
        for (count in listOf(-1, 11)) {
            assertFailsWith<IllegalArgumentException> {
                checkSampling(mapOf("gain" to gain), List(4) { SamplingChain(null, count, 0) })
            }
        }
    }
}
