package com.axiotypic.statistics.bayesian

import com.axiotypic.statistics.bayesian.SamplingDiagnostic.BULK_EFFECTIVE_SAMPLE_SIZE
import com.axiotypic.statistics.bayesian.SamplingDiagnostic.DIVERGENCES
import com.axiotypic.statistics.bayesian.SamplingDiagnostic.EBFMI
import com.axiotypic.statistics.bayesian.SamplingDiagnostic.MAXIMUM_DEPTH_HITS
import com.axiotypic.statistics.bayesian.SamplingDiagnostic.RANK_NORMALIZED_R_HAT
import com.axiotypic.statistics.bayesian.SamplingDiagnostic.TAIL_EFFECTIVE_SAMPLE_SIZE
import java.util.Collections

/** Records for one chain after warm-up. Use null for each measure the sampler did not record. */
public class SamplingChain(
    public val energies: DoubleArray?,
    public val divergences: Int?,
    public val maximumDepthHits: Int?,
)

public enum class SamplingDiagnostic {
    DIVERGENCES,
    MAXIMUM_DEPTH_HITS,
    EBFMI,
    RANK_NORMALIZED_R_HAT,
    BULK_EFFECTIVE_SAMPLE_SIZE,
    TAIL_EFFECTIVE_SAMPLE_SIZE,
}

/** A failed check on a named parameter or a zero-based chain. An undefined estimate has a NaN value. */
public class SamplingFinding internal constructor(
    public val diagnostic: SamplingDiagnostic,
    public val value: Double,
    public val limit: Double,
    public val parameter: String? = null,
    public val chain: Int? = null,
)

/** A check that lacked information. When both [parameter] and [chain] are null, the reason applies to the run. */
public class UnavailableSamplingCheck internal constructor(
    public val diagnostic: SamplingDiagnostic,
    public val reason: String,
    public val parameter: String? = null,
    public val chain: Int? = null,
)

/** Results of all six checks. Passing does not prove that the sampler reached every region of the model. */
public class SamplingCheck internal constructor(
    private val chainCount: Int,
    private val draws: Int?,
) {
    private val failures = mutableListOf<SamplingFinding>()
    private val missing = mutableListOf<UnavailableSamplingCheck>()

    public val findings: List<SamplingFinding> = Collections.unmodifiableList(failures)
    public val unavailable: List<UnavailableSamplingCheck> = Collections.unmodifiableList(missing)
    public val passed: Boolean get() = failures.isEmpty() && missing.isEmpty()

    init {
        if (draws != null && draws < 2) {
            missing += UnavailableSamplingCheck(EBFMI, "E-BFMI needs at least two energies per chain.")
        }
        if (draws != null && draws < 4) {
            missing +=
                UnavailableSamplingCheck(RANK_NORMALIZED_R_HAT, "Rank R-hat needs at least four draws per chain.")
        }
        if (chainCount == 1) {
            missing += UnavailableSamplingCheck(RANK_NORMALIZED_R_HAT, "One chain cannot show agreement across chains.")
        }
        if (draws != null && draws < 6) {
            val reason = "Effective sample size needs at least six draws per chain."
            missing += UnavailableSamplingCheck(BULK_EFFECTIVE_SAMPLE_SIZE, reason)
            missing += UnavailableSamplingCheck(TAIL_EFFECTIVE_SAMPLE_SIZE, reason)
        }
    }

    internal fun chain(
        index: Int,
        divergences: Int?,
        hits: Int?,
        energy: Double?,
    ) {
        fun count(
            diagnostic: SamplingDiagnostic,
            value: Int?,
        ) {
            if (value == null) {
                missing += UnavailableSamplingCheck(diagnostic, "The sampler did not record this count.", chain = index)
            } else if (value > 0) {
                failures += SamplingFinding(diagnostic, value.toDouble(), 0.0, chain = index)
            }
        }
        count(DIVERGENCES, divergences)
        count(MAXIMUM_DEPTH_HITS, hits)
        if (draws != null && draws < 2) return
        if (energy == null) {
            missing += UnavailableSamplingCheck(EBFMI, "The sampler did not record energies.", chain = index)
        } else if (!(energy >= 0.3)) {
            failures += SamplingFinding(EBFMI, energy, 0.3, chain = index)
        }
    }

    internal fun parameter(
        name: String,
        ranks: RankDiagnostics?,
    ) {
        if (ranks == null) {
            for (diagnostic in listOf(RANK_NORMALIZED_R_HAT, BULK_EFFECTIVE_SAMPLE_SIZE, TAIL_EFFECTIVE_SAMPLE_SIZE)) {
                missing +=
                    UnavailableSamplingCheck(diagnostic, "The fit omitted this parameter's draws.", parameter = name)
            }
            return
        }

        // Test for success so that undefined estimates also fail.
        if (draws == null || draws < 4) return
        if (!(ranks.rHat <= 1.01)) {
            failures += SamplingFinding(RANK_NORMALIZED_R_HAT, ranks.rHat, 1.01, parameter = name)
        }
        if (draws < 6) return
        val minimum = 100.0 * chainCount
        if (!(ranks.bulk >= minimum)) {
            failures += SamplingFinding(BULK_EFFECTIVE_SAMPLE_SIZE, ranks.bulk, minimum, parameter = name)
        }
        if (!(ranks.tail >= minimum)) {
            failures += SamplingFinding(TAIL_EFFECTIVE_SAMPLE_SIZE, ranks.tail, minimum, parameter = name)
        }
    }
}

/**
 * Check a fit using the .NET defaults. List all model [parameters] and use the same chain order as [chains].
 * Keep each array in draw order after warm-up. Use null for a parameter whose draws were omitted.
 * A failed or unavailable check prevents a pass. Inconsistent dimensions and counts are input errors.
 */
public fun checkSampling(
    parameters: Map<String, List<DoubleArray>?>,
    chains: List<SamplingChain>,
): SamplingCheck {
    require(chains.isNotEmpty() && parameters.isNotEmpty()) { "Supply at least one chain and one parameter." }
    val draws =
        parameters.values.firstNotNullOfOrNull { it?.firstOrNull()?.size }
            ?: chains.firstNotNullOfOrNull { it.energies?.size }
    val check = SamplingCheck(chains.size, draws)
    chains.forEachIndexed { index, chain ->
        require(
            chain.energies == null || chain.energies.size == draws,
        ) { "Supply one energy per draw in chain $index." }
        val divergences = chain.divergences ?: 0
        val hits = chain.maximumDepthHits ?: 0
        // If all arrays are missing we can still check the counts, but cannot infer the run length.
        require(divergences >= 0 && hits >= 0 && (draws == null || hits <= draws - divergences)) {
            "Invalid termination counts in chain $index."
        }
        check.chain(index, chain.divergences, chain.maximumDepthHits, chain.energies?.let(::energyFraction))
    }
    for ((name, values) in parameters) {
        require(values == null || (values.size == chains.size && values.all { it.size == draws })) {
            "Supply the same chains and number of draws for each parameter."
        }
        check.parameter(name, values?.let(::rankDiagnostics))
    }
    return check
}
