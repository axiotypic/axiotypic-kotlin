# axiotypic-kotlin

Kotlin libraries for Android apps that share data and calculations with
[axiotypic-dotnet](https://github.com/axiotypic/axiotypic-dotnet). Both projects test against the
[same examples](test-data/axiotypic-dotnet). Each library's guide describes its scope and any known differences.

| Library | What it does |
| --- | --- |
| [`axiotypic-causal`](axiotypic-causal/README.md) | Builds and reads causal graphs, checks adjustment sets for total effects and finds conditional independencies |
| [`axiotypic-data-frames`](axiotypic-data-frames/README.md) | Reads and writes typed columns, categories and labels in the Axiotypic data frame JSON format |
| [`axiotypic-statistics`](axiotypic-statistics/README.md) | Summarizes samples, estimates rates and straight lines with confidence intervals, and plans t tests for power or assurance |
| [`axiotypic-statistics-bayesian`](axiotypic-statistics-bayesian/README.md) | Checks whether the draws from a Bayesian fit agree across chains and give enough information |

The libraries have not reached version 1.0.0, so a new release can change an API. The
[release notes](https://github.com/axiotypic/axiotypic-kotlin/releases) describe each breaking change.

## Use a library

The libraries are not in a Maven repository yet. You can build them with your app instead. Clone this repository next to
it, then add this line to the app's `settings.gradle.kts`:

```kotlin
includeBuild("../axiotypic-kotlin")
```

Then add a library to the `dependencies` of a module. Gradle takes it from the clone, whatever version you give:

```kotlin
implementation("com.axiotypic:axiotypic-data-frames:0.1.0")
```

All libraries share one version. If you use several, give them all the same version. Only the latest release is supported.

## What the libraries need

- Android 10 (API level 29) or later. They are plain Kotlin, so they also run on Java 17 or later.
- Kotlin 2.4 or later.

## Try an Android sample

[Study Designer](samples/study-designer/README.md) plans t tests for one group, paired changes or two equal groups.
You can edit a causal graph, compare which variables to hold fixed and plan a regression. A separate example
shows how precisely a count of successful studies estimates the chance of success. The Kotlin core runs on Java 17
without an Android SDK.

## Contribute

See the [contributor guide](CONTRIBUTING.md) and the [security policy](SECURITY.md). The code has the
[MIT license](LICENSE).
