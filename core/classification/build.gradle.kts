plugins {
    alias(libs.plugins.cleaninglady.kmpLibrary)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":core:model"))
            // The document type is chosen by a model running in Ollama.
            api(project(":core:ollama"))
            implementation(libs.kotlin.logging)
        }
        jvmMain.dependencies {
            // Builds the answer's JSON Schema and reads the answer: only the JsonElement tree API.
            implementation(libs.kotlinx.serialization.json)
            // A photo's date: when it was taken, from its EXIF.
            implementation(libs.metadata.extractor)
            // kotlin-logging's JVM logger calls SLF4J; the app supplies Logback.
            implementation(libs.slf4j.api)
        }
        jvmTest.dependencies {
            implementation(project(":core:testing"))
        }
    }
}
