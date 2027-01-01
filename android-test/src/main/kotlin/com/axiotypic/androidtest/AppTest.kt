package com.axiotypic.androidtest

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import com.axiotypic.causal.DagBuilder
import com.axiotypic.causal.Dagitty
import com.axiotypic.dataframes.DataFrame
import com.axiotypic.dataframes.DataType
import com.axiotypic.statistics.AlternativeHypothesis
import com.axiotypic.statistics.GrowthRate
import com.axiotypic.statistics.LinearRegression
import com.axiotypic.statistics.NoncentralStudentT
import com.axiotypic.statistics.NormalEffects
import com.axiotypic.statistics.PlannedSizeStatus
import com.axiotypic.statistics.PlannedTTest
import com.axiotypic.statistics.StudyChainRandom
import com.axiotypic.statistics.StudyDraws
import com.axiotypic.statistics.TTestDesign
import com.axiotypic.statistics.bayesian.SamplingChain
import com.axiotypic.statistics.bayesian.SamplingDiagnostic
import com.axiotypic.statistics.bayesian.checkSampling
import com.axiotypic.statistics.describe
import com.axiotypic.statistics.quantile
import com.axiotypic.statistics.wilsonInterval
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.math.sqrt

/** Uses the libraries as an app does. R8 shrinks the release build, and a class that it wrongly removes fails here. */
class AppTest : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val problem =
            runCatching {
                useCausalGraph()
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

    private fun useCausalGraph() {
        val builder = DagBuilder()
        val cause = builder.observed("tutoring")
        val outcome = builder.observed("score")
        check(builder.arrow(cause, outcome).build().canReach(cause, outcome))

        val document = Dagitty.read("dag { X [e] Y [o] U [latent] U -> {X Y} }")
        val graph = document.graph
        val path = graph.simplePaths(document.treatments.single(), document.outcomes.single(), 1).single()
        check(path[1] === graph["U"] && path[1].isLatent)
        val hidden = graph.totalEffect(graph["X"], graph["Y"])
        check(!hidden.hasAdjustmentSet())
        check(hidden.findAdjustmentSet() == null)
        check(
            hidden
                .checkAdjustment()
                .diagnostics
                .single { !it.isAdvisory }
                .path == path,
        )

        val observed = Dagitty.read("dag { X -> Y U -> { X Y } X -> M -> Y }").graph
        val question = observed.totalEffect(observed["X"], observed["Y"])
        check(question.minimalAdjustmentSets(1).sets.single() == listOf(observed["U"]))
        check(question.optimalAdjustmentSet() == listOf(observed["U"]))
        check(
            observed
                .impliedIndependencies(1)
                .statements
                .single()
                .given == listOf(observed["X"]),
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

    private fun useStudyDraws() {
        val study = StudyDraws.twoGroups(1702uL, size = 70, replicate = 0, gain = 5.0, standardDeviation = 10.0)
        check(study.analysisSeed == 11625682118749328233uL)
        check(study.usual!!.first() in -4.312611..-4.312610)
        check(study.changed.first() in 1.612242..1.612243)
        val chain = StudyChainRandom(study.analysisSeed, chain = 0)
        check(chain.nextDouble() == 0.7821140163871518)
        check(chain.nextNormal().isFinite())

        val one = StudyDraws.oneGroup(ULong.MAX_VALUE, 70, 9999, 2.0, 10.0, 1.5)
        check(one.analysisSeed == 6718215177578984843uL && one.usual == null)
    }

    private fun useStatistics() {
        useStudyDraws()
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

        // The study in the statistics README has 64 people in each group.
        val cutoff = NoncentralStudentT(126.0, 0.0).upperQuantile(0.025)
        check(cutoff in 1.97897..1.97898)
        val standardError = 10 * sqrt(2.0 / 64)
        val statistic = NoncentralStudentT(126.0, 5 / standardError)
        val power = statistic.upperProbability(cutoff)
        check(power in 0.80145..0.80146)
        check(statistic.density(cutoff) > 0.0)

        val test = PlannedTTest(TTestDesign.TWO_SAMPLE, 10.0, AlternativeHypothesis.GREATER, 0.025)
        val gains = NormalEffects(5.0, 3.0)
        check(abs(test.result(64, 5.0).power - power) < 1e-12)
        check(test.findEffect(64, 0.8) in 4.99..5.0)
        check(test.findSize(0.8, 5.0).size == 64)
        check(test.findSize(0.8, gains).size == 148)
        check(test.findSize(0.8, gains, 147).status == PlannedSizeStatus.LARGEST_SIZE_TOO_SMALL)
        check(test.findSize(0.98, gains).status == PlannedSizeStatus.OUT_OF_REACH)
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
