plugins {
    id("kotlin-library")
}

description = "Sampling checks for Bayesian models"

dependencies {
    implementation(project(":axiotypic-statistics"))
    testImplementation(libs.kotlinx.serialization.json)
}

tasks.test {
    inputs
        .dir(rootProject.layout.projectDirectory.dir("test-data/axiotypic-dotnet"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
}
