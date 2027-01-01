package com.axiotypic.androidtest

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import com.axiotypic.dataframes.DataFrame
import com.axiotypic.dataframes.DataType
import com.axiotypic.statistics.GrowthRate
import com.axiotypic.statistics.LinearRegression
import com.axiotypic.statistics.bayesian.SamplingChain
import com.axiotypic.statistics.bayesian.SamplingDiagnostic
import com.axiotypic.statistics.bayesian.checkSampling
import com.axiotypic.statistics.describe
import com.axiotypic.statistics.quantile
import com.axiotypic.statistics.wilsonInterval
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Uses the libraries as an app does. R8 shrinks the release build, and a class that it wrongly removes fails here. */
class AppTest : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val problem =
            runCatching {
                useDataFrames()
                useStatistics()
                checkFit()
            }.exceptionOrNull()
        val result = Bundle().apply { putString("result", problem?.stackTraceToString() ?: "passed") }
        finish(if (problem == null) Activity.RESULT_OK else Activity.RESULT_CANCELED, result)
    }

    private fun checkFit() {
        val draws = List(4) { DoubleArray(8) { (it % 2).toDouble() } }
        val chains = draws.map { SamplingChain(it, divergences = 0, maximumDepthHits = 0) }
        val result = checkSampling(mapOf("gain" to draws), chains)
        check(!result.passed && result.unavailable.isEmpty())
        check(
            result.findings.map { it.diagnostic } ==
                listOf(
                    SamplingDiagnostic.BULK_EFFECTIVE_SAMPLE_SIZE,
                    SamplingDiagnostic.TAIL_EFFECTIVE_SAMPLE_SIZE,
                ),
        )
    }

    private fun useDataFrames() {
        val frame = DataFrame.fromJson(FRAME)
        check(frame.get("score", DataType.FLOAT64.nullable).values == listOf(1.5, null))
        check(frame.toJson() == FRAME)

        val report = Json.decodeFromString<Report>("""{"title":"Progress","frame":$FRAME}""")
        val answer = report.frame.get("answer", DataType.INT32)
        check(answer.values.map { answer.label(it) } == listOf("No", "Yes"))
        check(Json.encodeToString(report) == """{"title":"Progress","frame":$FRAME}""")
    }

    private fun useStatistics() {
        val scores = listOf(1, 2, 4)
        check(scores.describe().median == 2.0)
        check(scores.quantile(0.75) == 3.0)
        check(wilsonInterval(0, 10).upper in 0.27..0.28)

        val line = LinearRegression.fit(listOf(0, 1, 1, 3, 3, 4), listOf(1, 3, 5, 3, 4, 7))
        check(line.predict(3.0) == 4.75)
        check(line.pValue in 0.12..0.13)
        check(line.slopeInterval().upper in 2.2..2.3)

        val growth = GrowthRate.estimate(gains = listOf(2, 10), times = listOf(1, 1))
        check(growth.rate == 6.0)
        check(growth.interval(0.5).lower in 1.9..2.1)
    }
}

@Serializable
private data class Report(
    val title: String,
    val frame: DataFrame,
)

private const val ANSWER =
    """{"name":"answer","lbl":{"d":"int32","l":2,"v":{"No":0,"Yes":1}},"vec":{"d":"int32","l":2,"v":[0,1]}}"""
private const val SCORE = """{"name":"score","vec":{"d":"na_float64","l":2,"v":[1.5,null]}}"""
private const val FRAME = """{"col":[$ANSWER,$SCORE]}"""
