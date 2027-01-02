package com.axiotypic.studydesigner

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.axiotypic.studydesigner.causal.CausalAnalyst
import com.axiotypic.studydesigner.causal.CausalInputs
import com.axiotypic.studydesigner.causal.GraphEditor
import com.axiotypic.studydesigner.causal.GraphException
import com.axiotypic.studydesigner.causal.GraphFile
import com.axiotypic.studydesigner.causal.GraphPage
import com.axiotypic.studydesigner.causal.OpenedGraph
import com.axiotypic.studydesigner.causal.toPlan
import com.axiotypic.studydesigner.causal.tutoringStudy

class GraphActivity : Activity() {
    private val analyst = CausalAnalyst()
    private val jobs =
        LatestCalculation<CausalInputs, GraphPage>({ runOnUiThread(it) }) {
            GraphPage(analyst.analyze(it))
        }
    private val documents = LatestCalculation<() -> OpenedGraph?, OpenedGraph?>({ runOnUiThread(it) }) { it() }
    private var opening: AlertDialog? = null
    internal lateinit var editor: GraphEditor
        private set
    private lateinit var controls: GraphControls
    private lateinit var drawing: GraphView
    private lateinit var status: TextView
    private lateinit var results: LinearLayout
    private var transfer: RegressionInputs? = null

