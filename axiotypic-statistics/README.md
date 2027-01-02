# axiotypic-statistics

The statistics that an app needs without a connection, with the same results as
[axiotypic-dotnet](https://github.com/axiotypic/axiotypic-dotnet).

```kotlin
import com.axiotypic.statistics.LinearRegression
import com.axiotypic.statistics.describe
import com.axiotypic.statistics.quantile
import com.axiotypic.statistics.wilsonInterval

val scores = listOf(12.0, 15.5, 9.0, 14.0)
scores.describe().median // 13.0
scores.quantile(0.9) // 15.05

val (lower, upper) = wilsonInterval(successes = 3, trials = 10) // 0.108 to 0.603

val line = LinearRegression.fit(x = listOf(0, 1, 1, 3, 3, 4), y = listOf(1, 3, 5, 3, 4, 7))
line.slope // 0.917
line.slopeInterval() // -0.397 to 2.231
line.predict(3.0) // 4.75
```

`describe` gives the count, mean, standard deviation, smallest and largest value, quartiles, skewness and kurtosis.

`standardNormalQuantile(0.975)` gives about 1.96. A normal variable with mean zero and standard deviation one falls
below this value 97.5% of the time. The [sampling checks](../axiotypic-statistics-bayesian/README.md) use this
function to convert ranks to normal scores.

An interval has a confidence level of 0.95, unless you pass another one.

## Plan a t test

Suppose a study compares two independent groups of 64 people. The scores in each group follow a normal distribution
with a standard deviation of 10. If the treatment raises the mean by 5, how often will the study detect the increase?

Use a one-sided test at 0.025. If the treatment has no effect, the test will declare an increase in 2.5% of studies.
**Power** is the chance of a significant result at a fixed true gain. **Assurance** allows the gain to vary.
It counts a study as a success only if the gain is real and the test detects it.

```kotlin
import com.axiotypic.statistics.AlternativeHypothesis
import com.axiotypic.statistics.NormalEffects
import com.axiotypic.statistics.PlannedTTest
import com.axiotypic.statistics.TTestDesign

val test = PlannedTTest(TTestDesign.TWO_SAMPLE, 10.0, AlternativeHypothesis.GREATER, 0.025)
val gains = NormalEffects(mean = 5.0, standardDeviation = 3.0)
test.power(size = 64, effect = 5.0) // 0.8014586234
test.assurance(size = 64, effects = gains) // 0.6668610062
test.findSize(target = 0.8, effect = 5.0).size // 64 per group
test.findSize(target = 0.8, effects = gains).size // 148 per group
test.findEffect(size = 64, target = 0.8) // about 4.99 points
```

To count only true gains of at least 2 points, use `test.findSize(0.8, gains, minimumEffect = 2.0)`.
This needs 189 per group. The test still compares the gain with zero. Only 84.1% of plausible gains
reach 2 points, so a target of 85% is out of reach.

For a two-sided test, `PlannedTTest(TTestDesign.TWO_SAMPLE, 10.0)` uses a 95% confidence interval.
Its `probabilityOfWidth(64, 7.0)` is 52.0%. Its `findSizeForWidth(0.8, 7.0)` gives 71 per group.
For a regression slope, `PlannedRegressionInterval` allows the predictor to vary between studies.
Pass the ratio of residual standard deviations (outcome divided by predictor) and the number of
other predictors. Both calculations use the full width of the interval.

The standard deviation of 10 describes differences between people. The 3 describes uncertainty about the true
gain. With this normal distribution, about 4.78% of plausible differences are losses. Even a study that detected
every real gain could succeed only about 95.22% of the time.

`findSize` returns the first size that reaches the target. A target of 98% assurance gives `OUT_OF_REACH`.
A target of 95.2% is below the ceiling but needs more than the default limit of 1,000,000 people per group.
That gives `LARGEST_SIZE_TOO_SMALL`. In both cases `size` is null and `probability` gives the chance at the limit.
Use a target above the test level for power and above zero for assurance. Both must be below one.

- `ONE_SAMPLE` compares a group mean with a fixed value. For `PAIRED`, use the standard deviation of the changes
  and count pairs. `TWO_SAMPLE` assumes equal group sizes and a common variance. The minimum size is two.
- `LESS` looks for a decrease. Use a negative effect for a true decrease. `TWO_SIDED` counts either direction
  for power. For assurance it counts only real, significant increases and uses half the level on that side.
- `test.result(64, 5.0)` also gives the standard error, degrees of freedom and cutoff in points for the assumed
  spread. Among significant estimates, `wrongSignRate` is the share with the wrong sign. `exaggeration` is their
  mean absolute size divided by the size of the true difference. Both are NaN for a true difference of zero.

The planner limits the true difference in standard errors to the range from -1e15 to 1e15. When the difference
falls outside this range and points against a one-sided test, `exaggeration` gives the value at the nearer limit.
The actual ratio can be much smaller.

### How power works

Find the cutoff for a one-sided test, then find the probability of crossing it when the true gain is 5.

```kotlin
import com.axiotypic.statistics.NoncentralStudentT
import kotlin.math.sqrt

val df = 2.0 * (64 - 1)
val cutoff = NoncentralStudentT(df, 0.0).upperQuantile(0.025)
val standardError = 10 * sqrt(2.0 / 64)
val statistic = NoncentralStudentT(df, noncentrality = 5 / standardError)
val power = statistic.upperProbability(cutoff) // about 80.15%
```

Each group contributes 63 degrees of freedom because the test estimates its mean. The noncentrality is the true
gain in units of the standard error. With zero gain the statistic follows the usual Student's t distribution.
For a two-sided test at 5%, add `statistic.cumulativeProbability(-cutoff)` to count results in the other direction.

`NoncentralStudentT` accepts 0.01 to 1e15 degrees of freedom, including fractions, and a noncentrality from
-1e15 to 1e15. `quantile` takes the probability below a value and `upperQuantile` takes the probability above it.
Both accept 0 to 1, with infinite answers at the ends. An invalid parameter or a probability outside this range
causes an `IllegalArgumentException`. Passing NaN to a method gives NaN.

Use `upperProbability` for a small upper tail. Subtracting the lower probability from one can lose the whole answer.
Use `logDensity` for the natural logarithm of the density, even where `density` rounds to zero.

## Growth of a running total

`GrowthRate` estimates how fast a running total grows, such as the number of words that a child knows. Give it the gain
between each visit and the one before, and the time between them.

```kotlin
import com.axiotypic.statistics.GrowthRate

val months = listOf(0.0, 1.0, 2.5, 3.0, 5.0, 6.0, 7.5)
val words = listOf(120, 124, 135, 137, 150, 158, 163)

val growth = GrowthRate.estimate(
    gains = words.zipWithNext { earlier, later -> later - earlier },
    times = months.zipWithNext { earlier, later -> later - earlier },
)
growth.rate // 5.7 new words a month
growth.interval() // 3.5 to 8.0
```

**The first total is a starting point and not a gain.** It holds every word that the child knew before the first visit.
The code above uses it only to work out the first gain. As a gain of its own, it would make the rate far too high.

The rate is an average over the whole period, so it does not show whether the growth speeds up or slows down.

| Case | Result |
| --- | --- |
| The lower limit is below zero | It becomes zero, because a total that never falls cannot have a negative rate |
| Every gain is zero | The rate is zero. The standard error, the dispersion and both limits are NaN, because nothing shows how much a gain varies. |
| There are fewer than two gains, a gain is negative, or a time is not positive | `estimate` throws `IllegalArgumentException`. If a total can fall, this method does not suit it. |

## Draw a simulated study

`StudyDraws` generates normally distributed scores for one study. A seed is the starting number for a
reproducible sequence of draws. A replicate is one repetition of the study at a given size, numbered from zero.

```kotlin
import com.axiotypic.statistics.StudyChainRandom
import com.axiotypic.statistics.StudyDraws

val study = StudyDraws.twoGroups(
    seed = 1702uL,
    size = 70,
    replicate = 0,
    gain = 5.0,
    standardDeviation = 10.0,
)

study.analysisSeed // 11625682118749328233uL
study.usual!!.size // 70
study.changed.size // 70

val chain = StudyChainRandom(study.analysisSeed, chain = 0)
val probability = chain.nextDouble()
val standardNormal = chain.nextNormal()
```

For two groups, the means lie half a gain on either side of zero. The example uses means of -2.5 and 2.5.
`oneGroup` draws scores with the gain as their mean and leaves `usual` null. Use it for paired changes too.
The standard deviation of the scores must be positive and finite.

For an uncertain gain, pass a positive, finite `gainStandardDeviation`. The study draws its true gain once
from a normal distribution centered on `gain`. Omit this argument for a fixed gain, including zero.
Give the analysis the scores and `analysisSeed`. Use `trueGain` later to check what the analysis found.
At extreme spreads, `trueGain` can overflow to infinity even when a score is finite. In that case the library
uses the original draw to calculate each score.

### Repeat a study

The seed, size and replicate select a Philox stream using the same rule as .NET Study Designer. The first
64 bits give the analysis seed. Next comes the gain draw if needed, then all the usual scores if there are two
groups, then all the changed scores. Changing the number of workers or the order of sizes leaves the draws
unchanged on the same device. Use one `StudyChainRandom` per chain, indexed from zero within the study.
Starting a new instance at the same index replays that chain's draws.

Keep seeds as `ULong` or decimal text. Converting to `Double` can lose digits above 2^53.
The [shared cases](../test-data/axiotypic-dotnet/study-designer-simulation.json) require exact seeds and
allow an absolute difference of 1e-12 for gains and scores. Rounding can differ across devices.
The library supplies random draws only. It does not fit a Bayesian model.

## When not to use a method

| Method | A poor choice when |
| --- | --- |
| The mean and the standard deviation | A few values are far from the rest. The median and the quartiles change much less. |
| Skewness and kurtosis | The sample is small, because one or two values decide them |
| `quantile` | The sample is too small for the share. The 99th percentile of 20 values is close to the largest one. |
| `wilsonInterval` | The trials depend on each other. For example, positive correlation between repeated answers can make the interval too narrow. Use a different method for counts over time, such as words in an hour. |
| `LinearRegression` | The points are not independent, do not follow a straight line, or scatter more in one part than in another |
| `GrowthRate` | The gains add up to only a few. [For 24 steady gains](https://github.com/axiotypic/axiotypic-dotnet/blob/main/numerics/src/Axiotypic.Statistics/README.md#what-the-interval-allows-for) that add up to 3 on average, a 95% interval contains the true rate 85% of the time. Uneven gains need a larger sum. |

**Do not fit a line through running totals**, such as all the words that a child knows at each visit. Use
[`GrowthRate`](#growth-of-a-running-total). Each total contains the earlier ones, so the points are not independent and
the interval of a line is far too narrow. In a
[simulation](https://github.com/axiotypic/axiotypic-dotnet/blob/main/numerics/src/Axiotypic.Statistics/README.md#why-not-fit-a-line-through-the-totals)
with 24 steady gains, the 95% interval of the line contained the true rate only 27% of the time, and that of
`GrowthRate` 97%.

A line also says nothing about what lies beyond the first and the last point, and does not show that one thing causes
the other. One point that is far from the rest can decide its slope.

## Missing values

A value is missing if it is `null` or NaN. As in .NET, one missing value makes every sample or regression estimate NaN.
You still get the `count` or the `degreesOfFreedom`. A fixed intercept stays zero.

If the chance of a missing value is independent of the data, you can omit it. For regression, drop the whole
pair if either value is missing. For lists of nullable `Double` values, use the same check for both methods.

```kotlin
fun present(value: Double?) = value != null && !value.isNaN()

scores.filter(::present).describe()

require(x.size == y.size)
val points = x.zip(y).filter { (a, b) -> present(a) && present(b) }
LinearRegression.fit(points.map { it.first }, points.map { it.second })
```

`GrowthRate` takes no missing values. Leave out a visit without a total before you work out the gains, so that the next
gain covers the whole time since the visit before.

An estimate that a sample is too small for is NaN too, such as the standard deviation of one value.

## Accuracy

The tests use the reference values of axiotypic-dotnet, from NumPy, SciPy, R and NIST, with the same limits: 1e-12 for
most results, 5e-12 for growth rates, and a relative error of 2e-11 for p-values.

The noncentral t tests use the same limits as .NET for each point. The limits allow for rounding the argument
and the noncentrality, which can have a large effect on a small probability.

The Study Designer tests read the limits in `study-designer-plans.json`. They check the first size that works
and the probability at one fewer person per group or one fewer pair. Sizes and search outcomes must agree exactly.

In sample summaries, sums and products are exact, and only the result is rounded. This is slower than simple
arithmetic, but 10,000 values take only about 3 ms on a desktop computer.

## Differences from .NET

- `PlannedTTest` supports normally distributed effects for assurance. For a two-sided test it applies Study
  Designer's rule for gains directly. The .NET sample makes a separate one-sided test at half the level.
- Summary statistics convert each value to `Double` first. .NET adds whole numbers and decimals exactly,
  which matters above 2^53.
- `quantile` has only the default method of .NET, which interpolates between two values.
- The Wilson interval is the only one for a rate. The other two of .NET are poor for small samples or need both
  outcomes.
- The test and the intervals of a line are always two-sided. For a one-sided limit of 95%, use a level of 0.9.
- An interval with a level below 0.0001 has fewer than 12 correct digits.
- The last digits can differ. More can if large numbers nearly cancel, such as for a small intercept that is far from
  the points. .NET then rounds before the end.
- If the standard error of a growth rate is too large for a `Double`, the upper limit is infinite. .NET can still give
  one that fits.

## Probability distributions

The intervals and the p-value use the normal and Student's t distributions of
[Apache Commons Statistics](https://commons.apache.org/proper/commons-statistics/). A test compares Commons with the
reference values of axiotypic-dotnet, to a relative error of 1e-12. Version 1.3 is less accurate in these cases:

| Case | Accuracy |
| --- | --- |
| A parameter of 100,000 or more | A relative error of up to 1e-10 |
| Student's t with 1 degree of freedom near the median, and F with 1 and 1 or beta with 0.5 and 0.5 where a probability is close to 1 | An absolute error of up to 1e-9 in the values compared |
| Student's t with less than 1 degree of freedom, beyond about 1e154 | Wrong: a tail is zero, and a quantile stops there |
| The log density of an argument of 1e150 or more, or below 1e-300 | Often infinite |

Only the first case affects the intervals and p-values above, for a line through 100,000 points or as many gains.
The library has its own formulas for 1 degree of freedom. `NoncentralStudentT` uses the normal and chi-squared
distributions from Commons and computes small tails separately where Commons loses precision.

The [decision to use it](https://github.com/axiotypic/axiotypic-kotlin/issues/6) has the full results.

## Size in an app

R8 needs no extra rules. This is what the library added to the download of a small app that R8 had shrunk:

| What the app used | Added |
| --- | --- |
| `describe` and `quantile` | 4 KB |
| All methods available before `NoncentralStudentT` | 27 KB |

## License of Apache Commons

Apache Commons Statistics has the [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0). An app that
includes this library must also include that license, and the notices in the `META-INF/NOTICE` files of the Commons
libraries.
