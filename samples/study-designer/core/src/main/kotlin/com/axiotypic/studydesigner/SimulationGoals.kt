package com.axiotypic.studydesigner

import com.axiotypic.statistics.wilsonInterval

/** The analysis sees the simulated data. Only the scorer needs to know the true gain. */
internal data class StudyOutcome(
    val trueGain: Double,
    val fit: StudyFit,
) {
    init {
        require(trueGain.isFinite()) { "The true gain must be finite." }
    }
}

internal sealed interface StudyFit {
    data class Answer(
        val probabilityOfGain: Double,
        val intervalWidth: Double,
    ) : StudyFit {
        init {
            require(probabilityOfGain in 0.0..1.0) { "The probability must be between zero and one." }
            require(intervalWidth.isFinite() && intervalWidth >= 0) { "Width must be finite and nonnegative." }
        }
    }

    /** The fit failed its sampling checks, so the answer is unknown. */
    data object Unsound : StudyFit

    class ProgramError(
        val cause: Throwable,
    ) : StudyFit
}

/**
 * Missing answers leave a range of possible rates. The 95% Wilson limits also account for
 * the error from simulating a finite number of studies, even if every fit gave an answer.
 */
internal class SimulatedShare(
    val lowestCount: Int,
    val highestCount: Int,
    val studies: Int,
) {
    init {
        require(lowestCount in 0..highestCount && highestCount <= studies && studies > 0)
    }

    val lowestRate = lowestCount.toDouble() / studies
    val highestRate = highestCount.toDouble() / studies
    val wilsonLower = wilsonInterval(lowestCount, studies).lower
    val wilsonUpper = wilsonInterval(highestCount, studies).upper
}

internal data class GoalShares(
    val withoutAnswer: Int,
    val claims: SimulatedShare,
    val narrow: SimulatedShare,
    val narrowClaims: SimulatedShare,
    val success: SimulatedShare,
)

/** Count one analysis at one size and scenario. A claim succeeds only when the true gain is positive. */
internal fun countGoals(
    outcomes: List<StudyOutcome>,
    claimAbove: Double,
    narrowWidth: Double,
): GoalShares {
    require(outcomes.isNotEmpty()) { "At least one study is required." }
    require(claimAbove in 0.5..0.999) { "Enter a probability from 0.5 to 0.999." }
    require(narrowWidth.isFinite() && narrowWidth > 0) { "Enter a positive, finite width." }

    var claims = 0
    var narrow = 0
    var narrowClaims = 0
    var successes = 0
    var missing = 0
    var missingWithGain = 0
    for ((trueGain, fit) in outcomes) {
        when (fit) {
            is StudyFit.Answer -> {
                val claimed = fit.probabilityOfGain > claimAbove
                val isNarrow = fit.intervalWidth <= narrowWidth
                if (claimed) claims++
                if (isNarrow) narrow++
                if (claimed && isNarrow) narrowClaims++
                if (claimed && trueGain > 0) successes++
            }

            StudyFit.Unsound -> {
                missing++
                if (trueGain > 0) missingWithGain++
            }

            is StudyFit.ProgramError -> {
                throw IllegalStateException("A simulated study could not be analyzed.", fit.cause)
            }
        }
    }

    fun share(
        count: Int,
        possible: Int = missing,
    ) = SimulatedShare(count, count + possible, outcomes.size)

    return GoalShares(
        withoutAnswer = missing,
        claims = share(claims),
        narrow = share(narrow),
        narrowClaims = share(narrowClaims),
        success = share(successes, missingWithGain),
    )
}
