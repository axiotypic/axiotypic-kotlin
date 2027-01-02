package com.axiotypic.studydesigner

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Typeface
import android.os.Bundle
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.axiotypic.studydesigner.causal.RegressionDesign

internal const val GRAPH_FILE = "graph"
internal const val SCORE_SD = "scoreSd"
internal const val REGRESSION_PLAN = "regression"

internal fun RegressionInputs.bundle() =
    Bundle().apply {
        val model = regression
        putString("cause", model.cause)
        putString("outcome", model.outcome)
        putStringArrayList("adjusted", ArrayList(model.adjusted))
        putDouble("ratio", model.spread)
        putBoolean("decrease", model.lowersOutcome)
        putString("gain", fields.gain)
        putString("sd", fields.spread)
        putString("gainSd", fields.gainSd)
        putString("size", fields.size)
        putString("target", fields.target)
    }

internal fun Bundle.plan() =
    RegressionInputs(
        fields =
            TestFields(
                gain = checkNotNull(getString("gain")),
                spread = checkNotNull(getString("sd")),
                gainSd = getString("gainSd"),
                size = checkNotNull(getString("size")),
                target = checkNotNull(getString("target")),
            ),
        regression =
            RegressionDesign(
                checkNotNull(getString("cause")),
                checkNotNull(getString("outcome")),
                checkNotNull(getStringArrayList("adjusted")),
                getDouble("ratio"),
                getBoolean("decrease"),
            ),
    )

/** Restore in edit order so shared values come from the last study that used them. */
internal fun StudyDraft.bundle() =
    Bundle().apply {
        putStringArrayList("order", ArrayList(history.map { it.kind.id }))
        for (study in history) {
            val values = Bundle()
            for ((key, value) in study.form.values) values.putString(key, value)
            putBundle("study:" + study.kind.id, values)
        }
    }

internal fun Bundle.restoreDraft(transfer: StudyInputs?): StudyDraft {
    var draft = StudyDraft()
    for (id in getStringArrayList("order").orEmpty()) {
        val kind = StudyDesign.entries.find { it.id == id } ?: continue
        val initial = kind.create() ?: transfer?.takeIf { it.kind == kind } ?: continue
        val values = getBundle("study:" + id) ?: continue
        draft = draft.open(initial)
        for (key in initial.form.values.keys) {
            val text = values.getString(key) ?: continue
            draft = draft.edit(key, text)
        }
    }
    return draft
}

internal fun Activity.showCode(
    code: String,
    current: () -> Boolean,
) {
    val text =
        TextView(this).apply {
            typeface = Typeface.MONOSPACE
            setTextColor(getColor(R.color.code))
            setTextIsSelectable(true)
            text = code
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
    AlertDialog
        .Builder(this)
        .setTitle(R.string.kotlin)
        .setView(ScrollView(this).apply { addView(HorizontalScrollView(context).apply { addView(text) }) })
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(R.string.copy_code) { _, _ ->
            if (current()) copy(ClipData.newPlainText(getString(R.string.kotlin), code))
        }.show()
}

internal fun Activity.copy(clip: ClipData) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
}
