plugins {
    alias(libs.plugins.cleaninglady.kmpLibrary)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlinx.coroutines.core)
        }
        jvmMain.dependencies {
            // Only the JsonElement tree API: no serialization compiler plugin needed.
            implementation(libs.kotlinx.serialization.json)
        }
    }
}
