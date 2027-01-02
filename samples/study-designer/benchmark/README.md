# Can Study Designer fit simulated studies on a phone?

The maintainer agreed to explore on-device sampling in [issue 32][decision]. The experiment covers two normal models
for simulated data only. One fits a single group or paired changes. The other compares two independent groups.
We chose the second for the prototype because it also has to estimate the center of the groups.

**Phone measurements and the decision to ship are pending.** No phone was available. The [roadmap][roadmap] still
leaves sampling in .NET. Work on the two models depends on the phone results and a further maintainer decision.
This experiment adds no option to the app, takes no observations from a user and needs no network connection.

## Run on a test phone

Use Java 17 and the [Android test setup](../../../CONTRIBUTING.md#test-on-android). Connect only the test phone.
Run these commands at the repository root. The benchmark has its own app ID. R8 shrinks it as it does the release test.

```shell
./gradlew :study-sampling-benchmark:test
./gradlew -p android-test installBenchmark
adb="$ANDROID_HOME/platform-tools/adb"
runner=com.axiotypic.androidtest.benchmark/com.axiotypic.androidtest.SamplingBenchmark
"$adb" shell am instrument -w -e studies 1 "$runner"
"$adb" shell am instrument -w -e studies 200 "$runner"
```

Check for `result=passed` in the output. The shell exit code alone does not tell you whether the checks passed.
Run each benchmark command three times in total. Record the build commit, phone, Android version,
power mode and whether the phone was charging. Keep the phone idle between runs and note any heating or slowdowns.
Remove the test package with `"$adb" uninstall com.axiotypic.androidtest.benchmark`.

| Physical phone | Result |
| --- | --- |
| Model, Android version, build and power settings | Pending |
| First fit, 9 fits and 1,800 fits | Pending |
| Process memory before and during the full batch | Pending |
| Time to stop a running fit | Pending |
| Probability, interval width, repeatability and sampling checks | Pending |

Use the full batch to judge the wait, memory cost and sustained speed. Review those results and the time to stop
before deciding whether to proceed with either model. A faster first fit alone cannot answer that question.

## What a run measures

- The prototype follows the [.NET simulation][simulation] with 50, 70 and 90 people per group.
  The true gain is zero, five points, or a draw from a normal distribution with mean 5 and standard deviation 3.
  Five is an example input.
  Each group has a score standard deviation of 10. The means are half the gain below and above zero.
- `studies` sets the number of repetitions for each size and scenario. The Android runner defaults to one repetition
  for a total of nine fits. Pass 200 to match the [.NET default][inputs] of 1,800 fits. The first study has 50
  people per group and no true gain. Each fit includes simulation, sampling and the two summaries of the gain.
  A single worker runs four chains in sequence. Each chain uses 500 steps to tune the step size, then keeps
  1,000 draws.
- The runner discards one fit before timing the first study and then the batch. It reports elapsed microseconds in
  `singleUs` and `batchUs`. In a separate fit the worker pauses at the first retained draw until the runner
  requests an interrupt. The next leapfrog step checks for that interrupt. `stopUs` measures the time from
  the request until the worker exits without a result, including the time to wake the worker.
- `beforePssKiB` and `highestPssKiB` give process memory in KiB before the batch and the largest reading during it.
  Proportional set size counts private memory plus a share of each shared page. The runner waits 50 ms
  between readings. Sampling takes time and can miss peaks. Check `samples` before interpreting the maximum.

## Check the results

The model gives the gain and center independent normal priors with means of zero and standard deviations of 5 and
20 points. The noise has a half-normal prior with scale 20. The prototype uses the [No-U-Turn Sampler][nuts] with
a target acceptance of 0.9, a depth limit of 10 and a maximum energy increase of 1,000. It uses fixed coordinate
scales and tunes the step size from 0.5. The [.NET sampler][options] also adapts the scales. This prototype uses
`java.util.Random` with seeds 1702 and 10000 plus the study index for data and chain seeds respectively.
Matching .NET random streams, running full chain diagnostics and testing against [shared cases][shared] remain
separate work.

For each of the first nine studies, the JVM test compares the sampled probability of a positive gain and the width
of the central 95% interval with an independent calculation. To reproduce the reference values:

1. At each possible noise standard deviation `s`, let `n` be the size of each group, `d` the difference in means,
   `m` their midpoint and `S` the sum of squared deviations from each group's own mean.
2. Set `v = 2s²/n` and `w = s²/(2n)`. The gain at fixed noise follows a normal distribution with mean
   `25d/(25+v)` and variance `25v/(25+v)`.
3. Weight that distribution by the normal densities of `d` and `m` at mean zero with variances `25+v` and `400+w`,
   times `s^(-2(n-1)) exp(-(S/s² + s²/400)/2)`. Normalize the weights to sum to one.
4. Average the cumulative probabilities with these weights. Subtract the value at zero from one. Find the 2.5th
   and 97.5th percentiles by bisection and take their difference. A grid from 1 to 40 points gave the same rounded
   results with spacing 0.01 and 0.005.

Android checks the first study against 0.32221 and 6.97459 points. Both tests allow 0.04 in probability and
0.5 points in width for sampling error. Android also checks exact repeats of the first study, valid summaries for all
fits and zero divergences or stops at the depth limit after warm-up. These checks can catch mistakes without proving
that the chains have sampled the full distribution.

## Emulator checks

The Android 17 emulator (API 37, Google `sdk_gphone16k_arm64`) ran the two commands three times each.
These runs preceded the change to pause at the first draw. Their stop times exclude that wake-up and cannot
be compared directly with new runs. The measurements give no estimate of phone performance.

| Fits | Single (ms) | Batch (ms) | Before (KiB) | Highest reading (KiB) | Readings | Stop (µs) |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 9 | 8.570 | 47.380 | 28,222 | 28,286 | 1 | 89 |
| 9 | 8.220 | 45.264 | 28,184 | 30,104 | 1 | 273 |
| 9 | 8.546 | 44.881 | 28,183 | 28,199 | 1 | 124 |
| 1,800 | 8.609 | 10,972.149 | 28,266 | 130,474 | 213 | 55 |
| 1,800 | 8.193 | 10,902.812 | 28,235 | 136,907 | 212 | 56 |
| 1,800 | 8.073 | 10,975.512 | 28,209 | 133,105 | 213 | 56 |

All six runs passed. Each first fit gave probability 0.31525 and interval width 6.72585 points. No retained draw
reported a divergence or a stop at the depth limit. The short batches gave only one memory reading each.
An earlier development run took 38 seconds for the full batch. Emulator timings varied across builds.

[decision]: https://github.com/axiotypic/axiotypic-kotlin/issues/32
[roadmap]: https://github.com/axiotypic/axiotypic-kotlin/issues/2
[simulation]: https://github.com/axiotypic/axiotypic-dotnet/blob/f76d9050f6184514cd3bb0029ad331c074b0e738834f04e0b3e74233352c2057/samples/StudyDesigner/src/StudyDesigner.Core/Simulation/PosteriorSimulation.cs
[inputs]: https://github.com/axiotypic/axiotypic-dotnet/blob/f76d9050f6184514cd3bb0029ad331c074b0e738834f04e0b3e74233352c2057/samples/StudyDesigner/src/StudyDesigner.Core/StudyInputs.cs
[options]: https://github.com/axiotypic/axiotypic-dotnet/blob/f76d9050f6184514cd3bb0029ad331c074b0e738834f04e0b3e74233352c2057/bayesian/src/Axiotypic.Statistics.Bayesian/NutsOptions.cs
[shared]: https://github.com/axiotypic/axiotypic-dotnet/issues/2292
[nuts]: https://www.jmlr.org/papers/volume15/hoffman14a/hoffman14a.pdf
