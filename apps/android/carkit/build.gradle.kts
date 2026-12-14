// docs/spec/library.md: reusable Android Auto pieces (shared with Lapboard). A composable drawn on the car's map
// surface with the car's gestures, maneuvers and lanes in Android Auto's terms, the trip for NavigationManager,
// navigate-intent parsing. Each app keeps its own screens.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.nullsect0r.blindspot.carkit"
    compileSdk = 36
    defaultConfig { minSdk = 29 }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    api(project(":core"))
    // Android Auto (Car App Library, AndroidX, open source; no Google Play services).
    api("androidx.car.app:app:1.7.0")
    val bom = platform("androidx.compose:compose-bom:2025.12.00")
    implementation(bom)
    api("androidx.compose.ui:ui")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    // The map drawn on the car surface.
    api("org.maplibre.gl:android-sdk:13.8.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation(kotlin("test"))
}
