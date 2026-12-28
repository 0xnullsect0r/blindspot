plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
    id("io.github.takahirom.roborazzi")
}

// Set by CI from the release tag (v1.2.3 -> 1.2.3, code 10203).
val appVersion = System.getenv("BLINDSPOT_VERSION") ?: "0.1.0"
val appVersionCode = (System.getenv("BLINDSPOT_VERSION_CODE") ?: "1").toInt()
// The release key comes from the environment; without it the build is signed with the debug key.
val keystore = System.getenv("ANDROID_KEYSTORE_FILE")?.takeIf { it.isNotEmpty() }

android {
    namespace = "dev.nullsect0r.blindspot"
    compileSdk = 36
    ndkVersion = "28.2.13676358" // strips the native libraries' debug symbols (Valhalla's are ~130 MB per ABI)

    defaultConfig {
        applicationId = "dev.nullsect0r.blindspot"
        minSdk = 29
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = appVersionCode
        versionName = appVersion
        // Phones (arm64, older arm) and the x86_64 emulator. 32-bit x86 has no Android 10+ phones worth a 100 MB library.
        ndk { abiFilters += setOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        // docs/spec/packs.md; Settings → Advanced can point elsewhere (self-hosting).
        buildConfigField("String", "PACK_SERVER", "\"https://blindspot.aricummings.com/downloads/blindspot/packs/\"")
        buildConfigField("String", "SITE", "\"https://blindspot.aricummings.com\"")
        buildConfigField("String", "REPO", "\"0xnullsect0r/blindspot\"")
        // OpenStreetMap OAuth 2 app (public client, PKCE). Empty = editing shows "not configured".
        // Public OAuth 2 client (PKCE, no secret) registered on openstreetmap.org for Blindspot.
        buildConfigField("String", "OSM_CLIENT_ID", "\"${System.getenv("OSM_CLIENT_ID") ?: "1rxecZiTChN-xBNDt2fpYd2iNQXcCDRpj8J-6UEkWz0"}\"")
        buildConfigField("String", "OSM_API", "\"https://api.openstreetmap.org\"")
        buildConfigField("String", "OSM_WEB", "\"https://www.openstreetmap.org\"")
    }

    // Where the app is installed from (docs/spec/play.md). One applicationId and one key, so either can update the other.
    //   github: the APK on GitHub releases, with the in-app self-updater (docs/spec/updates.md).
    //   play:   the Google Play bundle. No Google libraries at all: "Check for updates" opens the listing.
    flavorDimensions += "store"
    productFlavors {
        create("github") { dimension = "store"; buildConfigField("String", "STORE", "\"github\"") }
        create("play") { dimension = "store"; buildConfigField("String", "STORE", "\"play\"") }
        // F-Droid builds from source and updates the app itself: no self-updater, no install permission.
        create("fdroid") { dimension = "store"; buildConfigField("String", "STORE", "\"fdroid\"") }
    }

    buildFeatures {
        compose = true
        aidl = true
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.isReturnDefaultValues = true
    }

    signingConfigs {
        if (keystore != null) {
            create("release") {
                storeFile = file(keystore)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("debug") {
            // Debug builds edit the OSM development server, never the live map.
            buildConfigField("String", "OSM_API", "\"https://master.apis.dev.openstreetmap.org\"")
            buildConfigField("String", "OSM_WEB", "\"https://master.apis.dev.openstreetmap.org\"")
            // Public OAuth 2 client (PKCE, no secret) "Blindspot (dev)" registered on the dev server (account blindspot-dev-test, app 1781).
            buildConfigField("String", "OSM_CLIENT_ID", "\"${System.getenv("OSM_DEV_CLIENT_ID") ?: "I4EXqb5ZLzggD9Cb9K5_iIotnVi0vOOdg8UOudaPu7U"}\"")
            // A local pack server for emulator tests (e.g. http://10.0.2.2:8765/).
            System.getenv("BLINDSPOT_DEV_PACKS")?.let { buildConfigField("String", "PACK_SERVER", "\"$it\"") }
        }
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            ndk { debugSymbolLevel = "SYMBOL_TABLE" }
            signingConfig = if (keystore != null) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }

    // GitHub releases: one APK per ABI plus a universal one; Play gets an AAB and splits by itself.
    splits {
        abi {
            isEnable = gradle.startParameter.taskNames.let { t -> t.any { it.contains("Github", true) && it.contains("Release", true) } && t.none { it.contains("bundle", true) } }
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }

    packaging {
        resources.excludes += setOf("META-INF/versions/9/OSGI-INF/MANIFEST.MF", "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
        // Valhalla and MapLibre map their files; keep native libs uncompressed and page-aligned.
        jniLibs.useLegacyPackaging = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// Screenshot tests of the designed states (PLAN §9), JVM-only (Robolectric). Recorded PNGs are committed here:
//   record: ./gradlew :app:recordRoborazziGithubDebug    verify: ./gradlew :app:verifyRoborazziGithubDebug
roborazzi { outputDir.set(layout.projectDirectory.dir("src/test/screenshots")) }

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":core"))
    implementation(project(":engine-valhalla"))
    implementation(project(":car-contract"))
    implementation(project(":navkit"))
    implementation(project(":carkit"))
    val bom = platform("androidx.compose:compose-bom:2025.12.00")
    implementation(bom)
    implementation("androidx.compose.material3:material3")
    // Android Auto (Car App Library, AndroidX, open source; no Google Play services).
    implementation("androidx.car.app:app:1.7.0")
    // The car library brings Guava at runtime and its empty "9999.0" ListenableFuture placeholder at compile time,
    // which hides the class WorkManager's API uses; let compile see the same Guava (not Google Play services).
    compileOnly("com.google.guava:guava:31.1-android")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-service:2.9.4")
    implementation("androidx.lifecycle:lifecycle-process:2.9.4")
    implementation("androidx.navigation:navigation-compose:2.9.5")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("androidx.work:work-runtime-ktx:2.10.5")
    val room = "2.8.4"
    implementation("androidx.room:room-runtime:$room")
    implementation("androidx.room:room-ktx:$room")
    ksp("androidx.room:room-compiler:$room")
    // Encrypted places/trips database (key in the Android Keystore) and FTS5 for the search packs.
    implementation("net.zetetic:sqlcipher-android:4.21.0")
    implementation("androidx.sqlite:sqlite:2.5.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // MapLibre Native (BSD-2): offline vector map from PMTiles.
    implementation("org.maplibre.gl:android-sdk:13.8.0")
    // Pack manifest signatures (Ed25519) on Android 10+.
    implementation("org.bouncycastle:bcprov-jdk18on:1.80")
    // QR codes for route links (encoder only; pure Java).
    implementation("com.google.zxing:core:3.5.3")

    testImplementation("junit:junit:4.13.2")
    testImplementation(kotlin("test"))
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("androidx.test:core-ktx:1.7.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    val roborazzi = "1.82.0"
    testImplementation("io.github.takahirom.roborazzi:roborazzi:$roborazzi")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:$roborazzi")
    // Google's Accessibility Test Framework on every designed state, under Robolectric (PLAN §9).
    testImplementation("io.github.takahirom.roborazzi:roborazzi-accessibility-check:$roborazzi")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation(bom)
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}
