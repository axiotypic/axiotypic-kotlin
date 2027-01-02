# axiotypic-statistics-bayesian

Use `checkSampling` to decide whether to count a simulated study as answered. It checks draws that a sampler has
already produced. A chain is one run of the sampler from one starting point. Leave out the warm-up draws, when
the sampler was still adjusting its settings.

```kotlin
import com.axiotypic.statistics.bayesian.SamplingChain
import com.axiotypic.statistics.bayesian.checkSampling

fun canCountStudy(
    gain: List<DoubleArray>,
    noise: List<DoubleArray>,
    chains: List<SamplingChain>,
): Boolean {
    val result = checkSampling(mapOf("gain" to gain, "noise" to noise), chains)
    return result.passed
}
```

Include every parameter. A two-group study also needs the center of the two groups. For each parameter, give one
array per chain, with the values in time order. Keep the same order of chains throughout. Give each `SamplingChain`
one energy per retained draw, the count of divergences and the count of depth-limit hits.

If a parameter's draws are missing, include its name with a null value. Use null for any measure the sampler did
not record. An unknown count cannot stand in for zero. Inconsistent array lengths or impossible counts indicate a
program error and throw `IllegalArgumentException`.

## What a pass means

The checks use the [default .NET limits][limits]. A fit passes only if every check runs and passes.

| Check | Limit | What it checks |
| --- | --- | --- |
| Rank-normalized R-hat | At most 1.01 per parameter | Do the chains agree on both location and spread? |
| Bulk effective sample size | At least 400 per parameter for four chains | How many independent draws would give similar precision near the center? |
| Tail effective sample size | At least 400 per parameter for four chains | Is there enough information in both tails, near the 5th and 95th percentiles? |
| Energy fraction (E-BFMI) | At least 0.3 per chain | How far does energy move between steps relative to its overall spread? |
| Divergences | None in any chain | Did the sampler lose accuracy while following a path through the model? |
| Depth-limit hits | None in any chain | Did a path stop because it reached the allowed depth? |

R-hat compares variation within and between half-chains. The calculation ranks the draws, then repeats the check
on distances from the median. It keeps the larger R-hat. This catches chains that agree on the center but differ
in spread. An odd chain contributes its middle draw to the median and tail cutoffs, then leaves it out of both halves.

The two sample size limits are each 100 times the number of chains, applied to the combined estimate. A single
chain cannot establish agreement between starting points. R-hat needs at least four draws per chain, effective
sample sizes need six and the energy check needs two.

Like .NET, the library compares the computed value with each limit before rounding for display. For example,
the energies 0, 1, 2, 4, 7, 8 give an energy fraction of 0.3 in exact arithmetic. Both libraries compute
0.29999999999999993, which fails the check.

`findings` lists every failed check with its value, limit and parameter name or zero-based chain index. Constant
energies or constant parameter draws give undefined values (NaN) and fail. `unavailable` explains which checks
lacked information. Either list makes `passed` false. Even a pass cannot prove that the sampler explored the whole
model.

The library uses [axiotypic-statistics](../axiotypic-statistics/README.md#license-of-apache-commons) for normal
scores. It sums products directly when estimating correlations, so long chains that disagree can take more time.
The tests use the [shared .NET cases](../test-data/axiotypic-dotnet/source.json) from R's `posterior` and ArviZ.

[limits]: https://github.com/axiotypic/axiotypic-dotnet/blob/main/bayesian/src/Axiotypic.Statistics.Bayesian/SamplingCheckOptions.cs
