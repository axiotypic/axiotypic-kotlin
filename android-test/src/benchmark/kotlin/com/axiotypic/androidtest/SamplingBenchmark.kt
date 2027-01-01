package com.axiotypic.androidtest

import android.app.Activity
import android.app.Instrumentation
import android.os.Build
import android.os.Bundle
import android.os.Debug
import com.axiotypic.sampling.Fit
import com.axiotypic.sampling.fit
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.time.measureTime
import kotlin.time.measureTimedValue

/** Runs only on explicit request. One worker fits the studies in order. */
class SamplingBenchmark : Instrumentation() {
    private var studies = "1"

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        studies = arguments?.getString("studies") ?: "1"
        start()
    }

    override fun onStart() {
        val report = Bundle()
        val problem = runCatching { runBenchmark(report) }.exceptionOrNull()
        report.putString("result", problem?.stackTraceToString() ?: "passed")
        finish(if (problem == null) Activity.RESULT_OK else Activity.RESULT_CANCELED, report)
    }

    private fun runBenchmark(report: Bundle) {
        val count = studies.toInt()
        require(count in 1..200) { "Use 1 to 200 studies per size and scenario." }
        val android = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        report.putString("device", "${Build.MANUFACTURER} ${Build.MODEL}, $android")
        report.putInt("fits", 9 * count)

        val warm = fit(0)
        val (single, elapsed) = measureTimedValue { fit(0) }
        report.putLong("singleUs", elapsed.inWholeMicroseconds)
        report.putDouble("probability", single.probability)
        report.putDouble("width", single.width)

        // Sample process memory from outside the worker. Time only the work inside it.
        val initial = Debug.getPss()
        var highest = 0L
        var samples = 0
        val batch = FutureTask { measureTimedValue { List(9 * count) { fit(it) } } }
        thread { batch.run() }
        while (!batch.isDone) {
            highest = maxOf(highest, Debug.getPss())
            samples++
            Thread.sleep(50)
        }
        val (results, duration) = batch.get()
        report.putLong("batchUs", duration.inWholeMicroseconds)
        report.putLong("beforePssKiB", initial)
        report.putLong("highestPssKiB", highest)
        report.putInt("samples", samples)
        report.putInt("divergences", results.sumOf(Fit::divergences))
        report.putInt("depthHits", results.sumOf(Fit::depthHits))
        report.putLong("stopUs", timeToStop())

        check(initial > 0 && highest > 0) { "No process memory reading. Try a longer batch." }
        check(single == warm && single == results.first()) { "Repeated fits disagree." }
        check(abs(single.probability - 0.32221) <= 0.04 && abs(single.width - 6.97459) <= 0.5) {
            "The first fit disagrees with numerical integration."
        }
        check(results.all { it.probability in 0.0..1.0 && it.width.isFinite() && it.width > 0 })
        check(results.all { it.divergences == 0 && it.depthHits == 0 }) { "Check the sampling diagnostics." }
    }

    private fun timeToStop(): Long {
        val started = CountDownLatch(1)
        var interrupted = false
        val worker =
            thread {
                try {
                    fit(0) { started.countDown() }
                } catch (_: InterruptedException) {
                    interrupted = true
                }
            }
        check(started.await(30, TimeUnit.SECONDS)) { "The chain did not reach the first retained draw." }
        val elapsed =
            measureTime {
                worker.interrupt()
                worker.join(5000)
            }
        check(!worker.isAlive && interrupted) { "The worker did not stop on request." }
        return elapsed.inWholeMicroseconds
    }
}
