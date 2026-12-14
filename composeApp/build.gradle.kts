import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

val appVersion = "1.0.0"

// --- Build info: stamps the git commit the app was built from ---

fun git(vararg args: String): Provider<String> =
    providers.exec {
        commandLine("git", *args)
        isIgnoreExitValue = true
    }.standardOutput.asText.map { it.trim() }

abstract class GenerateBuildInfo : DefaultTask() {
    @get:Input abstract val version: Property<String>
    @get:Input abstract val commit: Property<String>
    @get:Input abstract val describe: Property<String>
    @get:Input abstract val dirty: Property<Boolean>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val file = outputDir.file("cleaninglady/BuildInfo.kt").get().asFile
        file.parentFile.mkdirs()
        file.writeText(
            """
            |package cleaninglady
            |
            |object BuildInfo {
            |    const val VERSION = "${version.get()}"
            |    const val GIT_COMMIT = "${commit.get()}"
            |    const val GIT_DESCRIBE = "${describe.get()}"
            |    const val GIT_DIRTY = ${dirty.get()}
            |}
            |""".trimMargin()
        )
    }
}

val generateBuildInfo = tasks.register<GenerateBuildInfo>("generateBuildInfo") {
    version = appVersion
    commit = git("rev-parse", "HEAD").map { it.ifEmpty { "unknown" } }
    describe = git("describe", "--tags", "--always", "--dirty").map { it.ifEmpty { "unknown" } }
    dirty = git("status", "--porcelain").map { it.isNotEmpty() }
    outputDir = layout.buildDirectory.dir("generated/buildInfo/commonMain/kotlin")
}

kotlin {
    jvm()
    // As the libraries (KmpLibraryConventionPlugin.JDK): packaging bundles this JDK's runtime.
    jvmToolchain(17)

    sourceSets {
        commonMain {
            kotlin.srcDir(generateBuildInfo.map { it.outputDir })
            dependencies {
                implementation(libs.compose.runtime)
                implementation(libs.compose.foundation)
                implementation(libs.compose.material3)
                implementation(project(":core:designsystem"))
                implementation(project(":feature:dashboard"))
                implementation(project(":feature:scanner"))
                implementation(project(":feature:extraction"))
                implementation(project(":feature:classification"))
                implementation(project(":feature:settings"))
                implementation(project(":feature:cleaning"))
                implementation(project(":core:ollama"))
                implementation(project(":core:scanning"))
                implementation(project(":core:rotation"))
                implementation(project(":core:sorting"))
                implementation(project(":core:extraction"))
                implementation(project(":core:classification"))
                implementation(project(":core:database"))
                implementation(libs.androidx.lifecycle.viewmodel.compose)
                implementation(libs.kotlin.logging)
            }
        }
        jvmMain.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.kotlinx.coroutines.swing)
            implementation(libs.logback.classic)
        }
        jvmTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}

// Every module's tests run (or are up to date) before the app is packaged. Not before `run`: the launchers
// skipped them anyway (-x jvmTest), so the gate never ran where it was meant to.
val allTests = rootProject.subprojects.filter { it.buildFile.exists() }.map { "${it.path}:jvmTest" }
tasks.matching { it.name.startsWith("package") }.configureEach { dependsOn(allTests) }


compose.desktop {
    application {
        mainClass = "cleaninglady.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi)
            // Beyond the plugin's default runtime, as `./gradlew :composeApp:suggestRuntimeModules` lists them
            // (2026-12-06): SQLite over JDBC, the Ollama HTTP client, Preferences, and what the libraries use.
            // Run it again after adding a library.
            modules("java.instrument", "java.naming", "java.net.http", "java.prefs", "java.sql", "jdk.unsupported")
            packageName = "CleaningLady"
            packageVersion = appVersion
            // Made by icons/RenderIcon.java (run it again after changing the icon).
            macOS { iconFile.set(project.file("icons/icon.icns")) }
            windows { iconFile.set(project.file("icons/icon.ico")) }
            linux { iconFile.set(project.file("icons/icon.png")) }
        }
    }
}

// Run task only (not packaged): skiko data path, and a separate dev data dir outside build/
// so `gradle clean` keeps the dev database. The packaged app uses the OS default from AppDirs.
// Set at configuration time: a doFirst that reads the project broke the configuration cache on every run.
val skikoPath: String = layout.buildDirectory.dir("skiko").get().asFile.absolutePath
val devDataDir: String = rootProject.layout.projectDirectory.dir(".dev-data").asFile.absolutePath
// A provider, not jvmArgs(...): the Compose plugin sets jvmArgs itself later and would drop ours.
tasks.withType<JavaExec>().matching { it.name == "run" }.configureEach {
    // A local list: a lambda reading the script's vals would capture the script, which the configuration cache can't store.
    val args = listOf("-Dskiko.data.path=$skikoPath", "-Dcleaninglady.dataDir=$devDataDir")
    jvmArgumentProviders.add(CommandLineArgumentProvider { args })
}

