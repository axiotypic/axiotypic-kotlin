package com.axiotypic.studydesigner

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView

class MainActivity : Activity() {
    private var graphFile: String? = null
    private var transferred: PlanForm? = null
    private val jobs = LatestPlan(dispatch = { runOnUiThread(it) })
    private lateinit var design: Spinner
    private lateinit var uncertain: CheckBox
    private lateinit var twoSided: CheckBox
    private lateinit var fields: Map<Field, EditText>
    private lateinit var status: TextView
    private lateinit var output: LinearLayout
    private var editing = false
    private var previous: PlanForm? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.plan)
        graphFile = savedInstanceState?.getString(GRAPH_FILE)
        transferred = savedInstanceState?.getBundle(REGRESSION_PLAN)?.plan()
        design = findViewById(R.id.design)
        uncertain = findViewById(R.id.uncertain)
        twoSided = findViewById(R.id.two_sided)
        status = findViewById(R.id.status)
        output = findViewById(R.id.output)
        fields =
            mapOf(
                Field.GAIN to findViewById(R.id.gain),
                Field.SIZE to findViewById(R.id.size),
                Field.SPREAD to findViewById(R.id.spread),
                Field.GAIN_SD to findViewById(R.id.gain_sd),
                Field.LEVEL to findViewById(R.id.level),
                Field.TARGET to findViewById(R.id.target),
            )
        design.adapter =
            ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, StudyDesign.entries.map { it.title })
        if (savedInstanceState == null) populate(PlanForm())
        design.onItemSelectedListener =
            object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: AdapterView<*>,
                    view: View?,
                    position: Int,
                    id: Long,
                ) = edit()

                override fun onNothingSelected(parent: AdapterView<*>) = Unit
            }
        val watcher =
            object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int,
                ) = Unit

                override fun onTextChanged(
                    s: CharSequence?,
                    start: Int,
                    before: Int,
                    count: Int,
                ) = Unit

                override fun afterTextChanged(s: Editable?) = edit()
            }
        fields.values.forEach { it.addTextChangedListener(watcher) }
        for (choice in listOf(uncertain, twoSided)) choice.setOnCheckedChangeListener { _, _ -> edit() }

        findViewById<Button>(R.id.example).setOnClickListener { populate(PlanForm(gain = "5")) }
        findViewById<Button>(R.id.graph).setOnClickListener {
            val sd =
                fields
                    .getValue(Field.SPREAD)
                    .text
                    .toString()
                    .replace(',', '.')
                    .toDoubleOrNull()
            val request =
                Intent(this, GraphActivity::class.java)
                    .putExtra(GRAPH_FILE, graphFile)
                    .putExtra(SCORE_SD, sd ?: Double.NaN)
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
            jobs.current?.let { plan ->
                showCode(plan.code) {
                    jobs.current ===
                        plan
                }
            }
        }
        findViewById<Button>(R.id.licenses).setOnClickListener { showLicenses() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(GRAPH_FILE, graphFile)
        outState.putBundle(REGRESSION_PLAN, transferred?.bundle())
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
        populate(form.copy(gainIsUncertain = uncertain.isChecked))
        findViewById<ScrollView>(R.id.scroll).scrollTo(0, 0)
        design.requestFocus()
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        editing = true
        super.onRestoreInstanceState(savedInstanceState)
        editing = false
        edit()
    }

    private fun populate(form: PlanForm) {
        editing = true
        design.setSelection(form.design.ordinal)
        uncertain.isChecked = form.gainIsUncertain
        twoSided.isChecked = form.twoSided
        fields.getValue(Field.GAIN).setText(form.gain)
        fields.getValue(Field.SIZE).setText(form.size)
        fields.getValue(Field.SPREAD).setText(form.spread)
        fields.getValue(Field.GAIN_SD).setText(form.gainSd)
        fields.getValue(Field.LEVEL).setText(form.level)
        fields.getValue(Field.TARGET).setText(form.target)
        editing = false
        edit()
    }

    private fun edit() {
        if (editing) return

        fun value(field: Field) = fields.getValue(field).text.toString()
        val kind = StudyDesign.entries[design.selectedItemPosition]
        val form =
            PlanForm(
                kind,
                value(Field.GAIN),
                value(Field.SPREAD),
                value(Field.GAIN_SD).takeIf { uncertain.isChecked },
                value(Field.SIZE),
                value(Field.LEVEL),
                value(Field.TARGET),
                twoSided.isChecked,
                transferred?.regression.takeIf { kind == StudyDesign.REGRESSION },
            )
        if (form == previous) return
        previous = form
        findViewById<TextView>(R.id.regression).apply {
            visibility = if (kind == StudyDesign.REGRESSION) View.VISIBLE else View.GONE
            text = form.regression?.description ?: getString(R.string.regression_help)
        }
        findViewById<TextView>(R.id.size_label).text = kind.unit
        findViewById<TextView>(R.id.spread_label).text = kind.spreadLabel
        findViewById<View>(R.id.gain_sd_group).visibility = if (uncertain.isChecked) View.VISIBLE else View.GONE
        output.visibility = View.GONE
        status.visibility = View.VISIBLE
        for ((field, input) in fields) {
            input.error = form.problems[field].takeUnless { field == Field.GAIN && form.gain.isEmpty() }
        }
        val inputs = form.inputs()
        if (inputs == null) {
            jobs.cancel()
            status.text = form.problems.values.joinToString("\n")
            return
        }
        status.setText(R.string.calculating)
        val start = SystemClock.elapsedRealtime()
        jobs.submit(inputs) { result ->
            val plan = result.getOrNull()
            if (plan == null) {
                status.setText(R.string.failure)
            } else {
                showResults(plan)
                Log.i("StudyDesigner", "Plan ready in ${SystemClock.elapsedRealtime() - start} ms")
            }
        }
    }

    private fun showResults(plan: StudyPlan) {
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

private const val OPEN_GRAPH = 40
