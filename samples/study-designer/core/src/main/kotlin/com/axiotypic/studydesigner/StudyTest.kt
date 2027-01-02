package com.axiotypic.studydesigner

import com.axiotypic.statistics.AlternativeHypothesis
import com.axiotypic.statistics.NormalEffects
import com.axiotypic.statistics.PlannedSize
import com.axiotypic.statistics.PlannedSizeStatus
import com.axiotypic.statistics.PlannedTTest
import com.axiotypic.statistics.TTestDesign
import com.axiotypic.studydesigner.causal.RegressionDesign
import com.axiotypic.studydesigner.causal.firstSize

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

internal data class StudyResult(
    val standardError: Double,
    val degreesOfFreedom: Double,
    val criticalEstimate: Double,
    val power: Double,
    val wrongSignRate: Double,
    val exaggeration: Double,
)

internal class StudyTest(
    design: TTestDesign,
    private val sd: Double,
    private val direction: AlternativeHypothesis,
    private val level: Double,
    private val regression: RegressionDesign?,
) {
    private val means = if (regression == null) PlannedTTest(design, sd, direction, level) else null
    val minimum = regression?.let { it.adjusted.size + 4 } ?: 2

    // A curve or chart can use the same distribution for many different gains.
    private var last: RegressionTest? = null

    private fun at(size: Int): RegressionTest {
        last?.takeIf { it.size == size }?.let { return it }
        val model = checkNotNull(regression)
        return RegressionTest(
            size,
            model.adjusted.size,
            sd * model.spread,
            direction == AlternativeHypothesis.TWO_SIDED,
            level,
        ).also { last = it }
    }

    fun power(
        size: Int,
        gain: Double,
    ) = means?.power(size, gain) ?: at(size).power(gain)

    fun result(
        size: Int,
        gain: Double,
    ) = means?.result(size, gain)?.run {
        StudyResult(standardError, degreesOfFreedom, criticalEstimate, power, wrongSignRate, exaggeration)
    } ?: at(size).result(gain)

    fun assurance(
        size: Int,
        effects: NormalEffects,
    ) = means?.assurance(size, effects) ?: at(size).assurance(effects)

    fun findEffect(
        size: Int,
        target: Double,
    ) = means?.findEffect(size, target) ?: at(size).findEffect(target)

    fun regressionAt(size: Int) = regression?.let { at(size) }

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
