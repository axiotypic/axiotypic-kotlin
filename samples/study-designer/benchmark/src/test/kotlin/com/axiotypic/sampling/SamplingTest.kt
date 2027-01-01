package com.axiotypic.sampling

import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SamplingTest {
    @Test
    fun `the log density change agrees with the likelihood of the individual scores`() {
        val model = TwoGroups(4)
        val start = model.at(Point(0.0, 0.0, 0.0))
        val end = model.at(Point(0.8, -1.2, 0.4))
        // Sum the 140 normal log densities, the three log priors and the log noise at each point.
        assertEquals(-1.404451129358, end.logDensity - start.logDensity, 1e-10)
    }

    @Test
    fun `the two group derivatives match central differences`() {
        val model = TwoGroups(4)
        val point = Point(0.8, -1.2, 0.4)
        val gradient = model.at(point).gradient
        val h = 0.00001

        fun slope(step: Point) = (model.at(point + step).logDensity - model.at(point - step).logDensity) / (2 * h)

        assertEquals(slope(Point(h, 0.0, 0.0)), gradient.gain, 1e-7)
        assertEquals(slope(Point(0.0, h, 0.0)), gradient.center, 1e-7)
        assertEquals(slope(Point(0.0, 0.0, h)), gradient.logNoise, 1e-7)
    }

    @Test
    fun `the first nine fits agree with numerical integration over the noise`() {
        // See the benchmark README for the independent calculation. Allow for sampling error.
        val probabilities = listOf(0.32221, 0.22474, 0.75427, 0.98800, 0.99490, 0.99945, 0.99955, 1.0, 1.0)
        val widths = listOf(6.97459, 6.29294, 5.87790, 6.79458, 6.32831, 6.12698, 8.47606, 5.59221, 5.31890)
        for (index in probabilities.indices) {
            val result = fit(index)
            assertEquals(probabilities[index], result.probability, 0.04, "Study $index")
            assertEquals(widths[index], result.width, 0.5, "Study $index")
            assertEquals(0, result.divergences)
            assertEquals(0, result.depthHits)
        }
    }

    @Test
    fun `a study repeats independently of the order of fits`() {
        val single = fit(0)
        fit(1)
        assertEquals(single, fit(0))
    }

    @Test
    fun `a delayed request leaves the worker at its first draw and the sampler sees the interrupt`() {
        val started = CountDownLatch(1)
        val callback =
            FutureTask {
                waitForStop(started)
                Thread.currentThread().isInterrupted
            }
        val worker = thread { callback.run() }
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            assertFailsWith<TimeoutException> { callback.get(100, TimeUnit.MILLISECONDS) }
        } finally {
            worker.interrupt()
        }
        assertTrue(callback.get(5, TimeUnit.SECONDS))
    }

    @Test
    fun `the benchmark interrupts a real fit after the first draw`() {
        timeToStop()
    }

    @Test
    fun `an interrupted chain returns no partial result`() {
        assertFailsWith<InterruptedException> {
            fit(0) { Thread.currentThread().interrupt() }
        }
    }
}
