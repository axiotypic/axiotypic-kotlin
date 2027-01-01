plugins {
    // build-logic already loads this plugin from the version catalog.
    id("org.jetbrains.kotlin.jvm")
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":axiotypic-causal"))
    implementation(project(":axiotypic-statistics"))
    implementation(libs.kotlinx.serialization.json)
    testImplementation(kotlin("test"))
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.compiler)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    val cases =
        rootProject.fileTree("test-data/axiotypic-dotnet") {
            include("linear_algebra.json", "study-designer-*.json")
        }
    inputs.files(cases).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("study.plans", rootProject.file("test-data/axiotypic-dotnet/study-designer-plans.json").absolutePath)
}
