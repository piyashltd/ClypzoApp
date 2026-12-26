// Top-level build file. Versions are pinned here and applied in :app.
plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "2.0.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.20" apply false
    // Declared here, applied in :app ONLY when app/google-services.json
    // exists, so the build stays green before the Firebase project is
    // created. See FIREBASE_SETUP.md.
    id("com.google.gms.google-services") version "4.4.2" apply false
}
