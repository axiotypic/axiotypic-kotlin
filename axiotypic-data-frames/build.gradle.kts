plugins {
    id("kotlin-library")
    id("org.jetbrains.kotlin.plugin.serialization")
}

description = "Reads and writes the JSON of Axiotypic data frames, with every value exact"

dependencies {
    api(libs.kotlinx.serialization.json)
}

tasks.test {
    inputs
        .dir(rootProject.layout.projectDirectory.dir("test-data/axiotypic-dotnet"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
}
