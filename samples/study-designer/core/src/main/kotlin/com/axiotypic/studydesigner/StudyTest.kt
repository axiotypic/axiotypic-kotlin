package com.axiotypic.studydesigner

import com.axiotypic.statistics.NormalEffects
import com.axiotypic.statistics.PlannedSize
import com.axiotypic.statistics.PlannedSizeStatus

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

internal interface StudyTest {
    fun power(
        size: Int,
        gain: Double,
    ): Double

    fun result(
        size: Int,
        gain: Double,
    ): StudyResult

    fun density(
        size: Int,
        gain: Double,
        result: StudyResult,
    ): (Double) -> Double

    fun assurance(
        size: Int,
        effects: NormalEffects,
        minimumEffect: Double = 0.0,
    ): Double

    fun probabilityOfWidth(
        size: Int,
        width: Double,
    ): Double

    fun findSizeForWidth(
        target: Double,
        width: Double,
    ): StudySize

    fun findEffect(
        size: Int,
        target: Double,
    ): Double

    fun findSize(
        target: Double,
        gain: Double,
    ): StudySize

    fun findSize(
        target: Double,
        effects: NormalEffects,
        minimumEffect: Double = 0.0,
    ): StudySize
}
