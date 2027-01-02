package com.axiotypic.studydesigner

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.axiotypic.studydesigner.causal.GraphArrow
import com.axiotypic.studydesigner.causal.GraphEditor
import com.axiotypic.studydesigner.causal.GraphException
import com.axiotypic.studydesigner.causal.GraphSelection
import com.axiotypic.studydesigner.causal.GraphVariable

/** All graph operations are available through named controls, including moving a variable. */
internal class GraphControls(
    private val activity: Activity,
    private val editor: GraphEditor,
    private val changed: () -> Unit,
) {
    private val study get() = editor.inputs
    private val graph get() = study.graph

    private fun name(id: Int) = graph[id].name

    private fun variable(v: GraphVariable) = v.name + if (v.isMeasured) "" else " (unmeasured)"

    private fun arrow(a: GraphArrow) = "${name(a.from)} to ${name(a.to)}   ${a.effect}"

    fun choose(
        title: String,
        options: List<String>,
        action: (Int) -> Unit,
    ) {
        AlertDialog
            .Builder(activity)
            .setTitle(title)
            .setAdapter(ArrayAdapter(activity, R.layout.graph_option, options)) { _, i -> action(i) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun change(action: GraphEditor.() -> Unit) {
        try {
            editor.action()
            changed()
        } catch (e: GraphException) {
            AlertDialog
                .Builder(activity)
                .setMessage(e.message)
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
    }

    fun question() {
        choose("Study question", listOf("Choose cause", "Choose outcome")) { role ->
            val options = graph.variables.filter { it.isMeasured }
            choose(if (role == 0) "Cause" else "Outcome", options.map(::variable) + "Clear") {
                val id = options.getOrNull(it)?.id
                change { if (role == 0) setCause(id) else setOutcome(id) }
            }
        }
    }

    fun adjustments() {
        val options = graph.variables.filter { it.isMeasured && it.id != study.cause && it.id != study.outcome }
        val selected = BooleanArray(options.size) { options[it].id in study.adjusted }
        val dialog = AlertDialog.Builder(activity).setTitle("Adjust for")
        if (options.isEmpty()) {
            dialog.setMessage("No other measured variables.")
        } else {
            dialog.setMultiChoiceItems(options.map(::variable).toTypedArray(), selected) { _, i, checked ->
                selected[i] = checked
            }
        }
        dialog
            .setPositiveButton("Apply") { _, _ ->
                change { adjustFor(options.filterIndexed { i, _ -> selected[i] }.map { it.id }) }
            }.setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun form(
        title: String,
        vararg fields: Pair<String, String>,
        numeric: Boolean = true,
        apply: (List<String>) -> Unit,
    ) {
        val column =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(12), dp(20), 0)
            }
        val edits =
            fields.map { (label, value) ->
                val input =
                    EditText(activity).apply {
                        id = View.generateViewId()
                        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                        if (numeric) {
                            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or
                                InputType.TYPE_NUMBER_FLAG_SIGNED
                        }
                        setSingleLine()
                        setText(value)
                        setSelectAllOnFocus(true)
                    }
                column.addView(
                    TextView(activity).apply {
                        text = label
                        labelFor = input.id
                    },
                )
                column.addView(input, LinearLayout.LayoutParams(-1, -2))
                input
            }
        val error = TextView(activity).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        column.addView(error)
        val dialog =
            AlertDialog
                .Builder(activity)
                .setTitle(title)
                .setView(ScrollView(activity).apply { addView(column) })
                .setPositiveButton("Apply", null)
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            try {
                apply(edits.map { it.text.toString() })
                dialog.dismiss()
                changed()
            } catch (e: IllegalArgumentException) {
                error.text = e.message
            }
        }
        edits.first().requestFocus()
    }

    private fun String.number(): Double =
        replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
            ?: throw IllegalArgumentException("Enter a number in each field.")

    fun settings() {
        form(
            "Study settings",
            "People" to (study.people?.let(::entered) ?: ""),
            "Target power (%)" to (study.targetPercent?.let(::entered) ?: ""),
        ) {
            val n = it[0].trim().toIntOrNull()
            val target = it[1].number()
            require(n != null && n in 20..100_000) { "Enter a whole number from 20 to 100000 without separators." }
            require(target > 2.5 && target <= 99.9) { "Enter a target above 2.5% and up to 99.9%." }
            editor.setPlan(n.toDouble(), target)
        }
    }

    fun variables() {
        val options = graph.variables.map(::variable)
        choose("Variables", if (graph.hasSpace) listOf("Add variable") + options else options) { place ->
            val index = if (graph.hasSpace) place - 1 else place
            if (index < 0) {
                val id = editor.addVariable()
                changed()
                edit(GraphSelection.Variable(id))
            } else {
                edit(GraphSelection.Variable(graph.variables[index].id))
            }
        }
    }

    fun arrows() {
        choose("Effects in standard deviations", listOf("Add arrow") + graph.arrows.map(::arrow)) { index ->
            if (index == 0) {
                endpoints { from, to ->
                    form("Add arrow", "Effect (SD)" to GraphArrow.DEFAULT_EFFECT.toString()) {
                        editor.addArrow(from, to, it.single().number())
                    }
                }
            } else {
                val a = graph.arrows[index - 1]
                edit(GraphSelection.Arrow(a.from, a.to))
            }
        }
    }

    private fun endpoints(accept: (Int, Int) -> Unit) {
        choose("From", graph.variables.map(::variable)) { i ->
            val from = graph.variables[i]
            val others = graph.variables.filterNot { it.id == from.id }
            choose("To", others.map(::variable)) { j -> accept(from.id, others[j].id) }
        }
    }

    fun edit(part: GraphSelection) {
        editor.select(part)
        activity.findViewById<GraphView>(R.id.drawing).invalidate()
        when (part) {
            GraphSelection.None -> Unit
            is GraphSelection.Variable -> editVariable(graph[part.id])
            is GraphSelection.Arrow -> editArrow(graph.arrow(part.from, part.to))
        }
    }

    private fun editVariable(v: GraphVariable) {
        val id = v.id
        val measure = if (v.isMeasured) "Mark unmeasured" else "Mark measured"
        val actions = listOf("Rename", "Move", measure, "Use as cause", "Use as outcome", "Delete variable")
        choose(v.name, actions) { index ->
            when (index) {
                0 -> {
                    form("Rename", "Name" to v.name, numeric = false) { editor.rename(id, it.single()) }
                }

                1 -> {
                    form("Move", "From left (%)" to entered(v.x * 100), "From top (%)" to entered(v.y * 100)) {
                        val x = it[0].number()
                        val y = it[1].number()
                        require(x in 0.0..100.0 && y in 0.0..100.0) { "Both positions must be from 0 to 100." }
                        editor.move(id, x / 100, y / 100)
                    }
                }

                2 -> {
                    change { setMeasured(id, !v.isMeasured) }
                }

                3 -> {
                    change { setCause(id) }
                }

                4 -> {
                    change { setOutcome(id) }
                }

                5 -> {
                    change { deleteSelection() }
                }
            }
        }
    }

    fun reconnect(
        arrow: GraphSelection.Arrow,
        endpoint: Int,
        id: Int,
    ) {
        change {
            if (endpoint == arrow.from) {
                reconnect(arrow.from, arrow.to, newFrom = id)
            } else {
                reconnect(arrow.from, arrow.to, newTo = id)
            }
        }
    }

    private fun editArrow(a: GraphArrow) {
        choose(arrow(a), listOf("Change effect", "Reconnect", "Reverse", "Delete arrow")) { index ->
            when (index) {
                0 -> {
                    form("Change effect", "Effect (SD)" to entered(a.effect)) {
                        editor.setEffect(a.from, a.to, it.single().number())
                    }
                }

                1 -> {
                    endpoints { from, to -> change { reconnect(a.from, a.to, from, to) } }
                }

                2 -> {
                    change { reverse(a.from, a.to) }
                }

                3 -> {
                    change { deleteSelection() }
                }
            }
        }
    }
}
