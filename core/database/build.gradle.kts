plugins {
    alias(libs.plugins.cleaninglady.kmpLibrary)
    alias(libs.plugins.sqldelight)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":core:model"))
            implementation(libs.sqldelight.runtime)
            implementation(libs.sqldelight.coroutines)
            implementation(libs.kotlin.logging)
        }
        jvmMain.dependencies {
            implementation(libs.sqldelight.sqliteDriver)
            // kotlin-logging's JVM logger calls SLF4J; the app supplies Logback.
            implementation(libs.slf4j.api)
        }
    }
}

sqldelight {
    databases {
        create("CleaningLadyDatabase") {
            packageName = "cleaninglady.core.database.db"
            // 3.24+ for ON CONFLICT ... DO UPDATE (upsert).
            dialect(libs.sqldelight.sqliteDialect)
        }
    }
}
