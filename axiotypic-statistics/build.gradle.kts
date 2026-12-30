plugins {
    id("kotlin-library")
}

description = "Statistics that give the same results as Axiotypic for .NET"

dependencies {
    // Keep its types out of the public API, so that it can be replaced.
    implementation(libs.commons.statistics.distribution)
    testImplementation(libs.kotlinx.serialization.json)
}

tasks.test {
    inputs
        .file(rootProject.layout.projectDirectory.file("test-data/axiotypic-dotnet/distributions.json"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

// `checkAndroidApi` reads only the classes of this library. An update of Commons could need a newer version of Android.
val checkCommonsAndroidApi =
    tasks.register<CheckAndroidApi>("checkCommonsAndroidApi") {
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        description = "Checks that Android has every part of the Java library that Apache Commons uses."
        classes.from(configurations.runtimeClasspath.map { files -> files.filter { it.name.startsWith("commons-") } })
        signature.from(configurations.named("androidSignatureFiles"))
    }

tasks.check {
    dependsOn(checkCommonsAndroidApi)
}
