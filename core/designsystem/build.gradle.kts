plugins {
    alias(libs.plugins.cleaninglady.composeLibrary)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            // FileType, for the file-type badge.
            implementation(project(":core:model"))
            implementation(libs.compose.components.resources)
            api(libs.kotlinx.datetime)
        }
    }
}

compose.resources {
    packageOfResClass = "cleaninglady.core.designsystem.resources"
}
