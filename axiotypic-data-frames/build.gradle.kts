plugins {
    id("kotlin-library")
    id("org.jetbrains.kotlin.plugin.serialization")
}

description = "Reads and writes data frames in the JSON format of Axiotypic.DataFrames"

dependencies {
    api(libs.kotlinx.serialization.json)
}

tasks.test {
    inputs
        .dir(rootProject.layout.projectDirectory.dir("test-data/axiotypic-dotnet"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
}
