import java.util.zip.ZipFile

buildscript {
    dependencies {
        // Use the same Kotlin compiler as the core.
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.axiotypic.studydesigner"
    compileSdk = 37
    defaultConfig {
        minSdk = 29
        targetSdk = 37
        testInstrumentationRunner = "com.axiotypic.studydesigner.PlanTest"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // This sample is only for local installation and tests.
            signingConfig = signingConfigs["debug"]
        }
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(libs.study.designer.core)
}

// Commons ships distinct license appendices and notices in files with the same names.
// Collect them from the resolved jars so that the app can display them offline.
androidComponents {
    onVariants { variant ->
        val jars =
            variant.runtimeConfiguration.incoming.artifactView {
                componentFilter { it is ModuleComponentIdentifier }
            }
        val notices =
            tasks.register<WriteNotices>("write${variant.name.replaceFirstChar { it.uppercase() }}Notices") {
                license.set(layout.projectDirectory.file("../../../LICENSE"))
                dependencies.from(jars.files)
            }
        variant.sources.assets?.addGeneratedSourceDirectory(notices, WriteNotices::output)
    }
}

abstract class WriteNotices : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val license: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val dependencies: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun write() {
        val texts = linkedSetOf<String>()
        for (jar in dependencies.filter { it.extension == "jar" }.sortedBy { it.name }) {
            ZipFile(jar).use { zip ->
                for (path in listOf("META-INF/NOTICE", "META-INF/LICENSE")) {
                    val entry = zip.getEntry(path)
                    check(entry != null || !jar.name.startsWith("commons-")) { "Missing $path in ${jar.name}" }
                    if (entry != null) texts += zip.getInputStream(entry).bufferedReader().use { it.readText() }
                }
            }
        }
        check(texts.isNotEmpty()) { "No dependency notices found." }
        output.file("licenses.txt").get().asFile.printWriter().use { writer ->
            writer.println(license.get().asFile.readText())
            writer.println(
                "Kotlin standard library, kotlinx.serialization, JetBrains annotations and Apache Commons use the Apache License 2.0.",
            )
            for (text in texts) {
                writer.println()
                writer.println(text)
            }
        }
    }
}
