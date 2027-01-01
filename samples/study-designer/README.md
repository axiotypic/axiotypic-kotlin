# Study Designer for Android

This first example shows how to report the results of repeated studies. Move the slider to change how many of
200 independent studies found a gain. At 160 successes the estimated rate is 80%. Its 95% Wilson confidence
interval runs from 73.9% to 85%.

The counts are hypothetical. The app does not run a simulation. The power and causal graph pages of
[Study Designer for .NET](https://github.com/axiotypic/axiotypic-dotnet/pull/2226) are still to come.

## Test the core

Run these commands from the repository root. With JDK 17, the tests need no Android SDK or device.

```shell
./gradlew :study-designer-core:test
```

The [core](core) holds the inputs, calculations and text for the report. It uses
[`wilsonInterval`](../../axiotypic-statistics/README.md) from this checkout.
The root `./gradlew build` runs these tests and the library tests. It does not build the Android app.

## Edit a causal graph in the core

`GraphEditor` holds the current study and selection. The Android graph screen will use this code in
[#40](https://github.com/axiotypic/axiotypic-kotlin/issues/40). You can try it without a screen.

```kotlin
import com.axiotypic.studydesigner.causal.GraphEditor
import com.axiotypic.studydesigner.causal.GraphFile

val opened = GraphFile.read("dag { Tutoring [e] Score [o] Tutoring -> Score }")
val editor = GraphEditor(opened.inputs)
val grade = editor.addVariable()
editor.rename(grade, "Prior grade")
editor.addArrow(grade, 0, 0.4)
editor.addArrow(grade, 1, 0.4)
editor.setAdjusted(grade, true)
editor.setPlan(people = 150.0, targetPercent = 80.0)
val saved = GraphFile.write(editor.inputs)
```

DAGitty has no effects. Show `opened.note` so the user knows that each arrow starts at 0.2. If every variable
has a position, the reader scales each axis to the page. Otherwise it places each variable below its causes.
The graph can hold 15 variables. Each keeps its ID when you rename it. An arrow's effect must lie between
-2 and 2, inclusive.

Use `beginDrag`, `dragTo` and `finishDrag` to move a variable in one undo step. Positions run from zero at
the top left to one at the bottom right. `cancel()` drops the preview. Undo and redo also drop any preview
before restoring the study and selection. Use `hasSameResults` to reuse an analysis after a move.

`GraphFile.read` accepts text or UTF-8 bytes up to 1,000,000 bytes. `write` saves version 1 of the .NET
`study-designer-causal-graph` format. A study can have an unfinished question or missing numbers.
`inputs.problems` lists the fields to fix before analysis. A bad file or invalid graph change raises
`GraphException` without quoting the input. A failed edit leaves the last study and history intact.

The core tests read the [shared file cases](../../test-data/axiotypic-dotnet/study-designer-files.json)
at the revision in [source.json](../../test-data/axiotypic-dotnet/source.json). They compare the saved
content, the reasons for refusing files and the line and column of DAGitty errors.

## Compare adjustments in the core

Which variables should a study hold fixed to estimate the total effect of tutoring on a score?
The example assumes that prior grade affects both tutoring and the score. Exam version also affects
the score. Use the same graph to compare all 32 ways of adjusting for the five other variables.

```kotlin
import com.axiotypic.studydesigner.causal.CausalAnalyst
import com.axiotypic.studydesigner.causal.tutoringStudy

val study = tutoringStudy()
val result = CausalAnalyst().analyze(study)
val best = checkNotNull(result.best)
best.adjusted.map { study.graph[it].name } // [Prior grade, Exam version]
best.peopleNeeded // 132
result.choices.first { it.adjusted.isEmpty() }.coefficient // about 0.36
```

| Variables held fixed | Expected coefficient | Power at 150 people | People for 80% power |
| --- | ---: | ---: | ---: |
| Prior grade and exam version | 0.20 | 85.13% | 132 |
| Prior grade | 0.20 | 72.74% | 178 |
| None | 0.36 | 99.64% | No recommendation |

The graph gives a direct effect of 0.12 and an effect through practice of 0.4 × 0.2. Together they
give 0.20 standard deviations. Without adjustment, the regression also picks up differences in prior
grade. Its high power concerns the biased estimate of 0.36. Adding people cannot remove that bias.
Holding exam version fixed as well as grade reduces the unexplained variation in scores.

The calculation assumes linear effects, independent normal errors and unit variance for each variable.
It uses the graph alone. A Cholesky factorization of the covariance matrix separates the variation
left after adjustment. The spread is the residual standard deviation of the outcome after fitting all
predictors divided by that of the cause after fitting the adjustment variables. With `n` people and
`k` adjustment variables, the one-sided t test uses `spread / sqrt(n - k - 3)` as its planned standard
error, `n - k - 2` degrees of freedom and a significance level of 0.025. The size search runs from
`k + 4` to 100,000 people.

Check `choice.isValid` even when the coefficient agrees with the total effect. The graph decides
validity. If any variable has less than 0.1% unexplained variance, `result.impossible` identifies it.
The graph checks still run and the estimates are absent. If no measured choice works, `result.remedies`
offers changes that would work, such as measuring a hidden cause or assigning tutoring at random.

With more than ten eligible variables, the core checks the current choice, the empty choice, each
variable alone, up to 50 minimal sets, the optimal set when available and the measured ancestors of
either endpoint that do not follow from the cause. Check `hasAllChoices` before assuming that the
best choice wins over every subset. The core returns up to 100 predicted independencies and marks
that list separately with `hasAllPredictions`.

The tests compare the [shared analyses](../../test-data/axiotypic-dotnet/study-designer-graphs.json)
and [Cholesky factors](../../test-data/axiotypic-dotnet/linear_algebra.json) with .NET.

## Run the app

Install Android SDK Platform 37 and Platform Tools. Set `ANDROID_HOME` to the SDK folder, add its
`platform-tools` folder to your path and connect a device or start an emulator running Android 10 or later.

```shell
./gradlew -p samples/study-designer/app installDebug
adb shell am start -n com.axiotypic.studydesigner/.MainActivity
```

The [app](app) has its own Gradle build. It includes the root build, so you can edit the core and libraries
without publishing packages. The first build downloads dependencies. The app runs offline.

To try the version that R8 shrinks, use `installRelease` in the first command and launch it the same way.
Both builds use the local debug key. CI launches the shrunk app on Android 10 and a current Android version
and checks that the example appears.

Select **Open source licenses** to read the MIT license and the dependency licenses and notices.
The build collects the Apache Commons license files and notices from the jars that each build uses.
