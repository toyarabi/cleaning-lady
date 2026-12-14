plugins {
    alias(libs.plugins.cleaninglady.kmpLibrary)
}

/**
 * Times the app's own Ollama code (GLM-OCR of images, then classification) on a folder of images
 * against one Ollama server, with the settings saved in the app. Not part of the app, no tests:
 *
 *   ./gradlew :tools:benchmark:ollamaBenchmark --offline --args="--url http://localhost:11434 --dir /path/to/images --out server.json"
 */
kotlin {
    sourceSets {
        jvmMain.dependencies {
            // The same classes and saved settings the app uses (AppGraph, PreferencesSettings).
            implementation(project(":composeApp"))
            implementation(project(":core:extraction"))
            implementation(project(":core:classification"))
            implementation(project(":core:ollama"))
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            runtimeOnly(libs.logback.classic)
        }
    }
}

val benchMain = kotlin.jvm().compilations.getByName("main")

tasks.register<JavaExec>("ollamaBenchmark") {
    group = "verification"
    description = "Times GLM-OCR + classification of a folder of images against one Ollama server."
    classpath = files(benchMain.output.allOutputs, benchMain.runtimeDependencyFiles)
    dependsOn(benchMain.compileTaskProvider)
    mainClass = "cleaninglady.tools.benchmark.OllamaBenchmarkKt"
    systemProperty("java.awt.headless", "true")
    // Relative --dir / --out paths are read from where Gradle was started.
    workingDir = rootProject.projectDir
}
