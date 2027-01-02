package com.axiotypic.studydesigner

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView

class MainActivity : Activity() {
    private var graphFile: String? = null
    private var transferred: RegressionInputs? = null
    private val jobs = LatestCalculation({ runOnUiThread(it) }, StudyPlanner()::calculate)
    private lateinit var design: Spinner
    private lateinit var form: StudyFormView
    private lateinit var status: TextView
    private lateinit var output: LinearLayout
    private var draft = StudyDraft()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.plan)
        graphFile = savedInstanceState?.getString(GRAPH_FILE)
        transferred = savedInstanceState?.getBundle(REGRESSION_PLAN)?.plan()
        design = findViewById(R.id.design)
        status = findViewById(R.id.status)
        output = findViewById(R.id.output)
        form = StudyFormView(findViewById(R.id.form)) { key, value -> show(draft.edit(key, value)) }
        val restored = savedInstanceState?.getBundle(DRAFT)?.restoreDraft(transferred) ?: draft
        show(restored, initial = true)
        design.onItemSelectedListener =
            object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: AdapterView<*>,
                    view: View?,
                    position: Int,
                    id: Long,
                ) {
                    if (position == design.selectedItemPosition) show(draft.choose(draft.kinds[position]))
                }

                override fun onNothingSelected(parent: AdapterView<*>) = Unit
            }

        findViewById<Button>(R.id.example).setOnClickListener { show(draft.open(StudyDesign.example())) }
        findViewById<Button>(R.id.graph).setOnClickListener {
            val request =
                Intent(this, GraphActivity::class.java)
                    .putExtra(GRAPH_FILE, graphFile)
                    .putExtra(SCORE_SD, draft.shared.test.outcomeSd)
            startActivityForResult(request, OPEN_GRAPH)
        }
        findViewById<Button>(R.id.counts).setOnClickListener {
            startActivity(Intent(this, SummaryActivity::class.java))
        }
        findViewById<Button>(R.id.copy).setOnClickListener {
            val report = jobs.current?.report ?: return@setOnClickListener
            copy(ClipData.newHtmlText(getString(R.string.power), report.markdown, report.html))
        }
        findViewById<Button>(R.id.show_code).setOnClickListener {
            jobs.current?.let { plan -> showCode(plan.code) { jobs.current === plan } }
        }
        findViewById<Button>(R.id.licenses).setOnClickListener { showLicenses() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(GRAPH_FILE, graphFile)
        outState.putBundle(REGRESSION_PLAN, transferred?.bundle())
        outState.putBundle(DRAFT, draft.bundle())
        super.onSaveInstanceState(outState)
    }

    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
    ) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != OPEN_GRAPH || resultCode != RESULT_OK || data == null) return
        graphFile = data.getStringExtra(GRAPH_FILE)
        val form = data.getBundleExtra(REGRESSION_PLAN)?.plan() ?: return
        transferred = form
        val previous = draft.shared.test
        val fields =
            form.fields.copy(
                gainIsUncertain = previous.gainIsUncertain,
                words = previous.words,
                gainThatMatters = previous.gainThatMatters,
                narrowWidth = previous.narrowWidth,
            )
        show(draft.open(form.copy(fields = fields)))
        findViewById<ScrollView>(R.id.scroll).scrollTo(0, 0)
        design.requestFocus()
    }

    private fun show(
        next: StudyDraft,
        initial: Boolean = false,
    ) {
        if (!initial && next === draft) return
        val previous = draft
        draft = next
        if (initial || previous.kinds != next.kinds) {
            design.adapter =
                ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, next.kinds.map { it.title })
        }
        // An edit can arrive before the spinner delivers its pending selection.
        if (initial || previous.inputs.kind != next.inputs.kind || previous.kinds != next.kinds) {
            val position = next.kinds.indexOf(next.inputs.kind)
            if (position != design.selectedItemPosition) design.setSelection(position)
        }
        form.show(next.inputs)
        output.visibility = View.GONE
        status.visibility = View.VISIBLE
        if (next.inputs.problems.isNotEmpty()) {
            jobs.cancel()
            status.text =
                next.inputs.problems.values
                    .joinToString("\n")
            return
        }
        status.setText(R.string.calculating)
        val start = SystemClock.elapsedRealtime()
        jobs.submit(next.inputs) { result ->
            val plan = result.getOrNull()
            if (plan == null) {
                status.setText(R.string.failure)
            } else {
                showResults(plan)
                Log.i("StudyDesigner", "Plan ready in ${SystemClock.elapsedRealtime() - start} ms")
            }
        }
    }

    private fun showResults(plan: StudyPage) {
        status.text = plan.notice
        status.visibility = if (plan.notice == null) View.GONE else View.VISIBLE
        findViewById<LinearLayout>(R.id.summary).showSummary(plan)
        findViewById<LinearLayout>(R.id.plots).showDetails(plan)
        output.visibility = View.VISIBLE
    }

    override fun onDestroy() {
        jobs.close()
        super.onDestroy()
    }
}

private const val DRAFT = "draft"
private const val OPEN_GRAPH = 40
