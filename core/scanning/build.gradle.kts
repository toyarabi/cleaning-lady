plugins {
    alias(libs.plugins.cleaninglady.kmpLibrary)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":core:model"))
            api(project(":core:filesystem"))
            implementation(libs.kotlin.logging)
        }
        jvmMain.dependencies {
            // kotlin-logging's JVM logger calls SLF4J; the app supplies Logback.
            implementation(libs.slf4j.api)
        }
    }
}
