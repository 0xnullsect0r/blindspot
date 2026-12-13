# valhalla-mobile reads its config/models with Moshi reflection.
-keep class com.valhalla.** { *; }
-keep class com.squareup.moshi.** { *; }
-keepclassmembers class * { @com.squareup.moshi.Json <fields>; }
# MapLibre
-keep class org.maplibre.** { *; }
# BouncyCastle Ed25519 only
-keep class org.bouncycastle.crypto.signers.Ed25519Signer { *; }
-keep class org.bouncycastle.crypto.params.Ed25519PublicKeyParameters { *; }
-dontwarn org.bouncycastle.**
# SQLCipher JNI
-keep class net.zetetic.database.** { *; }
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
