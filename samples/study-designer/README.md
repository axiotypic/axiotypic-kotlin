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
