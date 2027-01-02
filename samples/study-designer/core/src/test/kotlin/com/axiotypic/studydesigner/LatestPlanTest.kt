package com.axiotypic.studydesigner

import com.axiotypic.studydesigner.causal.CausalAnalyst
import com.axiotypic.studydesigner.causal.CausalInputs
import com.axiotypic.studydesigner.causal.GraphEditor
import com.axiotypic.studydesigner.causal.GraphPage
import com.axiotypic.studydesigner.causal.tutoringStudy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

class LatestPlanTest {
    private fun TestFields.inputs() = MeansInputs(fields = this).inputs()

    private val events = LinkedBlockingQueue<() -> Unit>()
    private val inputs =
        checkNotNull(
            StudyDesign
                .example()
                .fields
                .copy(gainIsUncertain = false)
                .inputs(),
        )

    private fun next() = assertNotNull(events.poll(10, TimeUnit.SECONDS))

    @Test
    fun `a graph edit invalidates a late report and the previous transfer`() {
        val editor = GraphEditor(tutoringStudy())
        val analyst = CausalAnalyst()
        LatestCalculation<CausalInputs, GraphPage>(events::add) { GraphPage(analyst.analyze(it)) }.use { work ->
            work.submit(editor.inputs) { fail("Old graph") }
            val stale = next()
            editor.adjustFor(emptyList())
            work.submit(editor.inputs) { assertEquals("0.36", it.getOrThrow().estimate) }
            next().invoke()
            stale()
            assertEquals("No recommendation", work.current?.size)
            work.cancel()
            assertNull(work.current)
        }
    }

    @Test
    fun `a queued answer cannot replace a later one or be copied after an edit`() {
        LatestCalculation(events::add, StudyPlanner()::plan).use { work ->
            work.submit(inputs) { fail("Stale answer") }
            val stale = next()
            work.submit(inputs.copy(size = 77)) { assertEquals(77, it.getOrThrow().inputs.size) }
            next().invoke()
            stale()
            assertEquals(77, work.current?.inputs?.size)
            work.submit(inputs) { fail("Cancelled answer") }
            assertNull(work.current)
            val cancelled = next()
            work.cancel()
            cancelled()
            assertNull(work.current)
        }
    }

    @Test
    fun `fast edits interrupt the old work and only the latest answer is available`() {
        val started = CountDownLatch(1)
        val interrupted = CountDownLatch(1)
        val planner = StudyPlanner()
        LatestCalculation<PlanInputs, StudyPlan>(events::add) { input ->
            if (input.size == 64) {
                started.countDown()
                try {
                    CountDownLatch(1).await(10, TimeUnit.SECONDS)
                } catch (_: InterruptedException) {
                    interrupted.countDown()
                    Thread.currentThread().interrupt()
                }
            }
            planner.plan(input)
        }.use { work ->
            work.submit(inputs) { fail("An interrupted answer reached the page") }
            assertTrue(started.await(10, TimeUnit.SECONDS))
            val shown = mutableListOf<Int>()
            for (size in 65..100) {
                work.submit(inputs.copy(size = size)) { shown.add(it.getOrThrow().inputs.size) }
            }
            assertTrue(interrupted.await(10, TimeUnit.SECONDS))
            while (work.current == null) next().invoke()
            assertEquals(listOf(100), shown)
        }
    }
}
