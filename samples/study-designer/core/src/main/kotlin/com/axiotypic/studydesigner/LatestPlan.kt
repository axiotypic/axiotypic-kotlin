package com.axiotypic.studydesigner

import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * Call submit, cancel and close on the UI thread. The worker owns the planner and its caches.
 * Check the revision on the UI thread too, since an old answer may already be waiting in its queue.
 */
class LatestPlan(
    dispatch: (() -> Unit) -> Unit,
    calculate: (PlanInputs) -> StudyPlan = StudyPlanner()::plan,
) : LatestCalculation<PlanInputs, StudyPlan>(dispatch, calculate)

open class LatestCalculation<I, O>(
    private val dispatch: (() -> Unit) -> Unit,
    private val calculate: (I) -> O,
) : AutoCloseable {
    private val worker = Executors.newSingleThreadExecutor()
    private var running: Future<*>? = null
    private var revision = 0L
    var current: O? = null
        private set

    fun submit(
        inputs: I,
        show: (Result<O>) -> Unit,
    ) {
        cancel()
        val ticket = revision
        running =
            worker.submit work@{
                val result =
                    try {
                        Result.success(calculate(inputs))
                    } catch (_: CancellationException) {
                        return@work
                    } catch (problem: Exception) {
                        Result.failure(problem)
                    }
                dispatch {
                    if (ticket == revision) {
                        current = result.getOrNull()
                        show(result)
                    }
                }
            }
    }

    fun cancel() {
        revision++
        current = null
        running?.cancel(true)
        running = null
    }

    override fun close() {
        cancel()
        worker.shutdownNow()
    }
}
