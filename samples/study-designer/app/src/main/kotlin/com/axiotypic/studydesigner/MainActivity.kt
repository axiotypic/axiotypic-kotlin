package com.axiotypic.studydesigner

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.study)

        val count = findViewById<TextView>(R.id.count)
        val rate = findViewById<TextView>(R.id.rate)
        val interval = findViewById<TextView>(R.id.interval)
        val successes = findViewById<SeekBar>(R.id.successes)

        fun show(successfulStudies: Int) {
            val report = SimulationSummary(successfulStudies, successes.max).report()
            count.text = report.count
            rate.text = report.rate
            interval.text = report.interval
        }

        successes.max = 200
        successes.progress = 160
        show(successes.progress)
        successes.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    bar: SeekBar,
                    progress: Int,
                    fromUser: Boolean,
                ) = show(progress)

                override fun onStartTrackingTouch(bar: SeekBar) = Unit

                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            },
        )

        findViewById<Button>(R.id.licenses).setOnClickListener {
            val licenses = assets.open("licenses.txt").bufferedReader().use { it.readText() }
            AlertDialog
                .Builder(this)
                .setTitle(R.string.licenses)
                .setMessage(licenses)
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
    }
}
