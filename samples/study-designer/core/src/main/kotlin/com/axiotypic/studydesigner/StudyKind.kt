package com.axiotypic.studydesigner

import com.axiotypic.statistics.AlternativeHypothesis
import com.axiotypic.statistics.TTestDesign

/** Only this list determines which studies the planner offers, and in what order. */
object StudyDesign {
    val TWO_GROUPS = MeansStudy("twoGroups", "Two equal groups", TTestDesign.TWO_SAMPLE)
    val PAIRED = MeansStudy("paired", "Paired changes", TTestDesign.PAIRED)
    val ONE_GROUP = MeansStudy("oneGroup", "One group", TTestDesign.ONE_SAMPLE)
    val REGRESSION = RegressionStudy

    fun example() = MeansInputs(fields = TestFields(gain = "5", spread = "10", gainSd = "3"))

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
    val words: StudyWords
    val countLabel get() = words.counted
    val unit get() = countLabel.replaceFirstChar { it.uppercase() }
    val spreadLabel get() = "SD of ${words.outcome}"
    val spreadRatio get() = 1.0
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
