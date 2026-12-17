// blindspot-engine: a standalone Gradle build so other apps can consume it from source.
// Blindspot includes it with includeBuild("engine"); Ghost Kit pins this repository as a git submodule at a
// release tag and includes apps/android/engine the same way (Ghost Kit PLAN §4).
pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories { mavenCentral() }
}
rootProject.name = "blindspot-engine"