    private fun button(id: Int) = findViewById<Button>(id)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.graph)
        val saved = savedInstanceState?.getString(GRAPH_FILE) ?: intent.getStringExtra(GRAPH_FILE)
        editor = lastNonConfigurationInstance as? GraphEditor
            ?: GraphEditor(saved?.let { GraphFile.read(it).inputs } ?: tutoringStudy())
        controls = GraphControls(this, editor, ::refresh)
        drawing = findViewById(R.id.drawing)
        drawing.editor = editor
        drawing.edit = controls::edit
        drawing.reconnect = controls::reconnect
        drawing.changed = ::refresh
        results = findViewById(R.id.analysis)
        status = findViewById(R.id.graph_status)
        button(R.id.back_plan).setOnClickListener { finish() }
        button(R.id.files).setOnClickListener { files() }
        button(R.id.question).setOnClickListener { controls.question() }
        button(R.id.variables).setOnClickListener { controls.variables() }
        button(R.id.arrows).setOnClickListener { controls.arrows() }
        button(R.id.adjust).setOnClickListener { controls.adjustments() }
        button(R.id.settings).setOnClickListener { controls.settings() }
        button(R.id.undo).setOnClickListener {
            editor.undo()
            refresh()
        }
        button(R.id.redo).setOnClickListener {
            editor.redo()
            refresh()
        }
        button(R.id.arrange).setOnClickListener {
            editor.arrange()
            refresh()
        }
        button(R.id.transfer).setOnClickListener {
            transfer = jobs.current?.plan() ?: return@setOnClickListener
            finish()
        }
        button(R.id.choices).setOnClickListener { jobs.current?.let(::compare) }
        button(R.id.predictions).setOnClickListener {
            jobs.current?.let { page -> controls.choose(page.predictionCount, page.predictions) {} }
        }
        button(R.id.copy_graph).setOnClickListener { jobs.current?.let(::copyReport) }
        button(R.id.graph_code).setOnClickListener {
            jobs.current?.let { page -> showCode(page.code()) { jobs.current === page } }
        }
        refresh()
    }

    private fun GraphPage.plan() = analysis.toPlan(intent.getDoubleExtra(SCORE_SD, 10.0))

    internal fun refresh() {
        val input = editor.inputs
        val graph = input.graph
        val cause = input.cause?.let { graph[it].name } ?: "Choose cause"
        val outcome = input.outcome?.let { graph[it].name } ?: "Choose outcome"
        button(R.id.question).text = getString(R.string.graph_question, cause, outcome)
        button(R.id.question).contentDescription = "Edit question. Cause $cause. Outcome $outcome."
        button(R.id.undo).isEnabled = editor.canUndo
        button(R.id.redo).isEnabled = editor.canRedo
        button(R.id.arrows).isEnabled = graph.variables.size >= 2
        button(R.id.settings).text =
            getString(
                R.string.graph_settings,
                input.people?.let(::entered) ?: "?",
                input.targetPercent?.let(::entered) ?: "?",
            )
        drawing.requestLayout()
        drawing.analysis = null
        drawing.contentDescription =
            "${graph.variables.size} variables and ${graph.arrows.size} arrows. Use the lists below to edit."
        results.visibility = View.GONE
        button(R.id.transfer).isEnabled = false
        if (input.problems.isNotEmpty()) {
            jobs.cancel()
            status.text =
                when {
                    graph.variables.isEmpty() -> {
                        getString(R.string.empty_graph)
                    }

                    input.cause == null && input.outcome == null -> {
                        "Choose the cause and the outcome. The results appear here."
                    }

                    input.cause == null -> {
                        "Choose the cause. The results appear here."
                    }

                    input.outcome == null -> {
                        "Choose the outcome. The results appear here."
                    }

                    else -> {
                        "Check the following fields. " +
                            input.problems.joinToString {
                                when (it) {
                                    "cause", "outcome" -> "Measured $it"
                                    "targetPercent" -> "Target power"
                                    else -> "Number of people"
                                }
                            }
                    }
                }
            return
        }
        status.setText(R.string.graph_busy)
        val start = SystemClock.elapsedRealtime()
        jobs.submit(input) { result ->
            result.onFailure { status.setText(R.string.graph_error) }.onSuccess {
                show(it)
                val ms = SystemClock.elapsedRealtime() - start
                Log.i("StudyDesigner", "Graph ready (${graph.variables.size} variables) in $ms ms")
            }
        }
    }

    private fun show(page: GraphPage) {
        val answer = page.analysis
        drawing.analysis = answer
        val graph = answer.inputs.graph
        drawing.contentDescription =
            buildString {
                append("Cause ${page.cause}. Outcome ${page.outcome}. ")
                for (a in graph.arrows) {
                    val effect = a in answer.effectArrows
                    val bias = answer.mainFault?.arrows?.contains(a) == true
                    if (effect || bias) {
                        append(if (bias) "Bias path. " else "Effect path. ")
                        append("${graph[a.from].name} to ${graph[a.to].name}. ")
                    }
                }
                append("Use Variables or Arrows to review and edit the graph.")
            }
        status.text = getString(R.string.graph_adjusted, page.adjusted)
        findViewById<LinearLayout>(R.id.graph_summary).apply {
            removeAllViews()
            val guide = page.frontDoor
            if (guide != null) {
                label("Front-door analysis", 22, mint, true).isAccessibilityHeading = true
                label(page.notice, 15, Color.WHITE, top = 8)
                label(guide.result, 17, mint, true, top = 12)
                guide.rows.forEachIndexed { index, row ->
                    label("${index + 1}. ${row.instruction}", 16, Color.WHITE, true, top = 12)
                    val several = guide.rows.size > 2 && index == guide.rows.lastIndex
                    val term = if (several) "coefficients" else "coefficient"
                    label("Keep the $term for ${row.keep}", 15, mint, top = 2)
                }
                label(guide.method, 15, Color.WHITE, top = 12)
                label(guide.assumptions, 15, Color.WHITE, top = 8)
            } else if (page.effect != null) {
                label("Power ${page.power}", 24, mint, true)
                label("People for ${page.target} power", 15, Color.WHITE, top = 6)
                label(page.size, 22, mint, true)
                label("Total effect ${page.effect} SD\nEstimate ${page.estimate} SD", 16, Color.WHITE, top = 8)
            }
            if (guide == null) {
                label(page.notice, 15, Color.WHITE, top = 8)
                label("One-sided test at 0.025", 14, mint, top = 8)
            }
        }
        findViewById<LinearLayout>(R.id.remedies).apply {
            removeAllViews()
            if (page.frontDoor != null && page.remedies.isNotEmpty()) {
                label("Other ways to answer the question", 17, bold = true, top = 14).isAccessibilityHeading = true
            }
            page.remedies.forEachIndexed { index, title ->
                addView(
                    Button(context).apply {
                        isAllCaps = false
                        text = title
                        setOnClickListener {
                            if (jobs.current === page) {
                                editor.replaceStudy(answer.remedies[index].inputs)
                                refresh()
                                button(R.id.adjust).requestFocus()
                            }
                        }
                    },
                )
            }
        }
        button(R.id.transfer).isEnabled = page.plan() != null
        button(R.id.transfer).alpha = if (button(R.id.transfer).isEnabled) 1f else 0.5f
        button(R.id.choices).text = getString(R.string.graph_compare, page.comparison)
        button(R.id.predictions).text = page.predictionCount
        button(R.id.predictions).isEnabled = page.predictions.isNotEmpty()
        results.visibility = View.VISIBLE
    }

    private fun compare(page: GraphPage) {
        val rows =
            page.choices.map { (adjust, estimate, power, size, reason) ->
                "Adjust for $adjust\nEstimate $estimate SD. Power $power.\nPeople $size. $reason"
            }
        controls.choose("Select an adjustment", rows) {
            if (jobs.current === page) {
                editor.adjustFor(page.analysis.choices[it].adjusted)
                refresh()
                button(R.id.adjust).requestFocus()
            }
        }
    }

    private fun copyReport(page: GraphPage) {
        val report = page.report()
        // Leave room for the rest of the Binder transaction. Clipboard strings use UTF-16.
        if (report.markdown.length + report.html.length > 400_000) {
            Toast.makeText(this, R.string.graph_report_limit, Toast.LENGTH_LONG).show()
        } else {
            copy(ClipData.newHtmlText(getString(R.string.graph), report.markdown, report.html))
        }
    }

    private fun files() {
        controls.choose("Graph file", listOf("Open JSON or DAGitty", "Save JSON", "Tutoring example", "New graph")) {
            when (it) {
                0 -> {
                    startActivityForResult(
                        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "*/*"
                        },
                        OPEN,
                    )
                }

                1 -> {
                    startActivityForResult(
                        Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "application/json"
                            putExtra(Intent.EXTRA_TITLE, "study.json")
                        },
                        SAVE,
                    )
                }

                else -> {
                    editor.replaceStudy(if (it == 2) tutoringStudy() else CausalInputs())
                    refresh()
                }
            }
        }
    }

    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
    ) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode == RESULT_OK && (requestCode == OPEN || requestCode == SAVE)) {
            document(uri, requestCode == SAVE)
        }
    }

    internal fun document(
        uri: Uri,
        save: Boolean,
    ) {
        val study = editor.inputs
        button(R.id.files).isEnabled = false
        if (!save) {
            // Menus and drag gestures refer to the old graph until the new one replaces it.
            opening =
                AlertDialog
                    .Builder(this)
                    .setMessage(R.string.file_opening)
                    .setNegativeButton(android.R.string.cancel) { dialog, _ -> dialog.cancel() }
                    .setOnCancelListener {
                        documents.cancel()
                        opening = null
                        button(R.id.files).isEnabled = true
                    }.show()
        }
        documents.submit({
            if (save) {
                checkNotNull(contentResolver.openOutputStream(uri, "wt")).use {
                    it.write(GraphFile.write(study).encodeToByteArray())
                }
                null
            } else {
                checkNotNull(contentResolver.openInputStream(uri)).use {
                    val bytes = ByteArray(GraphFile.MAX_BYTES + 1)
                    var count = 0
                    while (count < bytes.size) {
                        val n = it.read(bytes, count, bytes.size - count)
                        if (n < 0) break
                        count += n
                    }
                    GraphFile.read(bytes.copyOf(count))
                }
            }
        }) { result ->
            opening?.dismiss()
            opening = null
            button(R.id.files).isEnabled = true
            result
                .onSuccess {
                    if (it == null) {
                        Toast.makeText(this, R.string.file_saved, Toast.LENGTH_SHORT).show()
                    } else if (editor.inputs === study) {
                        editor.replaceStudy(it.inputs)
                        refresh()
                        // The list of choices can be too long for an Android toast.
                        it.note?.let { note ->
                            opening =
                                AlertDialog
                                    .Builder(this)
                                    .setMessage(note)
                                    .setPositiveButton(android.R.string.ok, null)
                                    .setOnDismissListener { opening = null }
                                    .show()
                        }
                    }
                }.onFailure {
                    val error = (it as? GraphException)?.message ?: getString(R.string.file_error)
                    Toast.makeText(this, error, Toast.LENGTH_LONG).show()
                }
        }
    }

    override fun onPause() {
        drawing.cancelDrag()
        super.onPause()
    }

    override fun onRetainNonConfigurationInstance() = editor

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(GRAPH_FILE, GraphFile.write(editor.inputs))
    }

    override fun finish() {
        val data = Intent().putExtra(GRAPH_FILE, GraphFile.write(editor.inputs))
        transfer?.let { data.putExtra(REGRESSION_PLAN, it.bundle()) }
        setResult(RESULT_OK, data)
        super.finish()
    }

    override fun onDestroy() {
        opening?.dismiss()
        jobs.close()
        documents.close()
        super.onDestroy()
    }

    private companion object {
        const val OPEN = 1
        const val SAVE = 2
    }
}
