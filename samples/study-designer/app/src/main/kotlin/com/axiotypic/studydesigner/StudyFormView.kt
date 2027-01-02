package com.axiotypic.studydesigner

import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView

/** Keep existing editors during typing. Only a change of layout needs new views. */
class StudyFormView(
    private val column: LinearLayout,
    private val edited: (String, String) -> Unit,
) {
    // Modules may use any string as a field key, including one that looks like a label.
    private data class LabelTag(
        val key: String,
    )

    private val inflater = LayoutInflater.from(column.context)
    private var layout: List<FormSection> = emptyList()
    private val bindings = mutableListOf<(StudyForm, Map<String, String>) -> Unit>()
    private val numbers = mutableListOf<EditText>()
    private var binding = false

    init {
        // The draft restores all studies together, including fields that are currently hidden.
        column.isSaveFromParentEnabled = false
    }

    // A design change can arrive between two key events. Keep the same editor if
    // only the prompts in its row changed, or Android can drop the next key.
    private fun reuseRows(sections: List<FormSection>): Boolean {
        if (layout == sections) return true
        if (layout.size != sections.size) return false
        for ((old, next) in layout.zip(sections)) {
            if (old.title != next.title || old.items.size != next.items.size) return false
            for ((before, after) in old.items.zip(next.items)) {
                if (before == after) continue
                if (before !is FormRow || after !is FormRow || before.fields.size != after.fields.size) return false
                for ((a, b) in before.fields.zip(after.fields)) {
                    if (a.copy(label = b.label) != b) return false
                }
            }
        }
        layout = sections
        for (row in sections.flatMap { it.items }.filterIsInstance<FormRow>()) {
            for (field in row.fields) {
                val key: Any = if (field.type == FieldType.SWITCH) field.key else LabelTag(field.key)
                column.findViewWithTag<TextView>(key).text = field.label
            }
        }
        return true
    }

    fun show(inputs: StudyInputs) {
        val form = inputs.form
        val rebuild = !reuseRows(form.sections)
        val focused = if (rebuild) column.findFocus() else null
        val key = focused?.tag
        val cursor = (focused as? EditText)?.selectionStart
        binding = true
        try {
            if (rebuild) {
                column.removeAllViews()
                bindings.clear()
                numbers.clear()
                layout = form.sections
                for (section in layout) {
                    if (section.title.isNotEmpty()) heading(section.title)
                    for (item in section.items) {
                        when (item) {
                            is FormNote -> {
                                note(item.text)
                            }

                            is FormField -> {
                                column.addField(item)
                            }

                            is FormRow -> {
                                row(item.fields)
                            }

                            is FormTable -> {
                                heading(item.title)
                                for ((name, fields) in item.rows) {
                                    row(fields.zip(item.columns) { field, label -> field.copy(label = "$name $label") })
                                }
                            }
                        }
                    }
                }
            }
            bindings.forEach { it(form, inputs.problems) }
            if (key != null) {
                val replacement = column.findViewWithTag<View>(key)
                replacement?.requestFocus()
                if (replacement is EditText && cursor != null) {
                    replacement.setSelection(cursor.coerceIn(0, replacement.length()))
                }
            }
            val last = numbers.lastOrNull { (it.parent as View).visibility == View.VISIBLE }
            for (editor in numbers) {
                editor.imeOptions = if (editor === last) EditorInfo.IME_ACTION_DONE else EditorInfo.IME_ACTION_NEXT
            }
        } finally {
            binding = false
        }
    }

    private fun heading(title: String) {
        column.label(title, 18, bold = true, top = 12).isAccessibilityHeading = true
    }

    private fun note(text: String) {
        val label = inflater.inflate(R.layout.form_note, column, false) as TextView
        label.text = text
        if (column.childCount > 0) {
            label.textSize = 14f
            (label.layoutParams as LinearLayout.LayoutParams).topMargin = column.dp(8)
        }
        column.addView(label)
    }

    private fun row(fields: List<FormField>) {
        val row = LinearLayout(column.context)
        row.gravity = Gravity.CENTER_VERTICAL
        column.addView(row, LinearLayout.LayoutParams(-1, -2))
        fields.forEachIndexed { index, field ->
            row.addField(field)
            row.getChildAt(index).layoutParams =
                LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (index > 0) marginStart = row.dp(12)
                }
        }
    }

    private fun LinearLayout.addField(field: FormField) {
        val resource =
            when (field.type) {
                FieldType.SWITCH -> R.layout.form_switch
                FieldType.CHOICE -> R.layout.form_choice
                else -> R.layout.form_number
            }
        val group = inflater.inflate(resource, this, false)
        addView(group)
        val input =
            if (group is CheckBox) {
                group.text = field.label
                if (childCount > 1 && getChildAt(childCount - 2) is LinearLayout) {
                    (group.layoutParams as LinearLayout.LayoutParams).topMargin = dp(8)
                }
                group
            } else {
                val wrapper = group as LinearLayout
                val control = wrapper.getChildAt(1)
                control.id = View.generateViewId()
                (wrapper.getChildAt(0) as TextView).apply {
                    text = field.label
                    labelFor = control.id
                    tag = LabelTag(field.key)
                }
                control
            }
        input.tag = field.key
        val setValue = bind(input, field)
        bindings.add { form, problems ->
            val value = form.values.getValue(field.key)
            group.visibility = if (field.key in form.hidden) View.GONE else View.VISIBLE
            setValue(value)
            val error = field.inlineProblem(value, problems)
            if (input is TextView && input.error?.toString() != error) input.error = error
        }
    }

    private fun bind(
        input: View,
        field: FormField,
    ): (String) -> Unit {
        fun change(text: String) {
            if (!binding && input.isAttachedToWindow) edited(field.key, text)
        }
        when (input) {
            is CheckBox -> {
                input.setOnCheckedChangeListener { _, checked -> change(checked.toString()) }
                return { input.isChecked = it.toBooleanStrict() }
            }

            is Spinner -> {
                input.adapter =
                    ArrayAdapter(input.context, android.R.layout.simple_spinner_dropdown_item, field.choices)
                input.onItemSelectedListener =
                    object : AdapterView.OnItemSelectedListener {
                        override fun onItemSelected(
                            parent: AdapterView<*>,
                            view: View?,
                            position: Int,
                            id: Long,
                        ) {
                            if (position == input.selectedItemPosition) change(field.choices[position])
                        }

                        override fun onNothingSelected(parent: AdapterView<*>) = Unit
                    }
                return { input.setSelection(field.choices.indexOf(it)) }
            }

            is EditText -> {
                numbers.add(input)
                input.inputType =
                    when (field.type) {
                        // A decimal keypad cannot enter the exponent or its sign.
                        FieldType.SCIENTIFIC -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS

                        FieldType.WHOLE -> InputType.TYPE_CLASS_NUMBER

                        FieldType.TEXT, FieldType.LIST -> InputType.TYPE_CLASS_TEXT

                        else -> input.inputType
                    }
                input.addTextChangedListener(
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

                        override fun afterTextChanged(s: Editable?) = change(s.toString())
                    },
                )
                return { if (input.text.toString() != it) input.setText(it) }
            }

            else -> {
                error("Unknown form control.")
            }
        }
    }
}
