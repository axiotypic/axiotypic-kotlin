plugins {
    // build-logic already loads this plugin from the version catalog.
    id("org.jetbrains.kotlin.jvm")
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":axiotypic-statistics"))
    testImplementation(kotlin("test"))
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlinx.serialization.json)
    testImplementation(libs.kotlin.compiler)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    val cases = rootProject.file("test-data/axiotypic-dotnet/study-designer-plans.json")
    inputs.file(cases).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("study.plans", cases.absolutePath)
}
