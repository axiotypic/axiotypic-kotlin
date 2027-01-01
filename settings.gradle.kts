pluginManagement {
    includeBuild("build-logic")
}

plugins {
    // Downloads the JDK that the build uses, if this computer has none.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
    }
}

rootProject.name = "axiotypic-kotlin"
include("study-sampling-benchmark")
project(":study-sampling-benchmark").projectDir = file("samples/study-designer/benchmark")

include("axiotypic-data-frames")
include("axiotypic-statistics")
