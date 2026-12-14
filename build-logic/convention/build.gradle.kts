plugins {
    `kotlin-dsl`
}

// compileOnly: the root build puts these plugins on the classpath (`apply false`),
// so the convention plugins only need their APIs at compile time.
dependencies {
    compileOnly(libs.kotlin.gradlePlugin)
    compileOnly(libs.composeCompiler.gradlePlugin)
    compileOnly(libs.compose.gradlePlugin)
}

gradlePlugin {
    plugins {
        register("kmpLibrary") {
            id = libs.plugins.cleaninglady.kmpLibrary.get().pluginId
            implementationClass = "KmpLibraryConventionPlugin"
        }
        register("composeLibrary") {
            id = libs.plugins.cleaninglady.composeLibrary.get().pluginId
            implementationClass = "ComposeLibraryConventionPlugin"
        }
    }
}
