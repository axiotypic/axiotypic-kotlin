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

An interval has a confidence level of 0.95, unless you pass another one.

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
| `wilsonInterval` | The trials depend on each other, such as repeated answers to one question. The interval is then too narrow. It is also not for a count in a period of time, such as words in an hour. |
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

A value is missing if it is `null` or NaN. As in .NET, one missing value makes every estimate NaN, so that you notice
it. Only the `count` and the `degreesOfFreedom` are still numbers.

If the reason that values are missing has nothing to do with what they would have been, you can leave them out:

```kotlin
scores.filterNotNull().describe()

val points = x.zip(y).filter { (a, b) -> a != null && b != null }
LinearRegression.fit(points.map { it.first }, points.map { it.second })
```

This does not leave out NaN. If your numbers can have it, filter with `isNaN()` too.

`GrowthRate` takes no missing values. Leave out a visit without a total before you work out the gains, so that the next
gain covers the whole time since the visit before.

An estimate that a sample is too small for is NaN too, such as the standard deviation of one value.

## Accuracy

The tests use the reference values of axiotypic-dotnet, from NumPy, SciPy, R and NIST, with the same limits: 1e-12 for
most results, 5e-12 for growth rates, and a relative error of 2e-11 for p-values.

Sums and products are exact, and only the result is rounded. This is slower than simple arithmetic, but 10,000 values
take only about 3 ms on a desktop computer.

## Differences from .NET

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

Only the first one affects this library, for a line through 100,000 points or as many gains. For 1 degree of freedom, it
has its own formulas.

The [decision to use it](https://github.com/axiotypic/axiotypic-kotlin/issues/6) has the full results.

## Size in an app

R8 needs no extra rules. This is what the library added to the download of a small app that R8 had shrunk:

| What the app used | Added |
| --- | --- |
| `describe` and `quantile` | 4 KB |
| All methods available before `StudyDraws` | 27 KB |

## License of Apache Commons

Apache Commons Statistics has the [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0). An app that
includes this library must also include that license, and the notices in the `META-INF/NOTICE` files of the Commons
libraries.
