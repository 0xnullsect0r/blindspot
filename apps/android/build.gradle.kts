plugins {
    id("com.android.application") version "8.13.2" apply false
    id("com.android.library") version "8.13.2" apply false
    id("org.jetbrains.kotlin.android") version "2.3.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.21" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.3.21" apply false
    id("org.jetbrains.kotlin.jvm") version "2.3.21" apply false
    id("com.google.devtools.ksp") version "2.3.15" apply false
    id("io.github.takahirom.roborazzi") version "1.82.0" apply false
}

// Library coordinates (docs/spec/library.md): Lapboard builds :core, :engine-valhalla, :navkit and :carkit from
// source as an included build and substitutes dev.nullsect0r.blindspot:<module>. Versioned with the app.
subprojects {
    group = "dev.nullsect0r.blindspot"
    version = System.getenv("BLINDSPOT_VERSION") ?: "0.1.0"
}
