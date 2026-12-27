# Clypzo release rules (R8: isMinifyEnabled + isShrinkResources).
# Most libraries ship consumer rules; these are belt-and-braces keeps for
# reflection / JNI / service entry points R8 cannot see.

# ---- App entry points referenced from the manifest / by name ----
-keep class com.clypzo.app.MainActivity { *; }
-keep class com.clypzo.app.download.ClypzoDownloadService { *; }
-keep class com.clypzo.app.notifications.ClypzoMessagingService { *; }

# ---- Firebase Cloud Messaging (consumer rules ship with the library;
# these are belt-and-braces for the service entry point) ----
-keep class com.google.firebase.messaging.** { *; }
-dontwarn com.google.firebase.**

# ---- Subtitle / ASS parsing ----
-keep class com.clypzo.app.subtitle.** { *; }
-keep class com.clypzo.app.download.DownloadSubtitles { *; }

# ---- Media3 (ExoPlayer, HLS, download service, datasource) ----
-keep class androidx.media3.** { *; }
-keep interface androidx.media3.** { *; }
-dontwarn androidx.media3.**

# ---- Coil (image loading; reflection for fetchers/decoders) ----
-keep class coil.** { *; }
-dontwarn coil.**

# ---- OkHttp / Okio ----
-keep class okhttp3.** { *; }
-keep interface okhttp3.** { *; }
-keep class okio.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# ---- Jetpack Compose ----
-keep class androidx.compose.** { *; }
-keepclassmembers class androidx.compose.runtime.** { *; }
-dontwarn androidx.compose.**

# ---- Kotlin coroutines ----
-keep class kotlinx.coroutines.** { *; }
-dontwarn kotlinx.coroutines.**
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}

# ---- org.json (bundled with Android; keep API surface) ----
-keep class org.json.** { *; }
-dontwarn org.json.**

# ---- Kotlin metadata / enums ----
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-dontwarn org.jetbrains.annotations.**
-dontwarn kotlin.**

# Keep source file / line numbers for readable crash reports.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ---- Prompt architecture: Room / Retrofit / Gson / DataStore ----
-keep class com.clypzo.app.ClypzoApplication { *; }
-keep class com.clypzo.app.data.download.DownloadService { *; }
-keep class com.clypzo.app.data.local.** { *; }
-keep class com.clypzo.app.data.model.** { *; }
-keep interface com.clypzo.app.data.remote.ApiService { *; }
-dontwarn androidx.room.**
-dontwarn androidx.datastore.**
-dontwarn retrofit2.**
-keep class retrofit2.** { *; }
-keep interface retrofit2.** { *; }
-keep class com.google.gson.** { *; }
-dontwarn com.google.gson.**
