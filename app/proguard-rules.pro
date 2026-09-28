# ProGuard rules for DroidRoute
# Add project-specific ProGuard rules here.

# Keep Kotlin serialization
-keep class kotlinx.serialization.** { *; }
-keep @kotlinx.serialization.Serializable class * { *; }

# Keep Room entities and DAOs
-keep class com.droidroute.app.data.** { *; }

# Keep Ktor serialization
-keep class io.ktor.serialization.** { *; }

# Keep OkHttp
-keep class okhttp3.** { *; }

# Keep BouncyCastle
-keep class org.bouncycastle.** { *; }

# Keep Jackson
-keep class com.fasterxml.jackson.** { *; }

# Keep our application class
-keep class com.droidroute.app.DroidRouteApplication { *; }