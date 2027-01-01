package com.axiotypic.statistics

import java.math.BigDecimal
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class StudyDrawsTest {
    @Test
    fun `a gain outside the range of Double can still produce finite scores`() {
        val z = StudyDraws.oneGroup(0uL, 4, 0, 0.0, 1.0).changed
        val spread = 1.2e308
        val gain = BigDecimal(spread) * BigDecimal(z[0])
        val one = StudyDraws.oneGroup(0uL, 4, 0, 0.0, spread, spread)
        assertEquals(Double.NEGATIVE_INFINITY, one.trueGain)
        val expected = (gain + BigDecimal(spread) * BigDecimal(z[1])).toDouble()
        assertTrue(expected.isFinite())
        assertEquals(expected, one.changed.first())

        val two = StudyDraws.twoGroups(0uL, 4, 0, 0.0, 1.0, spread)
        val half = (gain / BigDecimal(2)).toDouble()
        assertTrue(half.isFinite())
        assertTrue(two.usual!!.all { it == -half })
        assertTrue(two.changed.all { it == half })
    }

    @Test
    fun `multiplying a normal draw can overflow before adding the mean brings it back into range`() {
        val z = StudyDraws.oneGroup(0uL, 4, 0, 0.0, 1.0).changed.first()
        val mean = 1e308
        val spread = 1.2e308
        assertEquals(Double.NEGATIVE_INFINITY, spread * z)
        val expected = (BigDecimal(spread) * BigDecimal(z) + BigDecimal(mean)).toDouble()
        assertTrue(expected.isFinite())

        val uncertain = StudyDraws.oneGroup(0uL, 4, 0, mean, 1.0, spread)
        assertEquals(expected, uncertain.trueGain)
        assertTrue(uncertain.changed.all { it == expected })
        val fixed = StudyDraws.oneGroup(0uL, 4, 0, mean, spread)
        assertEquals(expected, fixed.changed.first())
    }

    @Test
    fun `each chain starts with its own word even when requested out of order`() {
        val seed = StudyDraws.twoGroups(1702uL, 70, 0, 5.0, 10.0).analysisSeed
        // PhiloxStreams.Create(seed, RandomStreamOperation.BayesianFit, 0, chain)
        // from the .NET revision recorded for study-designer-simulation.json.
        val first =
            listOf(
                14427457096754870198uL,
                14691540230752521437uL,
                16582176391389965636uL,
                8541457903658681790uL,
            )
        val streams = List(4) { StudyChainRandom(seed, it) }
        for (chain in listOf(3, 0, 2, 1)) {
            val original = streams[chain]
            assertEquals(first[chain], original.stream.nextULong())
            repeat(29) { original.nextNormal() }
            val restarted = StudyChainRandom(seed, chain)
            assertEquals((first[chain] shr 11).toLong() / 9007199254740992.0, restarted.nextDouble())
            repeat(29) { restarted.nextNormal() }
            assertEquals(restarted.nextDouble(), original.nextDouble())
        }
    }

    @Test
    fun `changing workers and the order of sizes or replicates preserves every draw`() {
        val sizes = listOf(1, 4, 25, 70)
        val jobs = sizes.flatMap { size -> List(12) { index -> size to index } }
        val serial = runStudies(jobs, workers = 1)
        val parallel = runStudies(jobs.reversed(), workers = 4)
        assertEquals(
            jobs.size,
            serial.values
                .map { it.study.analysisSeed }
                .distinct()
                .size,
        )
        for (key in jobs) {
            val a = serial.getValue(key)
            val b = parallel.getValue(key)
            assertEquals(a.study.analysisSeed, b.study.analysisSeed)
            assertEquals(a.study.trueGain, b.study.trueGain)
            assertContentEquals(a.study.usual, b.study.usual)
            assertContentEquals(a.study.changed, b.study.changed)
            assertContentEquals(a.chainDraws, b.chainDraws)
        }
    }

    private class Result(
        val study: StudyDraws,
        val chainDraws: DoubleArray,
    )

    private fun runStudies(
        jobs: List<Pair<Int, Int>>,
        workers: Int,
    ): Map<Pair<Int, Int>, Result> {
        val pool = Executors.newFixedThreadPool(workers)
        try {
            val work =
                jobs.map { (size, index) ->
                    Callable {
                        val study =
                            when (index % 3) {
                                0 -> StudyDraws.oneGroup(ULong.MAX_VALUE, size, index, 0.0, 10.0)
                                1 -> StudyDraws.twoGroups(ULong.MAX_VALUE, size, index, 5.0, 10.0)
                                else -> StudyDraws.twoGroups(ULong.MAX_VALUE, size, index, 5.0, 10.0, 3.0)
                            }
                        val chains = List(4) { StudyChainRandom(study.analysisSeed, it) }
                        val draws =
                            DoubleArray(64) { i ->
                                val chain = chains[i % chains.size]
                                if (i % 8 < 4) chain.nextDouble() else chain.nextNormal()
                            }
                        Result(study, draws)
                    }
                }
            return jobs.zip(pool.invokeAll(work).map { it.get() }).toMap()
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `the first word belongs to the analysis and only uncertainty consumes a gain draw`() {
        val fixed = StudyDraws.oneGroup(0uL, 7, 0, 0.0, 1.0)
        val uncertain = StudyDraws.oneGroup(0uL, 7, 0, 0.0, 1.0, 1.0)
        val two = StudyDraws.twoGroups(0uL, 7, 0, 0.0, 1.0)
        assertEquals(fixed.analysisSeed, uncertain.analysisSeed)
        assertEquals(fixed.analysisSeed, two.analysisSeed)
        assertEquals(fixed.changed.first(), uncertain.trueGain)
        assertContentEquals(fixed.changed, two.usual)
        val allScores = fixed.changed + two.changed
        for (i in uncertain.changed.indices) {
            assertEquals(uncertain.trueGain + allScores[i + 1], uncertain.changed[i])
        }
        val replay = StudyDraws.oneGroup(0uL, 7, 0, 0.0, 1.0)
        fixed.changed[0] = Double.NaN
        assertContentEquals(two.usual, replay.changed)
    }

    @Test
    fun `all seed bits and both indices affect the stream`() {
        fun seed(
            value: ULong,
            size: Int,
            index: Int,
        ) = StudyDraws.oneGroup(value, size, index, 0.0, 1.0).analysisSeed
        val first = seed(0uL, 1, 0)
        for (bit in 0..63) assertNotEquals(first, seed(1uL shl bit, 1, 0))
        assertNotEquals(first, seed(0uL, 2, 0))
        assertNotEquals(first, seed(0uL, 1, Int.MAX_VALUE))
        assertNotEquals(seed(0uL, 1, 2), seed(0uL, 2, 1))
    }

    @Test
    fun `a normal draw skips zero but keeps the smallest positive uniform`() {
        val draw = listOf(0.0, 0.0, 0.5, 1.0 / 9007199254740992.0).iterator()
        assertEquals(0.0, standardNormal(draw::next), 0.0)
        val low = standardNormal(draw::next)
        assertTrue(low.isFinite() && low < -8.0)
        assertEquals(-low, standardNormal { 1.0 - 1.0 / 9007199254740992.0 }, 1e-13)
    }

    @Test
    fun `a stream needs valid indices and a normal draw needs a finite mean and positive spread`() {
        for (size in listOf(-1, 0)) {
            assertFailsWith<IllegalArgumentException> { StudyDraws.oneGroup(1uL, size, 0, 0.0, 1.0) }
        }
        assertFailsWith<IllegalArgumentException> { StudyDraws.twoGroups(1uL, 1, -1, 0.0, 1.0) }
        assertFailsWith<IllegalArgumentException> { StudyChainRandom(1uL, -1) }
        val nonfinite = listOf(Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY)
        for (gain in nonfinite) {
            assertFailsWith<IllegalArgumentException> { StudyDraws.oneGroup(1uL, 1, 0, gain, 1.0) }
        }
        for (spread in nonfinite + listOf(-1.0, 0.0)) {
            assertFailsWith<IllegalArgumentException> { StudyDraws.twoGroups(1uL, 1, 0, 0.0, spread) }
            assertFailsWith<IllegalArgumentException> { StudyDraws.oneGroup(1uL, 1, 0, 0.0, 1.0, spread) }
        }
    }
}
