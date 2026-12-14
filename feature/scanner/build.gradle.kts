plugins {
    alias(libs.plugins.cleaninglady.composeLibrary)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(project(":core:designsystem"))
            implementation(project(":core:scanning"))
            implementation(project(":core:rotation"))
            implementation(libs.androidx.lifecycle.viewmodel.compose)
            // decodeToImageBitmap, for image previews.
            implementation(libs.compose.components.resources)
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
