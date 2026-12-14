// docs/spec/library.md: the Android side of Blindspot's engine, shared with Lapboard. Region packs (download,
// verify, unpack, camera deltas), on-device routing, the camera set, offline search, HTTP, location and voice.
// No screens and no app state: an app implements NavkitHost and draws its own UI.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "dev.nullsect0r.blindspot.navkit"
    compileSdk = 36
    defaultConfig {
        minSdk = 29
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.isReturnDefaultValues = true
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    api(project(":core"))
    api(project(":engine-valhalla"))
    api("androidx.work:work-runtime-ktx:2.10.5")
    api("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    // Pack manifest signatures (Ed25519) on Android 10+.
    implementation("org.bouncycastle:bcprov-jdk18on:1.80")
    // FTS5 for the search packs (the platform SQLite lacks it).
    api("net.zetetic:sqlcipher-android:4.21.0")
    implementation("androidx.sqlite:sqlite:2.5.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation(kotlin("test"))
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("androidx.test:core-ktx:1.7.0")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
