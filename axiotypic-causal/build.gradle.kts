plugins {
    id("kotlin-library")
}

description = "Causal graphs and DAGitty input for Android"

dependencies {
    testImplementation(libs.kotlinx.serialization.json)
}

tasks.test {
    inputs
        .dir(rootProject.layout.projectDirectory.dir("test-data/axiotypic-dotnet"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
}
