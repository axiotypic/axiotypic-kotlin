# Study Designer for Android

Plan a t test for one group against a fixed value, changes within pairs or two independent equal groups.
The size counts people, pairs or people per group, respectively. For paired data, give the standard deviation
(SD) of the changes. For two groups the test assumes the same SD in both groups. The calculations assume normal
scores or changes and independent observations across people or pairs.

## Try the example

On **Power and assurance**, choose **Use example**. This loads the
[.NET example](https://github.com/axiotypic/axiotypic-dotnet/pull/2208) with two groups of 64 people, a gain of
5 points, a score SD of 10 and an SD of 3 for plausible gains. The test looks for a gain at a significance level
of 0.025. The target is 80%.

| Measure | Question | At 64 per group | First size to reach 80% |
| --- | --- | --- | --- |
| Power | How often would the result be significant if the gain were exactly 5? | 80.1% | 64 per group |
| Assurance | How often would the study find a real gain, averaged over the plausible gains? | 66.7% | 148 per group |

The model treats plausible gains as normally distributed. A two-sided test counts either sign for power.
Assurance counts only a significant gain when the true gain is positive. About 4.8% of plausible gains in this
example are negative. A target of 98% assurance is impossible. A target of 95.2% is possible but needs more
than the search limit of 1,000,000 people per group.

The first chart shows each estimate scaled to the planned SD. The gain cutoff applies to the raw estimate
only when the observed SD matches the plan. If the observed SD doubles, the raw gain needed for significance
also doubles.

Clear **Allow for an uncertain gain**. With the gain fixed, the smallest gain detectable with 80% power is
4.99 points. Change the size to see the markers and table update. Only the latest completed plan can be copied.
**Copy report** puts Markdown and HTML on the clipboard together. The receiving app chooses which to paste.
**Show code** gives a Kotlin program that uses [axiotypic-statistics](../../axiotypic-statistics/README.md).

When you change the study design, the new design uses the values the two designs share. For example,
if you switch from two groups to paired changes, the number per group becomes the number of pairs.
Check that the SD now describes changes. Clearing **Allow for an uncertain gain** hides the SD of gains
and keeps its value for when you select it again.

Under **Names and units**, enter the outcome, its unit and what you count, in the plural.
For example, use thickness, nm and plates. Check **Plan for a decrease** if a lower value is the goal.
For a decrease of 5 nm, enter 5. The charts and code measure change in the chosen direction, so a
positive value means a decrease in this example. Changing the unit label does not convert the numbers.
A regression uses the direction of the effect in the graph.

## Plan for a meaningful change and a narrow interval

Load the example. Set **Smallest gain that matters** to 2 points. The study now succeeds only if the true
gain is at least 2 points and the test finds a significant gain. The test still compares the gain with zero.
For 80% assurance you need 189 per group. A target of 85% is out of reach because only 84.1% of plausible
gains reach 2 points. Enter zero to count every positive gain. A fixed gain hides this field.

Choose **Test for a gain or loss**, enter 0.05 for the significance level and set **Maximum interval width**
to 7 points. With 64 per group, 52.0% of studies give a 95% confidence interval at most 7 points wide,
from one end to the other. With 71 the chance is 82.8%. On **Precision by size**, the solid dot marks the
planned size. The ring marks the first size that reaches the target.

**Wrong direction** counts the share of significant results that point the other way at the expected gain.
For example, with a gain of 2 points and 20 per group, 5.3% of significant results show a loss.
Only two-sided tests show this share and the interval width. Both goals also work for a regression
from the graph. The calculation allows the predictor to vary between studies.

## Plan on another scale

A new study leaves both SD fields empty. **Use example** fills them with 10 and 3.
Enter measurements and significance levels as decimals or in scientific notation, such as `2e-10`.
The gain and its SD each have to lie between 10⁻¹⁴ and 10⁸ times the outcome SD.
The planner also checks that it can represent the chart values as finite numbers.

For two groups, turn off uncertainty and choose a two-sided test at 0.05. With a gain of `2e-10`,
an SD of `5e-10` and 99 per group, the page shows 80.0% power. The unrounded value is just under
80%, so the first size to reach 80% is 100. Changing the gain and SD to 2 and 5 gives the same results.

Choose **Enter significance in sigma** to specify the cutoff on a standard normal curve. A one-sided
test uses the probability above that cutoff. A two-sided test doubles it. The planner accepts at least
10⁻¹² per tail and a total level below 0.5. It keeps the probability and sigma entries separately.
For one group of 100 with a fixed gain of 0.6 and an SD of 1, five sigma on one side gives 73.3% power.
An 80% target needs 108. Entering the rounded probability `2.9e-7` instead would give 107.

**Study counts** opens the repeated-studies example. Move the slider to change how many of 200 independent
studies found a gain. At 160 successes the estimated rate is 80%. Its 95% Wilson interval runs from 73.9% to 85%.
The counts are hypothetical. The app does not run a simulation.

## Plan a regression from a causal graph

Open **Causal graph**. The first study asks how tutoring affects a score. Choose **Compare adjustments**.
Each choice holds a different set of variables fixed. Select a row to see what the regression would estimate
and whether it would measure the total effect. Solid teal arrows show the paths that carry the effect.
Dashed orange arrows show a path that can bias the estimate. **Adjust for** lets you choose your own set.

Try these edits on the tutoring example.

1. Clear both adjustments. The estimate rises from 0.20 to 0.36 standard deviations because prior grades affect
   both tutoring and scores. The page explains the bias and disables **Plan this study**.
2. Choose **Undo**. Open **Variables**, choose **Prior grade** and mark it unmeasured. Try measuring it or
   assigning tutoring at random. Each remedy changes the graph and its adjustments in a single undo step.
3. Restore the original example from **File**. Choose **Plan this study**. With a score SD of 10, the effect
   of 0.20 means a gain of 2 points. The planner starts with a one-sided test at 0.025. Both pages give
   85.12% power at 150 people and require 132 people for 80% power. With an SD of 1 point for plausible gains,
   the planner needs 230 people for 80% assurance.

**Regression from graph** appears in the design list after the first transfer. Choose another design and
return to the regression to use the same cause, outcome and adjustments with the latest shared values.
The planner keeps the choice of a fixed or uncertain gain and the score SD from the planning page.
It uses 10 if the SD is missing, invalid or too extreme to represent the plan.
The gain is positive even for a decrease. The regression description names the direction, the cause,
the outcome and any adjustments.
A transfer needs a valid choice, a positive spread and an absolute effect above 0.000000001 SD.

For a small study at a low significance level, the chance of finding a gain can change sharply as
the spread of the cause varies. Kotlin checks the average again at closer intervals in that range.
The .NET sample uses 48 fixed angles and can overstate power. With no adjustments, a spread of 1,
a gain of 1,000 and a one-sided level of 0.000001, four people give 91.06% power. The .NET sample
reports 92.08%. A 92% target needs five people.

Tap a variable, arrow or effect to edit it. The numbers on the arrows show effects in standard deviations,
rounded to two decimal places. The editor and saved file keep the full value. Drag a variable to move it.
To reconnect an arrow, tap its effect, close the menu and drag a circled end to another variable.
If both ends are within reach, the nearer end moves. The **Variables** and **Arrows** lists offer
the same edits with a keyboard or TalkBack. **Move** takes percentages from the left and top. Edit the question
above the graph to choose the cause and outcome. Use **File** to open a Study Designer JSON file or DAGitty
text, save JSON, start a new graph or restore the example. **Back to planner** keeps the graph without
changing the plan.

The page marks partial comparisons and lists up to 100 predicted independencies. These predictions describe
relationships you can check against data. **Copy report** includes the current choice and a short comparison
in Markdown and HTML. **Show code** on the graph or regression page uses the [sample core](core) and its
dependencies. The tests compile both programs and compare their output with the reports.

### When no adjustment works

Try opening this DAGitty text from **File**.

```text
dag {
  Tutoring [e]
  Score [o]
  Prior [latent]
  Prior -> { Tutoring Score }
  Tutoring -> Practice -> Score
}
```

Prior knowledge affects tutoring and the score. The study cannot measure it. If practice carries
the whole effect and the graph omits no common cause of practice and either tutoring or the score,
a **front-door analysis** can still answer the question.

1. Predict practice from tutoring. Keep the coefficient of tutoring.
2. Predict the score from tutoring and practice. Keep the coefficient of practice.
3. Multiply the coefficients. With the default arrows the graph predicts 0.2 × 0.2 = 0.04 SD.

With several intermediate variables, add their products. The report gives the regressions and
the coefficients that the graph predicts in a large study. The calculation uses the full values
before rounding for display. The planner gives no sample size for this method. **Plan this study**
stays disabled until a valid adjustment is available and selected.

The page checks the same rule as the [.NET sample](https://github.com/axiotypic/axiotypic-dotnet/pull/2363).
It can miss other methods, such as a front-door analysis that needs extra controls in both regressions.

## Add a study design

The sample follows the [Study Designer modules in .NET](https://github.com/axiotypic/axiotypic-dotnet/pull/2553).
The three designs for means use the same calculation with different tests and labels. The graph supplies
the regression inputs. The test project adds a study of precision without changing the app.

1. Implement `StudyKind` and give the design a unique, stable ID. Its `create` method supplies the initial
   inputs. Return `null` if another page must provide them first.
2. Implement `StudyInputs` with the checks, form and calculation. Give each field a stable key. Keep its
   text in the form even if the number is incomplete or the field is hidden. Each edit returns new inputs.
   Use `share` and `take` for values that should follow the user between designs.
3. Return a `StudyPage` with the assumptions, results and Kotlin code. The app displays the page and the core
   uses it for both report formats. Check the calculation, edits, report and generated program in tests.
4. Add the design to `StudyDesign.entries` in the order it should appear. The Android form reads the sections,
   rows, labels and controls from the design.

## Test the core

Run this command from the repository root. With JDK 17, the tests need no Android SDK or device.

```shell
./gradlew :study-designer-core:test
```

The [core](core) validates the inputs, calculates the results and supplies the chart data, table, report and code.
The tests check [the shared plans](../../test-data/axiotypic-dotnet/study-designer-plans.json) and compile and
run the Kotlin for each one. The compiler is a test dependency only.
The root `./gradlew build` runs these tests and the library tests. It does not build the Android app.

### Count outcomes from simulated studies

The core tests also read the [fixed .NET outcomes](../../test-data/axiotypic-dotnet/study-designer-simulation.json).
Each analysis has its own counts. A study claims a gain if its probability exceeds the cutoff. A narrow interval
may equal the width limit. The core counts both goals separately, how often they coincide and how often a claim
finds a true gain.

In one case, 4 of 10 studies find a true gain. Two fits fail their sampling checks. Only one of those studies has
a positive true gain, so the success rate could be 40% to 50%. The 95% Wilson limits also allow for the small
number of studies and span 16.8% to 76.3%. A software error stops the calculation. The app still uses hypothetical
counts and does not fit models on the phone.

## Edit a causal graph in the core

`GraphEditor` holds the current study and selection. You can try it without a screen.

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

DAGitty records arrows without effect sizes. Show `opened.note` so the user knows that each arrow starts at 0.2.
If the file marks several causes or outcomes, choose one of each before you read the results.
Study Designer does not estimate the joint effect of several causes. If a variable has both roles and is the
only choice for one of them, the reader keeps it in that role and leaves it out of the other list.
If every variable has a position, the reader scales each axis to the page. Otherwise it arranges the graph in rows
with each variable below its causes. **Arrange** puts up to three variables on each line. The drawing
grows to fit a long chain. After a deletion it keeps its height so that other boxes stay apart.
Choose **Arrange** to fit the drawing to the remaining variables. **Undo** restores the previous positions
and height. In crowded graphs, boxes can still hide arrows or effects. Use **Arrows** to reach them.

A graph holds up to 15 variables. Each keeps its ID when you rename or move it. Files refer to variables by
name. When you reopen a file, the reader assigns new IDs in declaration order, starting at zero.
A name cannot contain a line or paragraph separator. An arrow's effect must lie between -2 and 2, inclusive.

Use `beginDrag`, `dragTo` and `finishDrag` to move a variable in one undo step. Positions run from zero at
the top left to one at the bottom right. `cancel()` drops the preview. Undo and redo also drop any preview
before restoring the study and selection. Use `hasSameResults` to reuse an analysis after a move.

`GraphFile.read` accepts text or UTF-8 bytes up to 1,000,000 bytes. `write` saves version 1 of the .NET
`study-designer-causal-graph` format. A study can have an unfinished question or missing numbers.
`inputs.problems` lists the fields to fix before analysis. A bad file or invalid graph change raises
`GraphException` without quoting the input. A failed edit leaves the last study and history intact.

A version 1 file can include an optional `lines` count. Study Designer writes it only when the drawing
keeps more space than the graph needs. An older reader that rejects unknown fields cannot open such a
file. To share with that reader, choose **Arrange** before saving. This also moves the boxes.
On import the count must be a signed 32-bit integer or null. The app raises smaller counts to the minimum for
the graph and caps larger counts at 15.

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
| Prior grade and exam version | 0.20 | 85.12% | 132 |
| Prior grade | 0.20 | 72.94% | 178 |
| None | 0.36 | 99.56% | No recommendation |

The graph gives a direct effect of 0.12 and an effect through practice of 0.4 × 0.2. Together they
give 0.20 standard deviations. Without adjustment, the regression also picks up differences in prior
grade. Its high power concerns the biased estimate of 0.36. Adding people cannot remove that bias.
Holding exam version fixed as well as grade reduces the unexplained variation in scores.

The calculation assumes linear effects, independent normal errors and unit variance for each variable.
It uses the graph alone. A Cholesky factorization of the covariance matrix separates the variation
left after adjustment. The spread is the residual standard deviation of the outcome after fitting all
predictors divided by that of the cause after fitting the adjustment variables. With `n` people and
`k` adjustment variables, the one-sided t test uses `n - k - 2` degrees of freedom and a significance
level of 0.025. The graph searches from `k + 4` to 100,000 people.

Some studies have less variation in the cause than others, so they estimate its effect less precisely.
Both pages average power over this variation. The standard error in each study is the spread divided by
the square root of a chi-squared variable with `n - k - 1` degrees of freedom. The displayed standard
error, `spread / sqrt(n - k - 3)`, is the square root of the average squared standard error.
When the gain is uncertain, assurance also averages over plausible gains. A zero or negative gain
contributes nothing to assurance.

Assigning the cause at random can change the standard deviations of other variables. The graph
recalculates the arrows in those units and keeps their full precision so paths that cancel still cancel.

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
and their regression plans with .NET. They also compare the [Cholesky factors](../../test-data/axiotypic-dotnet/linear_algebra.json).

## Run the app

Install JDK 17, Android SDK Platform 37 and Platform Tools. Set `ANDROID_HOME` to the SDK folder, add its
`platform-tools` folder to your path and connect a device or start an emulator running Android 10 or later.

```shell
./gradlew -p samples/study-designer/app installDebug
adb shell am start -n com.axiotypic.studydesigner/.MainActivity
```

The [app](app) has its own Gradle build. It includes the root build, so you can edit the core and libraries
without publishing packages. The first build downloads dependencies. The app runs offline.

To try the version that R8 shrinks, use `installRelease` in the first command and launch it the same way.
Both builds use the local debug key. CI launches the shrunk app on Android 10 and a current Android version
and checks that the planning page opens.

Select **Open source licenses** to read the MIT license and the dependency licenses and notices.
The build collects the Apache Commons license files and notices from the jars that each build uses.

## Check the page on Android

On a test emulator, use a 320 dp wide screen. With the debug app installed, run the following commands.
The test loads the example by touch, draws the charts and checks the table, accessible labels and both clipboard
formats. It clears the size, checks that the old results cannot be copied, then enters a new size with the keyboard.
On the graph it cancels and completes a drag, checks undo and redo, applies both remedies, saves and opens
a file, checks the clipboard and uses Enter to transfer the tutoring study. It also removes an arrow from a
15-variable chain, taps the effect on a short arrow and drags each end to another variable.

```shell
./gradlew -p samples/study-designer/app installDebugAndroidTest
adb shell am instrument -w com.axiotypic.studydesigner.test/com.axiotypic.studydesigner.PlanTest
```

Look for `result=passed`. CI runs this test on Android 10 and a current Android version. Also try TalkBack on
each version. Use Tab and Enter or swipe and double-tap to load the example, edit a field and copy the report.
Check that each field has a label, each chart has a text explanation and each table row names the size and chances.
On the graph, check the question, the description of the highlighted paths and the lists of variables and
arrows. Edit an effect, check the updated results, then choose a remedy and check where focus goes.

## Time a full plan on a phone

Install the release build. For each run, force a fresh start so that the planner cannot reuse a previous curve.

```shell
adb shell am start -S -W -n com.axiotypic.studydesigner/.MainActivity
adb logcat -T 1 -s StudyDesigner:I
```

Choose **Use example** once. Record the `Plan ready in … ms` line, phone model and Android version. Repeat five
times and report the median and range. The time starts when the page submits valid inputs and ends when it sets
the results on the page. It includes the size searches, chart data and report. It excludes app startup and the
time Android takes to paint the next frame.

## Time a graph on a phone

Save this 15-variable DAGitty example as `study.txt` on the phone. It has 13 possible adjustments. The page
compares a subset and marks the list as partial.

```text
dag { T [e] Y [o] T -> Y A B C D E F G H I J K L M }
```

Use the same release build and commands as for the full plan. Open **Causal graph**, then **File** and
**Open JSON or DAGitty**. Choose the file and record the `Graph ready (15 variables)` line. This measures
the time from submitting the graph until the page sets the results. It excludes file access and drawing.
Restart the app before each of five runs. Record the phone model, Android version, median and range.
