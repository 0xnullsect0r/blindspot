pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "Blindspot"
// The shared camera engine, its own build so Ghost Kit can include it too (docs/spec/engine.md).
includeBuild("engine")
include(":app", ":core", ":car-contract", ":engine-valhalla", ":navkit", ":carkit")
