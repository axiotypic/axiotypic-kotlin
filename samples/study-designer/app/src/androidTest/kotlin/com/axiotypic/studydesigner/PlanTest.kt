package com.axiotypic.studydesigner

import android.app.Activity
import android.app.Instrumentation
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import java.util.concurrent.FutureTask

/** Run on both Android versions in CI with the platform instrumentation API. */
class PlanTest : Instrumentation() {
    private lateinit var activity: Activity

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val problem =
            runCatching {
                val intent = Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                activity = startActivitySync(intent)
                waitForIdleSync()
                checkPlan()
                val counts = Intent(targetContext, SummaryActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                activity = startActivitySync(counts)
                ui { check((view(R.id.count) as TextView).text == "160 of 200") }
            }.exceptionOrNull()
        val result = Bundle().apply { putString("result", problem?.stackTraceToString() ?: "passed") }
        finish(if (problem == null) Activity.RESULT_OK else Activity.RESULT_CANCELED, result)
    }

    private fun <T> ui(action: () -> T): T {
        val task = FutureTask { action() }
        runOnMainSync(task)
        return task.get()
    }

    private fun view(id: Int) = activity.findViewById<View>(id)

    private fun field(id: Int) = activity.findViewById<EditText>(id)

    private fun waitForPlan() {
        val deadline = SystemClock.elapsedRealtime() + 60_000
        while (!ui { view(R.id.output).isShown && view(R.id.plots).height > 0 }) {
            check(SystemClock.elapsedRealtime() < deadline) { "The plan did not appear." }
            SystemClock.sleep(100)
        }
        waitForIdleSync()
    }

    private fun tap(id: Int) {
        val point =
            ui {
                val button = view(id)
                check(button.isShown && button.isEnabled)
                val location = IntArray(2)
                button.getLocationOnScreen(location)
                Pair(location[0] + button.width / 2f, location[1] + button.height / 2f)
            }
        val time = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, point.first, point.second, 0)
            sendPointerSync(event)
            event.recycle()
        }
        waitForIdleSync()
    }

    private fun checkPlan() {
        ui {
            check(!view(R.id.copy).isShown)
            check(view(R.id.size_label).labelFor == R.id.size)
            check(view(R.id.spread_label).labelFor == R.id.spread)
            check(view(R.id.status).accessibilityLiveRegion == View.ACCESSIBILITY_LIVE_REGION_POLITE)
        }
        tap(R.id.example)
        waitForPlan()
        val clipboard = targetContext.getSystemService(ClipboardManager::class.java)
        val report =
            ui {
                val output = descendants(view(R.id.output))
                val labels = output.filterIsInstance<TextView>().map { it.text.toString() }.toList()
                check(labels.containsAll(listOf("80.1%", "66.7%", "148", "Chances by size", "People per group")))
                val rows = descendants(view(R.id.plots)).mapNotNull { it.contentDescription?.toString() }
                check(rows.any { "People per group 64, Power 80.1%, Assurance 66.7%" == it })
                checkCharts(4)
                view(R.id.copy).performClick()
                checkNotNull(clipboard.primaryClip).getItemAt(0)
            }
        check("| 64 | 80.1% | 66.7% |" in checkNotNull(report.text).toString())
        check("<td>66.7%</td>" in checkNotNull(report.htmlText))
        ui {
            val size = field(R.id.size)
            size.requestFocus()
            size.setText("")
            check(!view(R.id.copy).isShown && !view(R.id.show_code).isShown)
            view(R.id.copy).performClick()
            check(clipboard.primaryClip?.getItemAt(0)?.text == report.text)
            (view(R.id.uncertain) as CheckBox).isChecked = false
            (view(R.id.design) as Spinner).setSelection(1)
            (view(R.id.two_sided) as CheckBox).isChecked = true
        }
        sendKeyDownUpSync(KeyEvent.KEYCODE_4)
        sendKeyDownUpSync(KeyEvent.KEYCODE_0)
        waitForPlan()
        ui {
            check(field(R.id.size).text.toString() == "40")
            check((view(R.id.size_label) as TextView).text == "Pairs")
            check(!view(R.id.gain_sd).isShown)
            checkCharts(3)
            val labels = descendants(view(R.id.output)).filterIsInstance<TextView>().map { it.text.toString() }
            check(labels.any { it.contains("Smallest gain") })
            check(labels.none { it == "Assurance" })
        }
    }

    private fun descendants(view: View): Sequence<View> =
        sequence {
            yield(view)
            if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(descendants(view.getChildAt(index)))
        }

    private fun checkCharts(count: Int) {
        val charts = descendants(view(R.id.plots)).filterIsInstance<PlanChartView>().toList()
        check(charts.size == count)
        for (chart in charts) {
            val bitmap = Bitmap.createBitmap(chart.width, chart.height, Bitmap.Config.ARGB_8888)
            chart.draw(Canvas(bitmap))
            val pixels = IntArray(chart.width * chart.height)
            bitmap.getPixels(pixels, 0, chart.width, 0, 0, chart.width, chart.height)
            check(pixels.count { it != 0 } > chart.width * 4)
            check((chart.parent as LinearLayout).let { it.getChildAt(it.childCount - 1) is TextView })
            bitmap.recycle()
        }
    }
}
