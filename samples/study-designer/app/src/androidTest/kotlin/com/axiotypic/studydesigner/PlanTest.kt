package com.axiotypic.studydesigner

import android.app.Activity
import android.app.Instrumentation
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Spinner
import android.widget.TextView
import com.axiotypic.studydesigner.causal.CausalGraph
import com.axiotypic.studydesigner.causal.CausalInputs
import com.axiotypic.studydesigner.causal.GraphArrow
import com.axiotypic.studydesigner.causal.GraphFile
import com.axiotypic.studydesigner.causal.GraphSelection
import com.axiotypic.studydesigner.causal.GraphVariable
import java.io.File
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
                checkGraph()
                checkDraft()
                checkExtraFields()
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

    private fun control(key: String): View = view(R.id.form).findViewWithTag(key)

    private fun field(key: String) = control(key) as EditText

    private fun label(key: String) = (control(key).parent as LinearLayout).getChildAt(0) as TextView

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
            check((view(R.id.design) as Spinner).count == 3)
            val editors = descendants(view(R.id.form)).filter { it is EditText || it is CheckBox }
            val order =
                listOf("gain", "size", "uncertain", "spread", "gainSd", "twoSided", "useSigma", "level", "target") +
                    listOf("gainThatMatters", "narrowWidth", "outcome", "unit", "counted", "decrease")
            check(editors.map { it.tag }.toList() == order)
            for (editor in editors.filterIsInstance<EditText>()) {
                check(label(editor.tag as String).labelFor == editor.id)
            }
            check(label("size").labelFor == field("size").id)
            check(label("spread").labelFor == field("spread").id)
            check(view(R.id.status).accessibilityLiveRegion == View.ACCESSIBILITY_LIVE_REGION_POLITE)
            check(field("spread").text.isEmpty() && field("gainSd").text.isEmpty())
            field("spread").setText("0")
            check(field("gain").text.isEmpty() && field("gain").error == null)
            val message = (view(R.id.status) as TextView).text
            check("Enter the gain you expect in points." in message)
            check(checkNotNull(field("spread").error).toString() in message)
            check(!view(R.id.output).isShown)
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
        checkGoals()
        checkScale()
        checkWords()
        val size = ui { field("size") }
        ui {
            size.requestFocus()
            size.setText("")
            check(!view(R.id.copy).isShown && !view(R.id.show_code).isShown)
            view(R.id.copy).performClick()
            check(clipboard.primaryClip?.getItemAt(0)?.text == report.text)
            (control("uncertain") as CheckBox).isChecked = false
            (view(R.id.design) as Spinner).setSelection(1)
            (control("twoSided") as CheckBox).isChecked = true
        }
        sendKeyDownUpSync(KeyEvent.KEYCODE_4)
        sendKeyDownUpSync(KeyEvent.KEYCODE_0)
        waitForPlan()
        ui {
            check(field("size") === size)
            check(field("size").text.toString() == "40") { "Typed 40, got ${field("size").text}." }
            check(label("size").text == "Pairs")
            check(!control("gainSd").isShown)
            check(!control("gainThatMatters").isShown && control("narrowWidth").isShown)
            checkCharts(4)
            val labels = descendants(view(R.id.output)).filterIsInstance<TextView>().map { it.text.toString() }
            check(labels.any { it.contains("Smallest gain") })
            check(labels.none { it == "Assurance" })
        }
    }

    private fun checkGoals() {
        ui {
            check(!control("narrowWidth").isShown)
            field("gainThatMatters").setText("2")
            control("twoSided").performClick()
            field("level").setText("0.05")
            field("narrowWidth").setText("7")
        }
        waitForPlan()
        ui {
            val labels =
                descendants(
                    view(R.id.summary),
                ).filterIsInstance<TextView>().map { it.text.toString() }.toList()
            check(labels.containsAll(listOf("189", "71", "52.0%", "Wrong direction")))
            checkCharts(5)
            field("narrowWidth").setText("0")
            check(!view(R.id.output).isShown && field("narrowWidth").error != null)
            control("twoSided").performClick()
            check(!control("narrowWidth").isShown)
            view(R.id.example).performClick()
        }
        waitForPlan()
    }

    private fun checkScale() {
        ui {
            control("uncertain").performClick()
            control("twoSided").performClick()
            field("level").setText("5e-2")
            field("size").setText("99")
            field("gain").setText("2e-10")
            field("spread").setText("5e-10")
        }
        waitForPlan()
        ui {
            check(descendants(view(R.id.summary)).filterIsInstance<TextView>().any { it.text == "80.0%" })
            checkCharts(4)
            (view(R.id.design) as Spinner).setSelection(2)
        }
        await("The one-group form did not appear.") { label("size").text == "People" }
        ui {
            control("twoSided").performClick()
            control("useSigma").performClick()
            field("sigma").setText("5")
            field("size").setText("100")
            field("gain").setText("0.6")
            field("spread").setText("1")
        }
        waitForPlan()
        ui {
            val labels = descendants(view(R.id.summary)).filterIsInstance<TextView>().map { it.text.toString() }
            check("73.3%" in labels && "108" in labels)
            control("useSigma").performClick()
            check(field("level").text.toString() == "5e-2")
            view(R.id.example).performClick()
        }
        waitForPlan()
    }

    private fun checkWords() {
        ui {
            field("outcome").setText("thickness")
            field("counted").setText("plates")
            field("unit").setText("nm")
            control("decrease").performClick()
            check(label("gain").text == "Expected decrease (nm)")
            check(label("size").text == "Plates per group")
            check(label("spread").text == "SD of thickness (nm)")
        }
        waitForPlan()
        ui {
            val results = descendants(view(R.id.output)).filterIsInstance<TextView>().map { it.text.toString() }
            check(results.any { "plates per group" in it })
            check(results.any { "True decrease (nm)" in it })
            view(R.id.example).performClick()
        }
        waitForPlan()
    }

    private fun await(
        message: String,
        condition: () -> Boolean,
    ) {
        val deadline = SystemClock.elapsedRealtime() + 60_000
        while (!ui(condition)) {
            check(SystemClock.elapsedRealtime() < deadline) { message }
            SystemClock.sleep(100)
        }
        waitForIdleSync()
    }

    private fun waitForGraph() =
        await("The graph did not update.") {
            activity.hasWindowFocus() && view(R.id.analysis).isShown && view(R.id.files).isEnabled
        }

    private fun openDagitty(
        graph: GraphActivity,
        file: File,
    ): String {
        ui { graph.document(Uri.fromFile(file), save = false) }
        await("Missing DAGitty import note.") {
            WindowInspector.getGlobalWindowViews().any {
                it.hasWindowFocus() && it.findViewById<View>(android.R.id.button1)?.isShown == true
            }
        }
        return ui {
            val dialog = WindowInspector.getGlobalWindowViews().single { it.hasWindowFocus() }
            val message = dialog.findViewById<TextView>(android.R.id.message).text.toString()
            dialog.findViewById<View>(android.R.id.button1).performClick()
            message
        }
    }

    private fun checkImportedQuestion(
        graph: GraphActivity,
        file: File,
    ) {
        file.writeText(
            """dag { "Prior grade" [exposure,pos="0,0"] T [exposure,pos="1,0"] Y [outcome,pos="1,2"] """ +
                """"Prior grade" -> Y T -> Y }""",
        )
        check("Prior grade and T" in openDagitty(graph, file))
        await("The graph did not regain focus.") { activity.hasWindowFocus() }
        ui {
            check(!view(R.id.analysis).isShown && !view(R.id.transfer).isEnabled)
            check((view(R.id.graph_status) as TextView).text == "Choose the cause. The results appear here.")
            view(R.id.question).performClick()
        }

        fun choose(
            options: List<String>,
            index: Int,
        ) {
            fun menu() =
                WindowInspector
                    .getGlobalWindowViews()
                    .filter { it.hasWindowFocus() }
                    .flatMap { descendants(it) }
                    .filterIsInstance<ListView>()
                    .singleOrNull()
            await("Missing choices $options") { menu()?.getItemAtPosition(0) == options.first() }
            ui {
                val list = checkNotNull(menu())
                check((0 until list.count).map { list.getItemAtPosition(it) } == options)
                list.performItemClick(list.getChildAt(index), index, list.getItemIdAtPosition(index))
            }
        }
        choose(listOf("Choose cause", "Choose outcome"), 0)
        choose(listOf("Prior grade", "T", "Clear"), 1)
        waitForGraph()
        ui {
            check(graph.editor.inputs.cause == 1 && graph.editor.inputs.outcome == 2)
            view(R.id.undo).performClick()
            check(!view(R.id.analysis).isShown)
            view(R.id.undo).performClick()
        }
        waitForGraph()
    }

    private fun checkGraph() {
        val planner = activity
        val monitor = addMonitor(GraphActivity::class.java.name, null, false)
        ui {
            // The planner rejects language suffixes. Opening the graph must not interpret 1f as an SD of 1.
            field("spread").setText("1f")
            check(field("spread").error != null)
            view(R.id.graph).performClick()
        }
        val graph = waitForMonitorWithTimeout(monitor, 15_000) as GraphActivity
        removeMonitor(monitor)
        activity = graph
        waitForGraph()
        val clipboard = targetContext.getSystemService(ClipboardManager::class.java)
        val initial =
            ui {
                check(view(R.id.graph_status).accessibilityLiveRegion == View.ACCESSIBILITY_LIVE_REGION_POLITE)
                val drawing = view(R.id.drawing)
                check("Tutoring to Practice" in drawing.contentDescription.toString())
                check(view(R.id.transfer).isEnabled)
                check(view(R.id.variables).isFocusable && view(R.id.arrows).isFocusable)
                view(R.id.copy_graph).performClick()
                val clip = checkNotNull(clipboard.primaryClip).getItemAt(0)
                check("85.12%" in clip.text.toString() && "132" in checkNotNull(clip.htmlText))
                val original = GraphFile.write(graph.editor.inputs)

                fun drag(end: Int) {
                    val time = SystemClock.uptimeMillis()
                    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, end)) {
                        val y = drawing.dp(if (action == MotionEvent.ACTION_DOWN) 31 else 89).toFloat()
                        val event =
                            MotionEvent.obtain(
                                time,
                                SystemClock.uptimeMillis(),
                                action,
                                drawing.width / 2f,
                                y,
                                0,
                            )
                        drawing.dispatchTouchEvent(event)
                        event.recycle()
                    }
                }
                drag(MotionEvent.ACTION_CANCEL)
                check(!graph.editor.canUndo && !graph.editor.isDragging)
                check(GraphFile.write(graph.editor.inputs) == original)
                drag(MotionEvent.ACTION_UP)
                check(view(R.id.undo).isEnabled && GraphFile.write(graph.editor.inputs) != original)
                view(R.id.undo).performClick()
                check(view(R.id.redo).isEnabled && GraphFile.write(graph.editor.inputs) == original)
                view(R.id.redo).performClick()
                check(GraphFile.write(graph.editor.inputs) != original)
                view(R.id.undo).performClick()
                graph.editor.adjustFor(emptyList())
                graph.refresh()
                check(!view(R.id.analysis).isShown)
                view(R.id.copy_graph).performClick()
                check(clipboard.primaryClip?.getItemAt(0)?.text == clip.text)
                original
            }
        waitForGraph()
        ui {
            check(!view(R.id.transfer).isEnabled)
            check("Bias path" in view(R.id.drawing).contentDescription.toString())
            view(R.id.undo).performClick()
            graph.editor.setMeasured(0, false)
            graph.refresh()
        }
        for (index in 0..1) {
            waitForGraph()
            ui {
                val remedies = view(R.id.remedies) as LinearLayout
                check(!view(R.id.transfer).isEnabled && remedies.childCount == 2)
                remedies.getChildAt(index).performClick()
            }
            waitForGraph()
            ui {
                check(view(R.id.transfer).isEnabled)
                view(R.id.undo).performClick()
            }
        }
        waitForGraph()
        ui { view(R.id.undo).performClick() }
        waitForGraph()
        checkDrawing(graph)
        checkFrontDoor(graph, clipboard)
        val file = File(targetContext.cacheDir, "study.json")
        try {
            ui { graph.document(Uri.fromFile(file), save = true) }
            waitForGraph()
            check(file.readText() == initial)
            ui {
                // A graph file may contain incomplete settings. Never hide the fraction in an invalid count.
                graph.editor.setPlan(150.5, 80.0)
                graph.refresh()
                val settings = (view(R.id.settings) as TextView).text.toString()
                check("150.5" in settings)
                graph.editor.undo()
                graph.editor.rename(0, "Changed")
                graph.refresh()
                val windows = WindowInspector.getGlobalWindowViews()
                graph.document(Uri.fromFile(file), save = false)
                // A modal dialog keeps menus for the old graph closed while the file loads.
                check(WindowInspector.getGlobalWindowViews().any { it !in windows })
            }
            waitForGraph()
            ui { check(GraphFile.write(graph.editor.inputs) == initial) }
            checkImportedQuestion(graph, file)
            file.writeText("dag { T [e] Y [o] T -> Y A B C D E F G H I J K L M }")
            openDagitty(graph, file)
            waitForGraph()
            ui {
                check(graph.editor.inputs.graph.variables.size == 15)
                check("Partial list" in (view(R.id.choices) as TextView).text)
                check("First 100" in (view(R.id.predictions) as TextView).text)
                view(R.id.undo).performClick()
            }
            waitForGraph()
        } finally {
            file.delete()
        }
        setInTouchMode(false)
        ui { check(view(R.id.transfer).requestFocus()) }
        sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)
        activity = planner
        await("The planner did not receive the graph.") { field("size").text.toString() == "150" }
        waitForPlan()
        ui {
            check(field("spread").text.toString() == "10") { "An invalid SD must use the graph default." }
            check(field("gain").text.toString() == "2" && field("gainSd").text.toString() == "1")
            check(field("level").text.toString() == "0.025" && !(control("twoSided") as CheckBox).isChecked)
            val notes = descendants(view(R.id.form)).filterIsInstance<TextView>()
            check(notes.any { "Prior grade, Exam version" in it.text })
            check(!(control("uncertain") as CheckBox).isChecked)
            check(!control("gainSd").isShown)
            checkCharts(3)
            control("uncertain").performClick()
        }
        waitForPlan()
        ui {
            val labels = descendants(view(R.id.output)).filterIsInstance<TextView>().map { it.text.toString() }
            check(labels.toList().containsAll(listOf("85.12%", "132", "230")))
        }
    }

    private fun checkDraft() {
        ui {
            val spinner = view(R.id.design) as Spinner
            check(spinner.count == 4 && spinner.selectedItemPosition == 3)
            field("gainSd").setText("2.75")
            control("uncertain").performClick()
            spinner.setSelection(2)
        }
        await("The one-group study did not open.") {
            label("size").text == "People" &&
                descendants(view(R.id.form)).filterIsInstance<TextView>().none { "Prior grade" in it.text }
        }
        ui {
            check(!control("gainSd").isShown)
            check(field("gainSd").text.toString() == "2.75")
            field("size").setText("")
            check(!view(R.id.copy).isShown)
        }
        val monitor = addMonitor(MainActivity::class.java.name, null, false)
        ui { activity.recreate() }
        activity = checkNotNull(waitForMonitorWithTimeout(monitor, 15_000))
        removeMonitor(monitor)
        waitForIdleSync()
        ui {
            val spinner = view(R.id.design) as Spinner
            check(spinner.count == 4 && spinner.selectedItemPosition == 2)
            check(field("size").text.isEmpty() && !view(R.id.copy).isShown)
            check(!control("gainSd").isShown)
            spinner.setSelection(3)
        }
        await("The regression did not keep its adjustments.") {
            descendants(view(R.id.form)).filterIsInstance<TextView>().any { "Prior grade, Exam version" in it.text }
        }
        ui {
            check(field("size").text.isEmpty())
            control("uncertain").performClick()
            check(field("gainSd").text.toString() == "2.75")
            field("size").setText("150")
        }
        waitForPlan()
    }

    // Exercise controls the built-in studies do not need yet, using the same Android renderer.
    private fun checkExtraFields() {
        val changes = mutableMapOf<String, String>()
        ui {
            val column = view(R.id.form) as LinearLayout
            column.removeAllViews()
            val renderer = StudyFormView(column) { key, text -> changes[key] = text }
            val items =
                listOf(
                    FormField("method", "Method", FieldType.CHOICE, listOf("A", "B")),
                    FormField("sizes", "Sizes", FieldType.LIST),
                    FormTable("Scores", listOf("SD"), listOf("Reading" to listOf(FormField("reading", "Reading")))),
                )
            val fields = mapOf("method" to "A", "sizes" to "50, 70", "reading" to "10")
            val extra =
                object : StudyInputs by StudyDesign.example() {
                    override val form =
                        StudyForm(listOf(FormSection("Example", items)), fields) { _, _ -> error("Unused") }
                }
            renderer.show(extra)
            check(label("reading").text == "Reading SD")
            check(label("reading").labelFor == field("reading").id)
            field("sizes").setText("50, 70, 90")
            field("reading").setText("30")
            (control("method") as Spinner).setSelection(1)
        }
        await("Choice did not update.") { changes["method"] == "B" }
        ui {
            check(changes["sizes"] == "50, 70, 90" && changes["reading"] == "30")
            checkModuleFields()
        }
        await("Could not leave a study with an empty form.") {
            (view(R.id.design) as Spinner).selectedItemPosition == 0 &&
                descendants(view(R.id.form)).any { it.tag == "size" }
        }
    }

    // The field IDs from the .NET module review, plus one that looks like an Android label.
    private fun checkModuleFields() {
        val column = view(R.id.form) as LinearLayout
        column.removeAllViews()
        val renderer = StudyFormView(column) { _, _ -> error("Rendering a label must not edit a field.") }
        val values = mapOf("label:Size" to "17", "Size" to "0", "Size problem" to "2", "kind" to "3")

        fun inputs(
            sections: List<FormSection>,
            errors: Map<String, String> = emptyMap(),
        ) = object : StudyInputs by StudyDesign.example() {
            override val form = StudyForm(sections, values) { _, _ -> error("Unused") }
            override val problems = errors
        }

        fun sections(label: String) =
            listOf(
                FormSection(
                    "",
                    listOf(
                        FormField("label:Size", "Age"),
                        FormRow(listOf(FormField("Size", label), FormField("Size problem", "Count"))),
                        FormField("kind", "Kind"),
                    ),
                ),
            )

        renderer.show(inputs(sections("People")))
        val controls = values.keys.associateWith(::field)
        val sizeLabel = label("Size")
        renderer.show(inputs(sections("Pairs"), mapOf("Size" to "Too few pairs.")))
        check(sizeLabel.text == "Pairs")
        check(field("Size").error.toString() == "Too few pairs.")
        for ((key, editor) in controls) {
            check(editor === field(key))
            check(editor.text.toString() == values.getValue(key))
        }

        renderer.show(inputs(emptyList()))
        check(column.childCount == 0)
        val selector = view(R.id.design) as Spinner
        check(selector.isShown && selector.isEnabled && selector.selectedItemPosition != 0)
        selector.setSelection(0)
    }

    private fun checkFrontDoor(
        graph: GraphActivity,
        clipboard: ClipboardManager,
    ) {
        val text = "dag { T [e] Y [o] U [latent] U -> { T Y } T -> M -> Y }"
        ui {
            graph.editor.replaceStudy(GraphFile.read(text).inputs)
            graph.refresh()
        }
        waitForGraph()
        ui {
            val labels = descendants(view(R.id.graph_summary)).filterIsInstance<TextView>()
            check(labels.any { it.isAccessibilityHeading && it.text == "Front-door analysis" })
            val summary = labels.joinToString { it.text }
            check("Predict M from T." in summary && "Predict Y from T and M." in summary && "0.04 SD" in summary)
            check("Power" !in summary && !view(R.id.transfer).isEnabled)
            view(R.id.copy_graph).performClick()
            val clip = checkNotNull(clipboard.primaryClip).getItemAt(0)
            check("Front-door analysis" in clip.text.toString() && "Y ~ T + M" in checkNotNull(clip.htmlText))
            val remedies = descendants(view(R.id.remedies)).filterIsInstance<Button>()
            check(remedies.count() == 2)
            remedies.first().performClick()
        }
        waitForGraph()
        ui {
            check(view(R.id.transfer).isEnabled)
            val labels = descendants(view(R.id.graph_summary)).filterIsInstance<TextView>()
            check(labels.none { it.text == "Front-door analysis" })
            graph.editor.undo()
            graph.editor.undo()
            graph.refresh()
        }
        waitForGraph()
    }

    private fun checkDrawing(activity: GraphActivity) {
        val editor = activity.editor
        val view = ui { view(R.id.drawing) as GraphView }
        val original = ui { editor.inputs }
        val chain = (0..14).joinToString(" -> ") { "V$it" }
        ui {
            editor.replaceStudy(GraphFile.read("dag { V0 [e] V14 [o] $chain }").inputs)
            activity.refresh()
        }
        waitForGraph()
        val height =
            ui {
                check(view.drawing.arrows.size == 14 && view.height > view.dp(1000))
                editor.select(GraphSelection.Arrow(7, 8))
                editor.deleteSelection()
                activity.refresh()
                view.height
            }
        waitForGraph()
        ui {
            check(view.height == height && view.drawing.arrows.size == 13)
            editor.undo()
            editor.undo()
            check(editor.inputs === original)
            val variables =
                listOf(
                    GraphVariable(0, "A", x = 0.0, y = 0.0),
                    GraphVariable(1, "B", x = 144.0 / 312, y = 0.0),
                    GraphVariable(2, "C", x = 0.45, y = 0.2),
                )
            editor.replaceStudy(CausalInputs(CausalGraph(variables, listOf(GraphArrow(0, 1, 0.3))), 0, 1))
            activity.refresh()
        }
        waitForGraph()

        fun touch(
            action: Int,
            x: Float,
            y: Float,
        ) {
            val now = SystemClock.uptimeMillis()
            val scale = view.resources.displayMetrics.density
            val event = MotionEvent.obtain(now, now, action, x * scale, y * scale, 0)
            view.dispatchTouchEvent(event)
            event.recycle()
        }
        ui {
            val label =
                view.drawing.arrows
                    .single()
                    .label
            touch(MotionEvent.ACTION_DOWN, label.x, label.y)
            touch(MotionEvent.ACTION_UP, label.x, label.y)
            check(editor.selection == GraphSelection.Arrow(0, 1))
        }
        // Back can reach the graph before the arrow menu takes focus.
        await("The arrow menu did not open.") {
            WindowInspector.getGlobalWindowViews().any {
                it.hasWindowFocus() && it.findViewById<View>(android.R.id.button2)?.isShown == true
            }
        }
        ui {
            val menu = WindowInspector.getGlobalWindowViews().single { it.hasWindowFocus() }
            menu.findViewById<View>(android.R.id.button2).performClick()
        }
        waitForGraph()
        ui {
            val arrow = view.drawing.arrows.single()
            val target = view.drawing.boxes.getValue(2)

            fun drag(
                x: Float,
                finish: Int,
            ) {
                touch(MotionEvent.ACTION_DOWN, x, arrow.startY)
                touch(MotionEvent.ACTION_MOVE, target.x, target.y)
                touch(finish, target.x, target.y)
            }
            drag(arrow.startX, MotionEvent.ACTION_CANCEL)
            check(
                editor.inputs.graph.arrows
                    .single() == GraphArrow(0, 1, 0.3),
            )
            drag(arrow.startX, MotionEvent.ACTION_UP)
            check(
                editor.inputs.graph.arrows
                    .single() == GraphArrow(2, 1, 0.3),
            )
            editor.undo()
            drag(arrow.tipX, MotionEvent.ACTION_UP)
            check(
                editor.inputs.graph.arrows
                    .single() == GraphArrow(0, 2, 0.3),
            )
            editor.undo()
            editor.undo()
            check(editor.inputs === original)
            activity.refresh()
        }
        waitForGraph()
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
