plugins {
    alias(libs.plugins.cleaninglady.kmpLibrary)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":core:model"))
            api(project(":core:filesystem"))
            // Moving files rescans the folder and shares the scan's work lock.
            api(project(":core:scanning"))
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
