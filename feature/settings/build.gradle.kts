plugins {
    alias(libs.plugins.cleaninglady.composeLibrary)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(project(":core:designsystem"))
            implementation(project(":core:model"))
            implementation(project(":core:ollama"))
            implementation(libs.androidx.lifecycle.viewmodel.compose)
            implementation(libs.kotlin.logging)
        }
        jvmMain.dependencies {
            // kotlin-logging's JVM logger calls SLF4J; the app supplies Logback.
            implementation(libs.slf4j.api)
        }
        jvmTest.dependencies {
            implementation(project(":core:testing"))
        }
    }
}
