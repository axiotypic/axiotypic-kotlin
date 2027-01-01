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

Clear **Allow for an uncertain gain**. With the gain fixed, the smallest gain detectable with 80% power is
4.99 points. Change the size to see the markers and table update. Only the latest completed plan can be copied.
**Copy report** puts Markdown and HTML on the clipboard together. The receiving app chooses which to paste.
**Show code** gives a Kotlin program that uses [axiotypic-statistics](../../axiotypic-statistics/README.md).

**Study counts** opens the repeated-studies example. Move the slider to change how many of 200 independent
studies found a gain. At 160 successes the estimated rate is 80%. Its 95% Wilson interval runs from 73.9% to 85%.
The counts are hypothetical. The app does not run a simulation.

## Test the core

Run these commands from the repository root. With JDK 17, the tests need no Android SDK or device.

```shell
./gradlew :study-designer-core:test
```

The [core](core) validates the inputs, calculates the results and supplies the chart data, table, report and code.
The tests check [the shared plans](../../test-data/axiotypic-dotnet/study-designer-plans.json) and compile and
run the Kotlin for each one. The compiler is a test dependency only.
The root `./gradlew build` runs these tests and the library tests. It does not build the Android app.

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
and checks that the planning page opens.

Select **Open source licenses** to read the MIT license and the dependency licenses and notices.
The build collects the Apache Commons license files and notices from the jars that each build uses.

## Check the page on Android

On a test emulator, use a 320 dp wide screen. With the debug app installed, run the following commands.
The test loads the example by touch, draws the charts and checks the table, accessible labels and both clipboard
formats. It clears the size, checks that the old results cannot be copied, then enters a new size with the keyboard.

```shell
./gradlew -p samples/study-designer/app installDebugAndroidTest
adb shell am instrument -w com.axiotypic.studydesigner.test/com.axiotypic.studydesigner.PlanTest
```

Look for `result=passed`. CI runs this test on Android 10 and a current Android version. Also try TalkBack on
each version. Use Tab and Enter or swipe and double-tap to load the example, edit a field and copy the report.
Check that each field has a label, each chart has a text explanation and each table row names the size and chances.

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
