package com.axiotypic.sampling

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.LockSupport
import kotlin.concurrent.thread
import kotlin.time.measureTime

/** Microseconds from requesting cancellation after the first retained draw until the worker exits. */
fun timeToStop(): Long {
    val started = CountDownLatch(1)
    var interrupted = false
    val worker =
        thread {
            try {
                fit(0) { waitForStop(started) }
            } catch (_: InterruptedException) {
                interrupted = true
            }
        }
    try {
        check(started.await(30, TimeUnit.SECONDS)) { "The chain did not reach the first retained draw." }
        val elapsed =
            measureTime {
                worker.interrupt()
                worker.join(5000)
            }
        check(!worker.isAlive && interrupted) { "The worker did not stop on request." }
        return elapsed.inWholeMicroseconds
    } finally {
        // A timeout or interruption of the runner must not leave a worker waiting for a request.
        if (worker.isAlive) worker.interrupt()
    }
}

internal fun waitForStop(started: CountDownLatch) {
    started.countDown()
    // park can return without an interrupt. Leave the flag set for the sampler's own check.
    while (!Thread.currentThread().isInterrupted) LockSupport.park()
}
