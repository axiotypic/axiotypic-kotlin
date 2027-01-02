package com.axiotypic.studydesigner

import com.axiotypic.statistics.AlternativeHypothesis
import com.axiotypic.statistics.TTestDesign

/** Only this list determines which studies the planner offers, and in what order. */
object StudyDesign {
    val TWO_GROUPS = MeansStudy("twoGroups", "Two equal groups", "People per group", TTestDesign.TWO_SAMPLE)
    val PAIRED = MeansStudy("paired", "Paired changes", "Pairs", TTestDesign.PAIRED, "SD of changes")
    val ONE_GROUP = MeansStudy("oneGroup", "One group", "People", TTestDesign.ONE_SAMPLE)
    val REGRESSION = RegressionStudy

    fun example() = MeansInputs(fields = TestFields(gain = "5"))

    val entries: List<StudyKind> = listOf(TWO_GROUPS, PAIRED, ONE_GROUP, REGRESSION)
}

interface StudyKind {
    val id: String
    val title: String

    /** Null if another page must supply the first inputs. */
    fun create(): StudyInputs?
}

interface StudyInputs {
    val kind: StudyKind
    val problems: Map<String, String>
    val form: StudyForm

    fun share(parts: SharedParts): SharedParts = parts

    fun take(parts: SharedParts): StudyInputs = this

    fun calculate(planner: StudyPlanner): StudyPage
}

/** The numeric planner and its charts only need the test and its display conventions. */
internal interface TestModel {
    val kind: StudyKind
    val unit: String
    val spreadLabel: String
    val gainRange: ClosedFloatingPointRange<Double>
    val minimum: Int
    val notes: List<String>

    fun displayPower(value: Double): String

    fun code(inputs: PlanInputs): String

    fun test(
        sd: Double,
        direction: AlternativeHypothesis,
        level: Double,
    ): StudyTest
}
