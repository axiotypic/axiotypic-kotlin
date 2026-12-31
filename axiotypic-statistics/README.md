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

## When not to use a method

| Method | A poor choice when |
| --- | --- |
| The mean and the standard deviation | A few values are far from the rest. The median and the quartiles change much less. |
| Skewness and kurtosis | The sample is small, because one or two values decide them |
| `quantile` | The sample is too small for the share. The 99th percentile of 20 values is close to the largest one. |
| `wilsonInterval` | The trials depend on each other, such as repeated answers to one question. The interval is then too narrow. It is also not for a count in a period of time, such as words in an hour. |
| `LinearRegression` | The points are not independent, do not follow a straight line, or scatter more in one part than in another |

**Do not fit a line through running totals**, such as all the words that a child knows at each visit. Each total
contains the earlier ones, so the points are not independent and the interval is far too narrow. In a
[simulation](https://github.com/axiotypic/axiotypic-dotnet/blob/main/numerics/src/Axiotypic.Statistics/README.md#why-not-fit-a-line-through-the-totals),
the 95% interval of a line through 24 totals contained the true rate only 27% of the time.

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

An estimate that a sample is too small for is NaN too, such as the standard deviation of one value.

## Accuracy

The tests use the reference values of axiotypic-dotnet, from NumPy, SciPy and NIST, with the same limits: 1e-12 for most
results, and a relative error of 2e-11 for p-values.

Sums and products are exact, and only the result is rounded. This is slower than simple arithmetic, but 10,000 values
take only about 3 ms on a desktop computer.

## Differences from .NET

- Every number becomes a `Double` first. .NET adds whole numbers and decimals exactly, which matters above 2^53.
- `quantile` has only the default method of .NET, which interpolates between two values.
- The Wilson interval is the only one for a rate. The other two of .NET are poor for small samples or need both
  outcomes.
- The test and the intervals of a line are always two-sided. For a one-sided limit of 95%, use a level of 0.9.
- An interval with a level below 0.0001 has fewer than 12 correct digits.
- The last digits can differ. More can if large numbers nearly cancel, such as for a small intercept that is far from
  the points. .NET then rounds before the end.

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

Only the first one affects this library, for a line through 100,000 points or more. For 1 degree of freedom, it has its
own formulas.

The [decision to use it](https://github.com/axiotypic/axiotypic-kotlin/issues/6) has the full results.

## Size in an app

R8 needs no extra rules. This is what the library added to the download of a small app that R8 had shrunk:

| What the app used | Added |
| --- | --- |
| `describe` and `quantile` | 4 KB |
| Every method | 24 KB |

## License of Apache Commons

Apache Commons Statistics has the [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0). An app that
includes this library must also include that license, and the notices in the `META-INF/NOTICE` files of the Commons
libraries.
