import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

/**
 * Kotlin Multiplatform library with the targets the app ships on (JVM desktop), and what every module's JVM tests
 * use: kotlin-test, coroutines-test, Logback for the log, and a headless JVM (PDFBox, ImageIO and Compose touch
 * AWT; Skiko unpacks its native library into build/ instead of ~/.skiko).
 */
class KmpLibraryConventionPlugin : Plugin<Project> {
    companion object {
        const val JDK = 17
    }

    override fun apply(target: Project) = with(target) {
        pluginManager.apply("org.jetbrains.kotlin.multiplatform")

        val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
        extensions.configure<KotlinMultiplatformExtension> {
            jvm()
            // The JDK the app is built, tested and packaged with, whatever runs Gradle.
            jvmToolchain(JDK)
            sourceSets.getByName("jvmTest").dependencies {
                implementation(libs.findLibrary("kotlin-test").get())
                implementation(libs.findLibrary("kotlinx-coroutines-test").get())
                implementation(libs.findLibrary("logback-classic").get())
            }
        }
        tasks.withType<Test>().configureEach {
            systemProperty("java.awt.headless", "true")
            systemProperty("skiko.data.path", layout.buildDirectory.dir("skiko").get().asFile.absolutePath)
        }
    }
}
