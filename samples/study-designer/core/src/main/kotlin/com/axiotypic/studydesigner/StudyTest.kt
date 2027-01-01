package com.axiotypic.studydesigner

import com.axiotypic.statistics.AlternativeHypothesis
import com.axiotypic.statistics.NormalEffects
import com.axiotypic.statistics.PlannedSize
import com.axiotypic.statistics.PlannedSizeStatus
import com.axiotypic.statistics.PlannedTTest
import com.axiotypic.statistics.TTestDesign
import com.axiotypic.studydesigner.causal.RegressionDesign
import com.axiotypic.studydesigner.causal.firstSize
import com.axiotypic.studydesigner.causal.regressionAt

internal data class StudySize(
    val status: PlannedSizeStatus,
    val size: Int?,
    val probability: Double,
    val ceiling: Double,
    val largestSize: Int,
) {
    constructor(
        value: PlannedSize,
    ) : this(value.status, value.size, value.probability, value.ceiling, value.largestSize)
}

/** Convert a regression at each size to the equivalent one-sample test. All gains are in points. */
internal class StudyTest(
    design: TTestDesign,
    private val sd: Double,
    private val direction: AlternativeHypothesis,
    private val level: Double,
    private val regression: RegressionDesign?,
) {
    private val means = if (regression == null) PlannedTTest(design, sd, direction, level) else null
    val minimum = regression?.let { it.adjusted.size + 4 } ?: 2

    private fun at(size: Int): Pair<PlannedTTest, Int> {
        val model = regression ?: return checkNotNull(means) to size
        return regressionAt(size, model.adjusted.size, sd * model.spread, direction, level)
    }

    fun power(
        size: Int,
        gain: Double,
    ) = at(size).let { (test, n) -> test.power(n, gain) }

    fun result(
        size: Int,
        gain: Double,
    ) = at(size).let { (test, n) -> test.result(n, gain) }

    fun assurance(
        size: Int,
        effects: NormalEffects,
    ) = at(size).let { (test, n) -> test.assurance(n, effects) }

    fun findEffect(
        size: Int,
        target: Double,
    ) = at(size).let { (test, n) -> test.findEffect(n, target) }

    fun findSize(
        target: Double,
        gain: Double,
    ): StudySize =
        if (means != null) StudySize(means.findSize(target, gain)) else search(target, 1.0) { power(it, gain) }

    fun findSize(
        target: Double,
        effects: NormalEffects,
    ): StudySize =
        if (means != null) {
            StudySize(means.findSize(target, effects))
        } else {
            search(target, 1 - effects.probabilityBelowZero) { assurance(it, effects) }
        }

    private fun search(
        target: Double,
        ceiling: Double,
        chance: (Int) -> Double,
    ): StudySize {
        val limit = 1_000_000
        val size =
            if (target >= ceiling) {
                null
            } else {
                firstSize(minimum, limit, target) {
                    checkCancelled()
                    chance(it)
                }
            }
        val status =
            when {
                size != null -> PlannedSizeStatus.FOUND
                target >= ceiling -> PlannedSizeStatus.OUT_OF_REACH
                else -> PlannedSizeStatus.LARGEST_SIZE_TOO_SMALL
            }
        return StudySize(status, size, chance(size ?: limit), ceiling, limit)
    }
}
