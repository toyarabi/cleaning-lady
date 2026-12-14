plugins {
    alias(libs.plugins.cleaninglady.composeLibrary)
}

// Fixtures for the other modules' JVM tests only (jvmTest dependencies); never on the app's classpath.
kotlin {
    sourceSets {
        jvmMain.dependencies {
            api(project(":core:model"))
            api(project(":core:database"))
            api(project(":core:scanning"))
            api(project(":core:filesystem"))
            // The theme the render tests draw in.
            implementation(project(":core:designsystem"))
            api(libs.kotlin.test)
            api(libs.kotlinx.coroutines.test)
        }
    }
}
