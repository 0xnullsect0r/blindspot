// The shared camera engine (pure Kotlin, no Android): the camera model, the camera-feed parser/writer and delta,
// the merge rule, geometry, CameraIndex/RTree, zones and exposure scoring. Changes here go through Blindspot's CI
// first, then get a tag; Ghost Kit consumes tags (docs/spec/engine.md).
plugins {
    id("org.jetbrains.kotlin.jvm") version "2.3.21"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.3.21"
}

group = "dev.nullsect0r"
version = "1.0.0"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
}
