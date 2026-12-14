rootProject.name = "CleaningLady"

pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

include(":composeApp")
include(":core:designsystem")
include(":core:model")
include(":core:filesystem")
include(":core:database")
include(":core:scanning")
include(":core:extraction")
include(":core:ollama")
include(":core:classification")
include(":core:rotation")
include(":core:sorting")
include(":core:testing")
include(":feature:dashboard")
include(":feature:scanner")
include(":feature:extraction")
include(":feature:classification")
include(":feature:settings")
include(":feature:cleaning")
include(":tools:benchmark")
