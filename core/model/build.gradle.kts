plugins {
    alias(libs.plugins.cleaninglady.kmpLibrary)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            // BackgroundJob exposes StateFlow.
            api(libs.kotlinx.coroutines.core)
            // Document dates (classification).
            api(libs.kotlinx.datetime)
            // SerialJobQueue logs as the job's own logger.
            api(libs.kotlin.logging)
            // Reads the document types file: only the JsonElement tree API.
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}
