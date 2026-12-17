// Pure Kotlin: the avoidance planner, navigation, GPX,
// search parsing and the Valhalla request/response JSON. No Android, so it is tested on the JVM.
plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.serialization")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    // The camera model, feed, merge, geometry, index, zones and scoring (the engine/ included build).
    api("dev.nullsect0r:blindspot-engine")
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
}

tasks.test {
    // Integration tests against a local Valhalla (pipeline fixture) run only when it is up.
    systemProperty("valhalla.url", System.getProperty("valhalla.url") ?: "")
    systemProperty("fixtures.dir", System.getProperty("fixtures.dir") ?: rootProject.file("../../pipeline/fixtures").absolutePath)
}
