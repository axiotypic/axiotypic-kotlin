# Contribute a change

For a bug, [open an issue](https://github.com/axiotypic/axiotypic-kotlin/issues/new/choose) or go straight to a pull
request. For a feature or a change to a public API, open an issue first and wait until a maintainer agrees. For a security
problem, follow the [security policy](SECURITY.md) instead.

## Set up

Install a JDK, version 17 or later, and Git 2.30 or later, which can read commit IDs of 64 characters. Then:

```shell
./gradlew build
```

The root build checks the libraries, the Study Designer core and the sampling benchmark. Gradle downloads JDK 17 if
it cannot find one. CI also builds the Android apps, runs device tests, checks Markdown, spelling and shared standards,
and runs CodeQL.

| Command | What it does |
| --- | --- |
| `./gradlew build` | Compiles the Kotlin code, runs the JVM tests and checks formatting, public APIs and Android compatibility |
| `./gradlew test` | Runs the JVM tests |
| `./gradlew publishAllPublicationsToBuildRepository` | Writes the library packages to `build/repository` for local checks |
| `./gradlew format` | Corrects the format and style of the Kotlin files, where it can |
| `./gradlew updateKotlinAbi` | Updates the records of the public APIs. Run it on its own, before `build`. |
| `./gradlew checkAndroidApi` | Checks that the oldest supported version of Android has what the libraries use |
| `./gradlew -p android-test testOnAndroid` | Runs the tests on Android. [It needs a device](#test-on-android). |
| `pnpm install`, then `pnpm lint` | Checks Markdown and spelling. This needs Node.js 26 and [pnpm](https://pnpm.io/installation). |

`build-logic` holds the build that every library shares.

## Test on Android

`android-test` is an app that tests the libraries on a device. It is a build of its own, so that the libraries build
without the Android SDK. CI runs it on Android 10 and on a current version.

1. Install JDK 17. The Android builds use it even when Gradle runs on a newer JDK.
2. Install Android SDK Platform 36 and Platform Tools, for example with
   [Android Studio](https://developer.android.com/studio). Set `ANDROID_HOME` to the SDK folder.
   The [Study Designer app](samples/study-designer/README.md#run-the-app) also needs Platform 37.
3. Start an emulator, or connect a phone with USB debugging turned on.
4. Run `./gradlew -p android-test testOnAndroid`.

It runs two checks:

- **The tests of every library.** The JUnit 6 launcher needs Java modules, which Android lacks. Instead,
  `LibraryTests.kt` runs `@Test` methods and `@TestFactory` methods that return a list of dynamic tests.
  It rejects other JUnit annotations on methods. Give each test class its own file with the same name and a path
  that matches its package. The Android build uses that path to find the class.
- **An app that R8 has shrunk.** `AppTest.kt` uses the libraries as an app does.

The [Study Designer sampling experiment](samples/study-designer/benchmark/README.md) uses a separate build of the
test app. Run it by hand to measure the time and memory a phone needs for simulated studies.

## Rules

- **Public API.** `<library>/api/<library>.api` records what a library exports. After a change, run
  `./gradlew updateKotlinAbi` and commit the file, so that a reviewer sees it.
- **Android.** The libraries are plain Kotlin, so that their tests run without a device. Do not use an Android class.
- **Same behavior as .NET.** A library with a counterpart in
  [axiotypic-dotnet](https://github.com/axiotypic/axiotypic-dotnet) gives the same results. Where Kotlin cannot, the
  library's README says so and a test covers it.
- **Dependencies.** A library has none at run time but kotlinx.serialization unless a maintainer agrees. They agreed to
  Apache Commons Statistics for `axiotypic-statistics` only, and its types stay out of the public API.
  `gradle/libs.versions.toml` holds the version of each tool and dependency.
- **Updates.** Dependabot opens a pull request each month for Gradle and its dependencies, one for the linters and one for
  the actions. It leaves out axiotypic/standards.
- **Kotlin version.** Keep to Kotlin 2.4 until apps can read libraries that a later version compiled. The catalog says
  what stops them. When you change to a later version, also change `.github/dependabot.yml`, which refuses Kotlin 2.5.
- **Errors.** A message says where a problem is. It never contains the data, which can be personal.
- **Tests.** A bug fix needs a test that fails without it.
- **Commits and pull requests.** Use [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/), with the
  library as the scope, such as `fix(data-frames): …`. Mark a breaking change with `!` and explain it in the body. If AI
  wrote any of a pull request, say so in its description.

`docs/agents`, the skills, the files in `build-logic/src` and some files at the root are copies from
[axiotypic/standards](https://github.com/axiotypic/standards), which a check in CI protects. Change them there.

## Test data from .NET

Both repositories test the files in [test-data/axiotypic-dotnet](test-data/axiotypic-dotnet).
[source.json](test-data/axiotypic-dotnet/source.json) records their paths and source commits. Change a case in
axiotypic-dotnet first. After it merges, copy the files from that commit and record its ID with those paths.
Use `additionalSources` for groups of files from different commits.

## Add a library

1. Copy `build.gradle.kts` from `axiotypic-data-frames` to a folder with the name of the library, and change the
   description and the dependencies.
2. Add the library to `settings.gradle.kts`, and to the table in [README.md](README.md).
3. Write its `README.md`, then run `./gradlew updateKotlinAbi`.
4. Use the library in `AppTest.kt` in `android-test`, so that CI tries it after R8 has shrunk it.

Every library shares the version in `gradle.properties`, which follows [Semantic Versioning](https://semver.org). Before
1.0.0, a breaking change or a feature raises the second number, and a fix raises the third.
