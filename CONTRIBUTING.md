# Contribute a change

For a bug, [open an issue](https://github.com/axiotypic/axiotypic-kotlin/issues/new/choose) or go straight to a pull
request. For a feature or a change to a public API, open an issue first and wait until a maintainer agrees. For a security
problem, follow the [security policy](SECURITY.md) instead.

## Set up

Install a JDK, version 17 or later, and Git 2.30 or later, which can read commit IDs of 64 characters. Then:

```shell
./gradlew build
```

This does what CI does, except for the checks of Markdown and spelling and the scan for security problems. It downloads
JDK 17 if you have another version. The parts are:

| Command | What it does |
| --- | --- |
| `./gradlew build` | Compiles the libraries, runs the tests and makes every check |
| `./gradlew test` | Runs the tests |
| `./gradlew format` | Corrects the format and style of the Kotlin files, where it can |
| `./gradlew updateKotlinAbi` | Updates the records of the public APIs. Run it on its own, before `build`. |
| `./gradlew checkAndroidApi` | Checks that the oldest supported version of Android has what the libraries use |
| `pnpm install`, then `pnpm lint` | Checks Markdown and spelling. This needs Node.js 26 and [pnpm](https://pnpm.io/installation). |

`build-logic` holds the build that every library shares.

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
- **Kotlin version.** Keep to Kotlin 2.4 until apps can read libraries that a later version compiled. The catalog says
  what stops them.
- **Errors.** A message says where a problem is. It never contains the data, which can be personal.
- **Tests.** A bug fix needs a test that fails without it.
- **Commits and pull requests.** Use [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/), with the
  library as the scope, such as `fix(data-frames): …`. Mark a breaking change with `!` and explain it in the body. If AI
  wrote any of a pull request, say so in its description.

`docs/agents`, the skills, the files in `build-logic/src` and some files at the root are copies from
[axiotypic/standards](https://github.com/axiotypic/standards), which a check in CI protects. Change them there.

## Test data from .NET

`test-data/axiotypic-dotnet` holds files from axiotypic-dotnet, and `source.json` names them and the commit. Both
repositories test them. To change a case, change it there first. After it merges, copy the files from that commit, and
write its ID in `source.json`.

## Add a library

1. Copy `build.gradle.kts` from `axiotypic-data-frames` to a folder with the name of the library, and change the
   description and the dependencies.
2. Add the library to `settings.gradle.kts`, and to the table in [README.md](README.md).
3. Write its `README.md`, then run `./gradlew updateKotlinAbi`.

Every library shares the version in `gradle.properties`, which follows [Semantic Versioning](https://semver.org). Before
1.0.0, a breaking change or a feature raises the second number, and a fix raises the third.
